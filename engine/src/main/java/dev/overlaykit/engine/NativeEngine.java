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

    /** Resolves a dynamic symbol inside an already loaded module. Returns 0 when absent. */
    public static long resolveSymbol(String moduleName, String symbolName) {
        return isLoaded() ? resolveSymbolNative(moduleName, symbolName) : 0;
    }

    private static native long resolveSymbolNative(String moduleName, String symbolName);

    public static final int OK = 0;
    public static final int INVALID_INPUT = 1;
    public static final int INVALID_RANGE = 2;
    public static final int DUPLICATE_ID = 3;
    public static final int OVERLAP = 4;
    public static final int UNKNOWN_ID = 5;
    public static final int MISMATCH = 6;
    public static final int READ_FAILED = 7;
    public static final int WRITE_FAILED = 8;
    public static final int UNAVAILABLE = 9;
    public static final int INTERNAL_ERROR = 10;

    public static long nativeModuleBase(String moduleName) {
        return isLoaded() ? moduleBaseNative(moduleName) : 0;
    }

    /** Reads bytes from a process address. Returns null when the range is not readable. */
    public static byte[] nativeRead(long address, int length) {
        return isLoaded() ? readNative(address, length) : null;
    }

    /** The address is a byte offset within owned storage, never a process address. */
    public static int nativePatchApply(String id, long address, byte[] expected, byte[] replacement) {
        return isLoaded() ? patchApplyNative(id, address, expected, replacement) : UNAVAILABLE;
    }

    /** Calls a no-argument function at a process address. Returns 0 on success. */
    public static int nativeCall(long address) {
        return isLoaded() ? callNative(address) : UNAVAILABLE;
    }

    public static int nativePatchRevert(String id) {
        return isLoaded() ? patchRevertNative(id) : UNAVAILABLE;
    }

    public static int nativePatchState(String id) {
        return isLoaded() ? patchStateNative(id) : UNAVAILABLE;
    }

    public static String nativeStatusName(int status) {
        if (!isLoaded()) return "unavailable";
        String name = statusNameNative(status);
        return name == null ? "internal_error" : name;
    }

    private static native long moduleBaseNative(String moduleName);
    private static native byte[] readNative(long address, int length);
    private static native int patchApplyNative(String id, long address, byte[] expected, byte[] replacement);
    private static native int callNative(long address);
    private static native int patchRevertNative(String id);
    private static native int patchStateNative(String id);
    private static native String statusNameNative(int status);
}
