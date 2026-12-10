# Windows

OverlayKit shows one presentation at a time, plus temporary helpers.

| Presentation | What it is |
|---|---|
| Main | The full panel: tabs, search, every control. 300dp wide by default; height follows its content up to 62% of the screen. |
| Mini | A 248dp panel with the pinned controls. Fully interactive. |
| Bubble | A 48dp circle. Tap to reopen the last panel. |
| Hidden | No overlay windows at all. Values and the engine connection stay. |

<img src="images/07_mini_and_bubble_dark.png" width="300" alt="Mini panel and bubble">

## Transitions

```
Main --minimize--> Mini --collapse--> Bubble --tap--> last used (Main or Mini)
Main / Mini / Bubble --hide--> Hidden --show--> last visible presentation
any --stop--> service ends
```

```kotlin
sdk.minimize(); sdk.collapse(); sdk.restoreMain(); sdk.openMini(); sdk.hide(); sdk.show()
sdk.observePresentation { p -> /* HIDDEN, BUBBLE, MINI or MAIN */ }
```

`minimizeTo = MinimizeTarget.BUBBLE` skips Mini. `sdk.bubbleTapTarget` can force Main or Mini.

Only the current presentation has a window. The others hold no views and no touch area.

## Moving and resizing

- Drag the header (or the bubble) to move. Buttons in the header keep their taps; a drag only
  starts after the system touch slop.
- Panels snap to a screen edge when released within 20dp of it. The bubble always snaps to the
  nearest edge, or follows a fling.
- The small grip in the Main panel's corner sets its width and maximum height.
- Positions are saved per orientation as fractions of the free space, so a rotated or resized
  screen still puts the panel in a sensible place. Windows are always clamped inside the area
  between system bars and cutouts.
- Drag the bubble onto the ✕ that appears at the bottom to hide everything.

## Sub-pages and menus

Editors, pickers and confirmations open inside the window that asked for them. The header shows
Back and the page title, and a **Done** action when there is something to commit.

Short menus (row long-press, dropdowns up to seven options) open anchored to the row, below
it or above it. If neither fits, they open as a page. A menu never changes the window size.

<img src="images/10_panel_settings_light.png" width="300" alt="Panel settings page">

The ⋮ button opens the Panel page: theme, high contrast, Mini, bubble, hide and stop.

## Keyboard

Windows do not take focus, so the app underneath keeps its keyboard and input. When an editor
needs typing, its window becomes focusable, moves to the top of the screen so the keyboard does
not cover it, and shows the keyboard. Done, Back or leaving the page returns it to
non-focusable and puts it back where it was.

## Back

On Android 12L and older, Back arrives as a key event. On Android 13 and later OverlayKit
registers an `OnBackInvokedCallback` while a window is focusable. Back closes a menu first, then
the current page, then search. Every page also has an on-screen Back button, so nothing depends
on the system gesture.

## Touches

Each window is exactly as large as what it draws. There are no full-screen transparent layers,
so touches outside a panel reach the app underneath. The bubble's ✕ target is not touchable and
uses 80% opacity, the limit Android 12 sets for windows that let touches pass through.

## Rotation and configuration changes

The service forwards `onConfigurationChanged` to `sdk.onConfigurationChanged()`, which rebuilds
the visible window with the new bounds. Values are kept. An editor page that was open is closed
(see [status.md](status.md)).
