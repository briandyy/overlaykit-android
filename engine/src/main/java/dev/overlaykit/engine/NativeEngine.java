package dev.overlaykit.engine;

/** Loads the native engine and exposes a diagnostic ping. */
public final class NativeEngine {
    private static final String LOAD_ERROR;

    static {
        String error = null;
        try {
            System.loadLibrary("briandyy");
        } catch (UnsatisfiedLinkError | SecurityException failure) {
            error = failure.toString();
        }
        LOAD_ERROR = error;
    }

    private NativeEngine() {}

    /** Returns whether the library loaded and registered its JNI method. */
    public static boolean isLoaded() {
        return LOAD_ERROR == null;
    }

    /** Returns the load failure text, or null when the library loaded. */
    public static String loadError() {
        return LOAD_ERROR;
    }

    /** Returns the version and process ABI, or null when the library is unavailable. */
    public static String nativePing() {
        return isLoaded() ? pingNative() : null;
    }

    private static native String pingNative();
}
