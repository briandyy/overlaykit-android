# Theming

## Schemes

| Scheme | id | Character |
|---|---|---|
| Graphite | `graphite` | Dark. Near-black panel, charcoal cards, blue accent. Default. |
| Linen | `paper` | Light. Parchment panel `#ECE5D8`, ivory cards `#FAF6EE`, ink-blue accent `#2C5AA0`. Chosen so a light panel does not blend into the white UI of most apps. |
| High contrast | `high-contrast` | Black and white with a yellow accent. Applied on top of either scheme as an accessibility override. |

```kotlin
sdk.setAppearance("paper")
sdk.setAppearance(sdk.appearance.copy(highContrast = true, density = Density.COMPACT))
```

The user can switch themes from the Panel page (⋮). The choice is saved. Changing the theme
rebuilds the visible window; values are not affected.

## Tokens

Every color in the UI comes from `ColorScheme`. There are no hardcoded colors in the widgets.

| Token | Used for |
|---|---|
| `background` | Panel |
| `card` | Grouped rows |
| `raised` | Menus, the selected segment |
| `sunken` | Fields, tracks, tonal buttons |
| `textPrimary`, `textSecondary`, `textDisabled` | Text |
| `accent`, `onAccent` | Filled things (switch on, slider fill, primary button) and their content |
| `accentText` | Accent-colored text on any surface |
| `hairline`, `divider` | Window edge, row separators |
| `borderStrong` | Outlines that identify a control (off switch, checkbox) |
| `success`, `warning`, `error` | Status text |

`accent` and `accentText` are separate because a blue that works as a fill is often too dark or
too light to read as text on the same background.

Sizes come from `ResolvedTheme`: panel radius 20dp, card radius 14dp, control radius 10dp, title
16sp, labels 15sp, values 14sp, captions 12sp. `Density` sets row padding and minimum height
(44, 48 or 56dp).

## Contrast

`Themes.contrastProblems(scheme)` checks the pairs that matter against WCAG 2.2 AA: 4.5:1 for
text on every surface, 3:1 for control outlines and the accent fill. A unit test runs it on
every shipped scheme, so a color change that breaks contrast fails the build.

## Adding a scheme

Add a `ColorScheme` to `Themes.ALL` with all tokens filled in, then run the tests. Colors are
written as `#RRGGBB` or `#RRGGBBAA`.
