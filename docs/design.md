# Design notes

The panel floats over someone else's app, so it has two jobs: be easy to operate with one thumb,
and stay out of the way. Most decisions below follow from that.

## Size

- Main is 300dp wide and only as tall as its content, capped at 62% of the screen. A panel with
  four controls is short.
- Mini is 248dp. The bubble is 48dp.
- Editors open inside the panel instead of in a new window, so the footprint does not grow when
  you edit a value.

## Layout

Controls are grouped in cards with a small caption above each group, the pattern used by HyperOS
settings and Material 3 lists. Every row has the label on the left and the value or control on the
right, so you can scan values down one edge. Rows are 48dp. Separators are hairlines inset to the
text, not full-width lines.

There is one accent color. It is used for things that are on or selected and for primary actions.
Everything else is neutral, so the accent stays meaningful.

## Surfaces

Four tonal levels per scheme: `background` (the panel), `card`, `raised` (menus, selected segment)
and `sunken` (fields and tracks). The light scheme, Linen, is a warm parchment instead of white.
White panels disappear on top of white apps; parchment with an ink-blue accent stays visible on
both light and dark backgrounds without needing a heavy shadow.

## Controls

OverlayKit draws its own switch, checkbox and slider instead of using platform widgets, because
platform widgets look different on every Android version and every manufacturer skin. The off
state of the switch is an outlined track, so off is recognizable without relying on color.

## Editors

<img src="images/04b_number_page_light.png" width="260" alt="Number editor"> <img src="images/04c_text_page_dark.png" width="260" alt="Text editor">

- The value is the largest thing on the page and sits in a sunken box.
- The commit action is a small **Done** in the header, where Back is. There is no full-width button
  at the bottom.
- The number editor puts − and + next to the value and the slider below it, with the range written
  at both ends.
- The text editor shows a character counter.
- Multi-select shows "N selected" and a Clear action above the list.

## Motion

Three transitions: a window appears (160 ms, scale from 96% and fade), a page slides in (150 ms) and
a menu fades in (120 ms). Nothing loops or animates while idle. With system animations off, all three
are skipped.

## Things avoided on purpose

Gradients, glass blur, glowing shadows, large rounded buttons that fill the width, icons in front of
every label, and decorative color. They add visual weight to a window that is supposed to be small.
