package dev.overlaykit.target;

import dev.overlaykit.engine.NativeEngine;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class BridgeTest {
    private static native int bufferHealth();
    private static native boolean setBufferHealth(int value);

    private static final String ID = "host.health";

    private static byte[] bytes(int value) {
        return ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putInt(value).array();
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        System.out.println("PASS " + name);
    }

    private static int tickHealth() {
        TargetFixture.tick();
        return TargetFixture.health();
    }

    public static void main(String[] args) {
        long offset = 0;
        check(NativeEngine.nativePing() != null && bufferHealth() == 100 && TargetFixture.health() == 100 &&
              NativeEngine.nativeModuleBase("libtarget.so") != 0 &&
              NativeEngine.nativeModuleBase("missing.so") == 0, "JNI fixture and module metadata");

        check(NativeEngine.nativePatchApply(ID, offset, bytes(100), bytes(42)) == NativeEngine.OK &&
              NativeEngine.nativePatchState(ID) == NativeEngine.OK && bufferHealth() == 42,
              "apply changes owned health");
        check(NativeEngine.nativePatchApply(ID, offset, bytes(42), bytes(7)) == NativeEngine.DUPLICATE_ID &&
              bufferHealth() == 42, "duplicate ID preserves active patch");
        check(NativeEngine.nativePatchApply("overlap", offset, bytes(42), bytes(7)) == NativeEngine.OVERLAP &&
              !setBufferHealth(7) && bufferHealth() == 42, "overlap preserves active patch");
        check(NativeEngine.nativePatchRevert(ID) == NativeEngine.OK && bufferHealth() == 100,
              "revert restores owned health");
        check(NativeEngine.nativePatchApply(ID, offset, bytes(99), bytes(7)) == NativeEngine.MISMATCH &&
              bufferHealth() == 100, "mismatch leaves health intact");
        check(NativeEngine.nativePatchRevert(ID) == NativeEngine.UNKNOWN_ID &&
              NativeEngine.nativePatchState(ID) == NativeEngine.UNKNOWN_ID, "unknown ID");
        check(NativeEngine.nativePatchApply("", offset, bytes(100), bytes(7)) == NativeEngine.INVALID_INPUT &&
              NativeEngine.nativePatchApply(null, offset, bytes(100), bytes(7)) == NativeEngine.INVALID_INPUT &&
              NativeEngine.nativePatchApply(ID, offset, null, bytes(7)) == NativeEngine.INVALID_INPUT &&
              NativeEngine.nativePatchApply(ID, offset, bytes(100), null) == NativeEngine.INVALID_INPUT &&
              NativeEngine.nativePatchApply(ID, offset, new byte[0], new byte[0]) == NativeEngine.INVALID_INPUT &&
              NativeEngine.nativePatchApply(ID, offset, bytes(100), new byte[1]) == NativeEngine.INVALID_INPUT &&
              NativeEngine.nativePatchApply(ID, Long.MAX_VALUE, bytes(100), bytes(7)) == NativeEngine.INVALID_RANGE &&
              NativeEngine.nativePatchApply(ID, -1, bytes(100), bytes(7)) == NativeEngine.INVALID_RANGE &&
              NativeEngine.nativePatchState("") == NativeEngine.INVALID_INPUT &&
              NativeEngine.nativePatchRevert(null) == NativeEngine.INVALID_INPUT &&
              bufferHealth() == 100, "invalid JNI inputs and offsets");
        check("mismatch".equals(NativeEngine.nativeStatusName(NativeEngine.MISMATCH)) &&
              "unknown_status".equals(NativeEngine.nativeStatusName(-1)) &&
              setBufferHealth(25) && bufferHealth() == 25 &&
              TargetFixture.setHealth(100, 63) == 0 &&
              TargetFixture.setGodMode(true, 64) == 6 && !TargetFixture.godEnabled() && TargetFixture.health() == 63 &&
              TargetFixture.setGodMode(true, 63) == 0 && TargetFixture.godEnabled() &&
              TargetFixture.setHealth(100, 7) == 4 && tickHealth() == 100 &&
              TargetFixture.setGodMode(false, 99) == 6 && TargetFixture.health() == 100 &&
              TargetFixture.setGodMode(false, 100) == 0 && !TargetFixture.godEnabled() &&
              TargetFixture.health() == 63 && tickHealth() == 62 &&
              TargetFixture.setHealth(62, 1) == 0 && tickHealth() == 0 && tickHealth() == 0 &&
              bufferHealth() == 25, "status names and independent typed fixture apply, tick and rollback");
    }
}
