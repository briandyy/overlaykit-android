package dev.overlaykit.target;

import dev.overlaykit.engine.NativeEngine;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class BridgeTest {
    private static final String ID = "host.health";

    private static byte[] bytes(int value) {
        return ByteBuffer.allocate(4).order(ByteOrder.nativeOrder()).putInt(value).array();
    }

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        System.out.println("PASS " + name);
    }

    public static void main(String[] args) {
        long offset = TargetFixture.healthOffset();
        check(offset == 0 && TargetFixture.health() == 100 && NativeEngine.nativePing() != null &&
              NativeEngine.nativeModuleBase("libtarget.so") != 0 &&
              NativeEngine.nativeModuleBase("missing.so") == 0, "JNI fixture and module metadata");

        check(NativeEngine.nativePatchApply(ID, offset, bytes(100), bytes(42)) == NativeEngine.OK &&
              NativeEngine.nativePatchState(ID) == NativeEngine.OK && TargetFixture.health() == 42,
              "apply changes owned health");
        check(NativeEngine.nativePatchApply(ID, offset, bytes(42), bytes(7)) == NativeEngine.DUPLICATE_ID &&
              TargetFixture.health() == 42, "duplicate ID preserves active patch");
        check(NativeEngine.nativePatchApply("overlap", offset, bytes(42), bytes(7)) == NativeEngine.OVERLAP &&
              !TargetFixture.setHealth(7) && TargetFixture.health() == 42, "overlap preserves active patch");
        check(NativeEngine.nativePatchRevert(ID) == NativeEngine.OK && TargetFixture.health() == 100,
              "revert restores owned health");
        check(NativeEngine.nativePatchApply(ID, offset, bytes(99), bytes(7)) == NativeEngine.MISMATCH &&
              TargetFixture.health() == 100, "mismatch leaves health intact");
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
              TargetFixture.health() == 100, "invalid JNI inputs and offsets");
        check("mismatch".equals(NativeEngine.nativeStatusName(NativeEngine.MISMATCH)) &&
              "unknown_status".equals(NativeEngine.nativeStatusName(-1)) &&
              TargetFixture.setHealth(25) && TargetFixture.health() == 25, "status names and fixture setter");
    }
}
