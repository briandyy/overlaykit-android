package dev.overlaykit.target;

public final class TargetFixture {
    static final int OK = 0;
    static final int INVALID_INPUT = 1;
    static final int UNAVAILABLE = 9;
    private static final boolean LOADED = load();

    private TargetFixture() {}

    private static boolean load() {
        try {
            System.loadLibrary("target");
            return true;
        } catch (UnsatisfiedLinkError | SecurityException failure) {
            return false;
        }
    }

    static int health() { return LOADED ? readNative() : -1; }
    static int setHealth(int expected, int value) {
        return LOADED ? setHealthNative(expected, value) : UNAVAILABLE;
    }
    static int setGodMode(boolean enabled, int expected) {
        return LOADED ? setGodModeNative(enabled, expected) : UNAVAILABLE;
    }
    static boolean godEnabled() { return LOADED && godEnabledNative(); }
    static void tick() { if (LOADED) tickNative(); }

    static String statusName(int status) {
        switch (status) {
            case OK: return "ok";
            case INVALID_INPUT: return "invalid_input";
            case 3: return "already_enabled";
            case 4: return "god_mode_active";
            case 5: return "not_enabled";
            case 6: return "mismatch";
            case UNAVAILABLE: return "unavailable";
            default: return "internal_error";
        }
    }

    private static native int readNative();
    private static native int setHealthNative(int expected, int value);
    private static native int setGodModeNative(boolean enabled, int expected);
    private static native boolean godEnabledNative();
    private static native void tickNative();
}
