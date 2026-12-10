package dev.overlaykit.engine;

public final class NativeEngine {
    static {
        System.loadLibrary("briandyy");
    }

    private NativeEngine() {}

    public static native String nativePing();
}
