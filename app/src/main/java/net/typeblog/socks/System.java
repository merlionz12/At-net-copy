package net.typeblog.socks;

/**
 * JNI bridge expected by libsystem.so (RegisterNatives on net/typeblog/socks/System).
 * Passes the Android VpnService TUN ParcelFileDescriptor to badvpn libtun2socks.so
 * over its zero-padded abstract UNIX domain socket (net.typeblog.socks.tun2socks.<uid>).
 */
public class System {
    public static volatile boolean isLoaded = false;
    public static volatile String loadError = null;

    static {
        try {
            java.lang.System.loadLibrary("system");
            isLoaded = true;
        } catch (Throwable t) {
            isLoaded = false;
            loadError = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
        }
    }

    public static native void exec(String cmd);

    public static native String getABI();

    public static native int sendfd(int fd);

    public static native void jniclose(int fd);
}
