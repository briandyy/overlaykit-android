# Accessibility

What is implemented, and what has not been checked with real assistive technology yet.

## Implemented

- Touch targets: rows are at least 48dp tall (44dp in Mini). Icon buttons are 44dp. The bubble's
  touch area is at least 48dp even when it is drawn smaller.
- Roles: the custom switch, checkbox and slider report themselves as `Switch`, `CheckBox` and
  `SeekBar`. The slider exposes its range, scroll forward/backward and, on Android 7+, set-progress.
  The color plane and strips do the same, and the HEX field is a typed alternative to dragging.
- State descriptions (Android 11+): selected tabs, segments and options; expanded and collapsed sections.
- Window titles (Android 9+): each panel and page sets an accessibility pane title, so TalkBack
  announces it when it appears.
- Status lines are polite live regions. Every state is written out as text; color is never the
  only signal.
- Long-press menus have a TalkBack action ("More options"), and the bubble has actions for
  Open main window, Open mini window and Hide.
- Text scales with the system font size. Labels wrap to two lines before truncating.
- Motion is limited to short transitions (130 to 180 ms) and is skipped entirely when the user
  turns animations off. Nothing animates while idle.
- Haptics use `VIRTUAL_KEY`, which follows the system touch feedback setting.

## Not yet verified

- A full TalkBack pass on a device.
- Layout at 200% font size on a small phone.
- Right-to-left languages.
- Switch Access and keyboard-only navigation beyond the slider's D-pad support.
