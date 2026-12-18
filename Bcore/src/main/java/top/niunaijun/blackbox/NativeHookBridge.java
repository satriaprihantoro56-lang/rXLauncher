package top.niunaijun.blackbox;

public class NativeHookBridge {
    static {
        System.loadLibrary("rxvirtualbox");
    }

    public static native void nativeInit(String apkPath, String packageName);
}