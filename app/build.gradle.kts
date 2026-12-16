import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.net.HttpURLConnection
import java.net.URI
import java.util.zip.ZipFile

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  // alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.atnetvpn.k7m2xp"
    minSdk = 24
    targetSdk = 36
    versionCode = 14
    versionName = "1.4"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    ndk {
      abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
    }
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  packaging {
    jniLibs {
      // Required on Android 10-15+ so native .so executables (libdnstt.so, libhysteria.so,
      // libovpnexec.so, libhev-socks5-tunnel.so) are extracted to nativeLibraryDir with r-xr-xr-x.
      useLegacyPackaging = true
      pickFirsts += listOf(
        "lib/arm64-v8a/libgojni.so",
        "lib/armeabi-v7a/libgojni.so",
        "lib/x86_64/libgojni.so",
      )
    }
    resources {
      excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF")
    }
  }
  sourceSets {
    getByName("main") {
      jniLibs.directories.add("src/main/jniLibs")
    }
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

fun ensureLibV2rayAarAndGojni(targetFile: File, jniLibsDir: File) {
  if (!targetFile.exists() || targetFile.length() < 10_000_000L) {
    targetFile.parentFile?.mkdirs()
    val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
    var urlStr = "https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.12.11/libv2ray.aar"
    var conn: HttpURLConnection? = null
    try {
      for (hop in 0 until 8) {
        val c = URI(urlStr).toURL().openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        val code = c.responseCode
        if (code in 300..399) {
          val loc = c.getHeaderField("Location") ?: break
          urlStr = URI(urlStr).resolve(loc).toString()
          c.disconnect()
        } else {
          conn = c
          break
        }
      }
      val active = conn ?: error("Failed to resolve libv2ray.aar download URL")
      if (active.responseCode !in 200..299) {
        error("HTTP ${active.responseCode} downloading libv2ray.aar")
      }
      active.inputStream.use { inp ->
        tmpFile.outputStream().use { out -> inp.copyTo(out) }
      }
      if (!tmpFile.renameTo(targetFile)) {
        tmpFile.copyTo(targetFile, overwrite = true)
        tmpFile.delete()
      }
    } finally {
      conn?.disconnect()
      if (tmpFile.exists()) tmpFile.delete()
    }
  }

  val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
  val missingAbis = abis.filter { abi ->
    val soFile = File(jniLibsDir, "$abi/libgojni.so")
    !soFile.exists() || soFile.length() < 10_000_000L
  }
  if (missingAbis.isNotEmpty() && targetFile.exists()) {
    ZipFile(targetFile).use { zip ->
      for (abi in missingAbis) {
        val entry = zip.getEntry("jni/$abi/libgojni.so") ?: continue
        val outFile = File(jniLibsDir, "$abi/libgojni.so")
        outFile.parentFile?.mkdirs()
        zip.getInputStream(entry).use { inp ->
          outFile.outputStream().use { out -> inp.copyTo(out) }
        }
      }
    }
  }
}

ensureLibV2rayAarAndGojni(file("libs/libv2ray.aar"), file("src/main/jniLibs"))

dependencies {
  // Native Xray / V2Ray GoMobile AAR (libv2ray.aar from 2dust/AndroidLibXrayLite)
  implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))

  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  // implementation(libs.androidx.room.ktx)
  // implementation(libs.androidx.room.runtime)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.retrofit)

  // SSH2 Tunneling Engine (JSch modern fork)
  implementation(libs.jsch)

  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  // "ksp"(libs.androidx.room.compiler)
  // "ksp"(libs.moshi.kotlin.codegen)
}
