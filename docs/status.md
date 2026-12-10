# Status

Last updated: December 2026.

## Works

- Everything in [components.md](components.md), in both the Main and Mini panels.
- Main, Mini, bubble and hidden states with saved positions per orientation.
- Editors, pickers and confirmations as pages inside the panel; anchored menus.
- Request, confirmation, failure, timeout, disconnect and mismatch handling, with a status line
  for each.
- Graphite, Linen and high contrast themes. Three densities.
- JSON schema loading with validation.
- Long-press to add or remove a control from Mini.
- English and Indonesian strings.
- Android 5.0 to 17 at compile and lint level. Release APK of the demo is about 170 KB.

## Verified how

- 65 library tests and 2 demo app tests. 49 are pure logic; the rest render real Views with
  Robolectric and check the images.
- Lint with no errors on both modules.
- Manual use of earlier builds on one phone running a recent Android version.

There is no emulator in the build environment, so the current UI has not been run on Android 5 to
14 devices.

## Known problems

- An editor page that is open during a rotation is closed. The value is kept but unsaved input in
  the field is lost.
- On Android 5 to 10 the usable area is estimated from system bar sizes. Side cutouts in landscape
  are not avoided.
- Search covers controls in the Main panel only.
- The custom renderer API (`ComponentRegistry`) is not stable.
- Published through JitPack only, not Maven Central. The JitPack build has been checked locally
  (`publishReleasePublicationToMavenLocal`, then a separate app consuming the AAR), not yet on
  JitPack's servers.

## Not started

- Instrumented device tests and the end-to-end journeys from the project spec.
- Performance measurements: frame time while dragging, memory while hidden (relevant on Android 18),
  battery.
- A TalkBack pass on a real device.
- Right-to-left layout review.
