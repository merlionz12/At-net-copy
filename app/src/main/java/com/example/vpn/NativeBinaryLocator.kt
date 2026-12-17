package com.example.vpn

import android.content.Context
import android.os.Build
import com.v2ray.ang.service.TProxyService
import dalvik.system.BaseDexClassLoader
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

object NativeBinaryLocator {

    const val LIB_HEV_TUNNEL = "libhev-socks5-tunnel.so"
    const val LIB_DNSTT = "libdnstt.so"
    const val LIB_HYSTERIA = "libhysteria.so"
    const val LIB_OVPN_EXEC = "libovpnexec.so"
    const val LIB_OPENVPN = "libopenvpn.so"
    private const val XRAY_CLASS = "libv2ray.Libv2ray"

    fun inspect(context: Context): NativeCapabilities {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val supportedAbis = Build.SUPPORTED_ABIS.toList()

        val hevInfo = validateElfBinary(
            file = File(nativeDir, LIB_HEV_TUNNEL),
            requiresExecutable = false,
            supportedAbis = supportedAbis,
            extraCheck = {
                if (TProxyService.isLibraryLoaded) {
                    true to "JNI loaded"
                } else {
                    false to "JNI load error: ${TProxyService.loadError}"
                }
            },
        )

        val dnsttInfo = validateElfBinary(
            file = File(nativeDir, LIB_DNSTT),
            requiresExecutable = true,
            supportedAbis = supportedAbis,
        )

        val hysteriaInfo = validateElfBinary(
            file = File(nativeDir, LIB_HYSTERIA),
            requiresExecutable = true,
            supportedAbis = supportedAbis,
        )

        val openvpnSharedInfo = validateElfBinary(
            file = File(nativeDir, LIB_OPENVPN),
            requiresExecutable = false,
            supportedAbis = supportedAbis,
        )

        val ovpnExecInfo = validateElfBinary(
            file = File(nativeDir, LIB_OVPN_EXEC),
            requiresExecutable = true,
            supportedAbis = supportedAbis,
            extraCheck = {
                if (openvpnSharedInfo.isValid) {
                    true to "libopenvpn.so linked"
                } else {
                    false to "Missing/invalid libopenvpn.so"
                }
            },
        )

        val (xrayValid, xrayVersion, xrayDetail, xraySize) = validateXrayAar(
            context = context,
            nativeDir = nativeDir,
            supportedAbis = supportedAbis,
        )
        val xrayInfo = BinaryValidationInfo(
            name = "libgojni.so (V2Ray / Xray)",
            isValid = xrayValid,
            sizeBytes = xraySize,
            detectedArch = supportedAbis.firstOrNull().orEmpty(),
            detail = xrayDetail,
        )

        val validations = listOf(
            hevInfo,
            xrayInfo,
            hysteriaInfo,
            dnsttInfo,
            ovpnExecInfo,
            openvpnSharedInfo,
        )

        return NativeCapabilities(
            hasHevSocks5Tunnel = hevInfo.isValid,
            hasXrayAar = xrayValid,
            hasOpenVpn = ovpnExecInfo.isValid && openvpnSharedInfo.isValid,
            hasDnstt = dnsttInfo.isValid,
            hasHysteria2 = hysteriaInfo.isValid,
            xrayCoreVersion = xrayVersion,
            validations = validations,
        )
    }

    /**
     * Validates ELF magic bytes, ELF class, ET_DYN type, e_machine ABI compatibility,
     * non-empty file size, and executable permissions (when invoked via ProcessBuilder).
     */
    fun validateElfBinary(
        file: File,
        requiresExecutable: Boolean,
        supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList(),
        extraCheck: (() -> Pair<Boolean, String>)? = null,
    ): BinaryValidationInfo {
        if (!file.exists()) {
            return BinaryValidationInfo(
                name = file.name,
                isValid = false,
                detail = "Missing in ${file.parent}",
            )
        }
        val size = file.length()
        if (size < 1024L || !file.canRead()) {
            return BinaryValidationInfo(
                name = file.name,
                isValid = false,
                sizeBytes = size,
                detail = "Invalid size ($size bytes) or unreadable",
            )
        }

        val header = ByteArray(20)
        val readOk = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                raf.readFully(header)
            }
            true
        }.getOrDefault(false)

        if (!readOk) {
            return BinaryValidationInfo(
                name = file.name,
                isValid = false,
                sizeBytes = size,
                detail = "Failed reading ELF header",
            )
        }

        // Verify ELF magic: 0x7F 'E' 'L' 'F'
        if (header[0] != 0x7F.toByte() ||
            header[1] != 'E'.code.toByte() ||
            header[2] != 'L'.code.toByte() ||
            header[3] != 'F'.code.toByte()
        ) {
            return BinaryValidationInfo(
                name = file.name,
                isValid = false,
                sizeBytes = size,
                detail = "Corrupt binary: invalid ELF magic",
            )
        }

        val eType = (header[16].toInt() and 0xFF) or ((header[17].toInt() and 0xFF) shl 8)
        val eMachine = (header[18].toInt() and 0xFF) or ((header[19].toInt() and 0xFF) shl 8)

        val archName = when (eMachine) {
            183 -> "arm64-v8a"
            40 -> "armeabi-v7a"
            62 -> "x86_64"
            3 -> "x86"
            else -> "machine-$eMachine"
        }

        // Android requires ET_DYN (3) for both shared objects and PIE executables
        if (eType != 3 && eType != 2) {
            return BinaryValidationInfo(
                name = file.name,
                isValid = false,
                sizeBytes = size,
                detectedArch = archName,
                detail = "Unsupported ELF type ($eType)",
            )
        }

        if (supportedAbis.isNotEmpty() && archName !in supportedAbis) {
            return BinaryValidationInfo(
                name = file.name,
                isValid = false,
                sizeBytes = size,
                detectedArch = archName,
                detail = "ABI mismatch ($archName not in $supportedAbis)",
            )
        }

        if (requiresExecutable && !file.canExecute()) {
            // Attempt chmod +x if extracted on writable path (nativeLibraryDir is already r-xr-xr-x)
            file.setExecutable(true, false)
            if (!file.canExecute()) {
                return BinaryValidationInfo(
                    name = file.name,
                    isValid = false,
                    sizeBytes = size,
                    detectedArch = archName,
                    detail = "Binary lacks executable permission (+x)",
                )
            }
        }

        val extra = extraCheck?.invoke()
        if (extra != null && !extra.first) {
            return BinaryValidationInfo(
                name = file.name,
                isValid = false,
                sizeBytes = size,
                detectedArch = archName,
                detail = extra.second,
            )
        }

        val kb = size / 1024L
        val suffix = extra?.second?.let { " • $it" }.orEmpty()
        return BinaryValidationInfo(
            name = file.name,
            isValid = true,
            sizeBytes = size,
            detectedArch = archName,
            detail = "ELF OK ($archName, ${kb} KB)$suffix",
        )
    }

    private data class XrayValidationResult(
        val isValid: Boolean,
        val version: String,
        val detail: String,
        val sizeBytes: Long,
    )

    private fun validateXrayAar(
        context: Context,
        nativeDir: File,
        supportedAbis: List<String>,
    ): XrayValidationResult {
        return try {
            // Load class metadata without executing <clinit> so gojni does not hijack process stderr -> E/GoLog at UI startup.
            Class.forName(XRAY_CLASS, false, NativeBinaryLocator::class.java.classLoader)
            Class.forName("libv2ray.CoreController", false, NativeBinaryLocator::class.java.classLoader)

            val directFile = File(nativeDir, "libgojni.so")
            val mappedPath = (NativeBinaryLocator::class.java.classLoader as? BaseDexClassLoader)
                ?.findLibrary("gojni")
                ?.takeIf { it.isNotBlank() }

            val candidateFile = when {
                directFile.exists() -> directFile
                mappedPath != null && !mappedPath.contains("!/") -> File(mappedPath)
                else -> null
            }

            val goJniArch: String
            val goJniDetail: String
            val goJniSize: Long

            if (candidateFile != null) {
                val info = validateElfBinary(
                    file = candidateFile,
                    requiresExecutable = false,
                    supportedAbis = supportedAbis,
                )
                if (!info.isValid) {
                    return XrayValidationResult(false, "", "libgojni.so invalid: ${info.detail}", info.sizeBytes)
                }
                goJniArch = info.detectedArch
                goJniDetail = info.detail
                goJniSize = info.sizeBytes
            } else {
                // Verify libgojni.so inside base APK or split APKs when native libraries are loaded directly from APK
                val apkPaths = buildList {
                    context.applicationInfo.sourceDir?.let(::add)
                    context.applicationInfo.splitSourceDirs?.forEach(::add)
                }.distinct()
                var foundSize = 0L
                var foundArch = ""
                for (apkPath in apkPaths) {
                    val apkFile = File(apkPath)
                    if (!apkFile.exists()) continue
                    runCatching {
                        ZipFile(apkFile).use { zip ->
                            for (abi in supportedAbis) {
                                val entry = zip.getEntry("lib/$abi/libgojni.so") ?: continue
                                val header = zip.getInputStream(entry).use { inp ->
                                    ByteArray(4).also { buf -> inp.read(buf) }
                                }
                                if (header[0] == 0x7F.toByte() &&
                                    header[1] == 'E'.code.toByte() &&
                                    header[2] == 'L'.code.toByte() &&
                                    header[3] == 'F'.code.toByte()
                                ) {
                                    foundSize = entry.size.coerceAtLeast(0L)
                                    foundArch = abi
                                    break
                                }
                            }
                        }
                    }
                    if (foundArch.isNotEmpty()) break
                }

                if (foundArch.isEmpty()) {
                    val fallbackMsg = mappedPath ?: "Missing in ${nativeDir.absolutePath}"
                    return XrayValidationResult(false, "", "libgojni.so not found ($fallbackMsg)", 0L)
                }
                goJniArch = foundArch
                goJniSize = foundSize
                goJniDetail = "ELF OK ($foundArch, ${foundSize / 1024L} KB • APK)"
            }

            val geoAssets = runCatching { context.assets.list("")?.toSet().orEmpty() }.getOrDefault(emptySet())
            val hasGeo = "geoip.dat" in geoAssets && "geosite.dat" in geoAssets
            val geoNote = if (hasGeo) "geoip+geosite OK" else "geo assets missing"
            val liveVersion = if (XrayCoreBridge.hasInitialized) {
                runCatching {
                    Class.forName(XRAY_CLASS).getMethod("checkVersionX").invoke(null)?.toString().orEmpty()
                }.getOrDefault("")
            } else {
                ""
            }
            val verLabel = liveVersion.ifBlank { "Xray-core ($goJniArch)" }
            XrayValidationResult(true, verLabel, "$goJniDetail • $geoNote", goJniSize)
        } catch (t: Throwable) {
            XrayValidationResult(false, "", "libgojni.so / libv2ray binding missing: ${t.message}", 0L)
        }
    }

    fun resolveValidatedExecutable(context: Context, libraryFileName: String): BinaryValidationInfo {
        val file = File(context.applicationInfo.nativeLibraryDir, libraryFileName)
        return validateElfBinary(file = file, requiresExecutable = true)
    }

    fun findDnsttBinary(context: Context): File? {
        val info = resolveValidatedExecutable(context, LIB_DNSTT)
        return if (info.isValid) File(context.applicationInfo.nativeLibraryDir, LIB_DNSTT) else null
    }

    fun findHysteriaBinary(context: Context): File? {
        val info = resolveValidatedExecutable(context, LIB_HYSTERIA)
        return if (info.isValid) File(context.applicationInfo.nativeLibraryDir, LIB_HYSTERIA) else null
    }

    fun findOpenVpnBinary(context: Context): File? {
        val execInfo = resolveValidatedExecutable(context, LIB_OVPN_EXEC)
        val libInfo = validateElfBinary(
            file = File(context.applicationInfo.nativeLibraryDir, LIB_OPENVPN),
            requiresExecutable = false,
        )
        return if (execInfo.isValid && libInfo.isValid) {
            File(context.applicationInfo.nativeLibraryDir, LIB_OVPN_EXEC)
        } else {
            null
        }
    }
}

/**
 * Direct integration with 2dust/AndroidLibXrayLite (app/libs/libv2ray.aar).
 * Calls Libv2ray.initCoreEnv, Libv2ray.newCoreController, CoreController.startLoop,
 * CoreController.measureDelay, Libv2ray.measureOutboundDelay, and
 * CoreController.queryAllOutboundTrafficStats directly while avoiding eager
 * static loading of libgojni.so during UI initialization.
 */
object XrayCoreBridge {
    private var controllerInstance: libv2ray.CoreController? = null

    @Volatile
    var hasInitialized: Boolean = false
        private set

    fun isAvailable(): Boolean =
        runCatching {
            Class.forName("libv2ray.Libv2ray", false, XrayCoreBridge::class.java.classLoader)
        }.isSuccess

    fun ensureGeoAssets(context: Context) {
        val assetNames = listOf("geoip.dat", "geosite.dat", "geoip-only-cn-private.dat")
        for (name in assetNames) {
            val outFile = File(context.filesDir, name)
            if (outFile.exists() && outFile.length() > 0L) continue
            runCatching {
                context.assets.open(name).use { inp ->
                    outFile.outputStream().use { out ->
                        inp.copyTo(out)
                    }
                }
            }
        }
    }

    fun start(context: Context, xrayJson: String, tunFd: Int = 0, onLog: (String) -> Unit): Boolean {
        return try {
            ensureGeoAssets(context)
            hasInitialized = true
            go.Seq.setContext(context.applicationContext)
            libv2ray.Libv2ray.initCoreEnv(context.filesDir.absolutePath, "")
            val coreVer = runCatching { libv2ray.Libv2ray.checkVersionX() }.getOrDefault("Xray-core")

            val callback = object : libv2ray.CoreCallbackHandler {
                override fun startup(): Long {
                    onLog("Xray ($coreVer) core started")
                    return 0L
                }

                override fun shutdown(): Long {
                    onLog("Xray ($coreVer) core stopped")
                    return 0L
                }

                override fun onEmitStatus(code: Long, status: String?): Long {
                    val msg = status.orEmpty()
                    if (msg.isNotBlank()) onLog("Xray [$code]: $msg")
                    return 0L
                }
            }

            val controller = libv2ray.Libv2ray.newCoreController(callback)
            controllerInstance = controller
            controller.startLoop(xrayJson, tunFd)
            true
        } catch (t: Throwable) {
            val root = t.cause ?: t
            onLog("Xray AAR start error: ${root.message ?: root.javaClass.simpleName}")
            false
        }
    }

    fun coreVersion(): String {
        if (!hasInitialized) return ""
        return runCatching { libv2ray.Libv2ray.checkVersionX() }.getOrDefault("")
    }

    fun isRunning(): Boolean =
        runCatching { controllerInstance?.isRunning ?: false }.getOrDefault(false)

    fun measureDelay(url: String = "https://www.gstatic.com/generate_204"): Long? =
        runCatching {
            val controller = controllerInstance ?: return null
            controller.measureDelay(url).takeIf { it > 0L }
        }.getOrNull()

    fun measureOutboundDelay(
        context: Context,
        configJson: String,
        url: String = "https://www.gstatic.com/generate_204",
    ): Long? =
        runCatching {
            ensureGeoAssets(context)
            hasInitialized = true
            go.Seq.setContext(context.applicationContext)
            libv2ray.Libv2ray.initCoreEnv(context.filesDir.absolutePath, "")
            libv2ray.Libv2ray.measureOutboundDelay(configJson, url).takeIf { it > 0L }
        }.getOrNull()

    fun queryTrafficStats(): String =
        runCatching { controllerInstance?.queryAllOutboundTrafficStats().orEmpty() }.getOrDefault("")

    fun stop() {
        runCatching {
            controllerInstance?.stopLoop()
            controllerInstance = null
        }
    }
}
