package dev.overlaykit.target;

import dev.overlaykit.engine.NativeEngine;

public final class TargetFixture {
    private static final boolean LOADED = load();

    private TargetFixture() {}

    private static boolean load() {
        if (!NativeEngine.isLoaded()) return false;
        try {
            System.loadLibrary("target");
            return true;
        } catch (UnsatisfiedLinkError | SecurityException failure) {
            return false;
        }
    }

    static int health() { return LOADED ? readNative() : -1; }
    static boolean setHealth(int value) { return LOADED && writeNative(value); }
    static long healthOffset() { return LOADED ? offsetNative() : -1; }

    private static native int readNative();
    private static native boolean writeNative(int value);
    private static native long offsetNative();
}
