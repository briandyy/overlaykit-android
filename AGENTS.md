# Notes for contributors and coding agents

- Supported range: Android 5.0 to 17 (API 21 to 37), with compile and lint checks. The floor of 21
  is deliberate; see docs/compatibility.md.
- Read docs/status.md before claiming something works. The UI is verified with Robolectric renders
  and a few manual runs on one phone, not on a device matrix.
- Keep `overlaykit/src/main/java/dev/overlaykit/core` free of `android.*` imports. It is tested on
  the plain JVM.
- Put every API-level branch in `platform/` as a direct `Build.VERSION.SDK_INT` check so Lint can see it.
- Editors and menus stay inside their window through `PanelController`. Separate overlay windows
  caused z-order bugs on devices.
- Never fake a confirmation. Engine values change only through `StateStore` responses, snapshots or
  external change events.
- After a UI change, run `./gradlew :overlaykit:testDebugUnitTest` and look at the PNGs in
  `overlaykit/build/snapshots/`.
- `sample/src/test/.../DocSnippets.kt` holds the code from README.md and docs/. If you change the
  public API, update both.
- Writing style for docs: plain sentences, concrete examples, no marketing words, no emoji.

## Temporary test gate

GitHub Actions is disabled until the account billing lock is cleared. The
workflow definitions are in `.github/workflows-disabled/`.

Work is complete when `./gradlew test` and `bash scripts/engine-verify.sh` both
exit 0 in the sandbox and the verification bundle produced by
`bash scripts/engine-bundle.sh` is committed to the working branch.

For engine changes, the temporary test gate also requires
`bash scripts/engine-host-test.sh` to exit 0.

The JNI bridge gate also requires `bash scripts/engine-jni-test.sh` and
`./gradlew :test-target:assembleDebug` to exit 0.
