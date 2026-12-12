# Testing

GitHub Actions is disabled until the account billing lock is cleared. Its
workflow files are archived in `.github/workflows-disabled/`. The README there
records the reactivation steps.

During the pause, work is complete when these two checks exit 0 in the sandbox
and the verification ZIP is committed to the working branch.

```bash
./gradlew test
bash scripts/engine-verify.sh
bash scripts/engine-bundle.sh
```

The engine verifier requires Bash, the Android build toolchain for this project,
`unzip`, GNU `readelf`, and `sha256sum`. The bundle script also requires `zip`.
Run the verifier before bundling. It extracts the four shared libraries from the
release AAR and checks them against the release APK. The bundle script checks
the manifest and writes `dist/engine-step-1.zip`.

## Unit tests (`overlaykit/src/test/.../core`)

49 tests on plain JVM code, no Android needed:

- state: a request is not a confirmation; success, failure and rollback; timeout leads to a
  resync, never a blind retry; superseded and duplicate responses; mismatched and unverified
  values; disconnects; unavailable and unsupported features; validation; listener re-entry and disposal
- options: selection kept by id after replacement, never auto-selected; search ranking
- numbers: partial input, NaN, overflow, comma decimals, inverted ranges, slider round trips
- colors: HEX with alpha last, HSV round trips, WCAG contrast of every shipped scheme
- geometry: clamping, rotation round trips, popup flipping, edge snapping
- schema: the example document, version mismatch, bad defaults, cycles, size and depth limits

## Rendered screenshots (`overlaykit/src/test/.../ui`, `sample/src/test`)

`UiSnapshotTest` builds a real panel with Robolectric in native graphics mode, draws the actual
Views onto a phone-sized canvas and writes PNGs to `build/snapshots/`. These are the images in
the docs. Animations are turned off so each image is a final frame.

One test is a regression check: opening a menu on a short tab must not make the window taller.

`ActivitySnapshotTest` renders the demo app's launcher screen in light and dark mode.

To refresh the images in `docs/images/`, run the tests and copy the files from both
`build/snapshots` folders.

`demo.gif` in the README is built from the same real Views. The `demoLayers` test writes each
window to `overlaykit/build/demo/` with a transparent background, and a small script composes the
movement, taps and transitions on top of a placeholder app. It is not a screen recording: the
animations between states are drawn by the script, not by OverlayKit.

## The demo harness

The demo app has two kinds of manual checks:

- The Harness tab in the panel drives the simulated adapter: slow responses, rejections,
  no answer, duplicate answers, disconnects, external changes, replacing a dropdown's options,
  and adding or removing controls at runtime.
- The launcher screen has a touch counter. Taps that land beside a panel must reach the app and
  increase the count. A text field checks that the panel does not take the keyboard away, and the
  background buttons (bright, dark, busy) check readability.

## Not covered yet

Instrumented tests on devices, the end-to-end journeys in the project spec, and performance
measurements (frame time, memory, wakeups).
