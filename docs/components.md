# Components

All builders live on `SectionHandle`. Every builder takes a stable `id` (letters, digits, `.`,
`_`, `-`; unique in the session) and returns a handle. Value controls accept
`binding = BindingKind.LOCAL | ENGINE` (default `ENGINE`) and an optional `description`.

<img src="images/02_main_light.png" width="320" alt="Main panel, Linen theme"> <img src="images/09_states_full_dark.png" width="280" alt="Every status shown in the dark theme">

## Containers

```kotlin
val main = sdk.window("main", "Controls") {
    minimizeTo = MinimizeTarget.MINI   // or BUBBLE
    resizable = true
    preferredWidthDp = 300
    stylePreset = "paper"              // "graphite" (dark) or "paper" (Linen, light)
}
val tab = main.tab("display", "Display")
val section = tab.section("general", "General", collapsible = true)
```

A section is a caption plus one card. Rows inside it are separated by hairlines. A collapsed
section builds no views for its children.

## Toggle and checkbox

```kotlin
val on = section.toggle("enabled", "Enable effect", default = false)
val check = section.checkbox("grid", "Show grid")
```

The switch is drawn by OverlayKit, so it looks the same on every Android version. Off is an
outlined track (it keeps 3:1 contrast); on is a filled accent track. Tapping anywhere on the row
toggles it. TalkBack reads it as a switch.

## Slider

```kotlin
val amount = section.slider("amount", "Amount", min = 0, max = 100, default = 50,
    step = 1, unit = "%", commitPolicy = CommitPolicy.ON_RELEASE)
amount.setRange(0, 200)
amount.setStep(5)
```

The current value sits on the right of the label. Tapping it opens the number editor.

## Stepper and number input

```kotlin
section.stepper("count", "Count", min = 0, max = 10, default = 3)
section.numberInput("interval", "Refresh interval", min = 0.5, max = 10, default = 2, step = 0.5, unit = "s")
```

<img src="images/04b_number_page_light.png" width="300" alt="Number editor">

The number editor shows the value large and editable, with step buttons, a slider and the
range. Partial input such as `-` or `1.` is kept while typing. Out-of-range or non-numeric
input shows an error and is not submitted.

## Dropdown and segmented control

```kotlin
val quality = section.dropdown("quality", "Quality", listOf(
    Option("low", "Low"),
    Option("medium", "Medium"),
    Option("high", "High", description = "Uses more resources"),
    Option("ultra", "Ultra", enabled = false, disabledReason = "Needs a newer device"),
), selectedId = "medium", allowClear = false)

section.segmented("mode", "Mode", listOf(Option("auto", "Auto"), Option("manual", "Manual")), "auto")
```

<img src="images/03_dropdown_menu_dark.png" width="300" alt="Dropdown menu">

Up to seven options open as a menu anchored to the row. Longer lists, or `searchable = true`,
open a page with search.

`setOptions` replaces the list at runtime. The selection is kept by id. If the selected option
disappears, the row keeps its last known name and says it is no longer offered. OverlayKit never
picks a replacement and never submits a change on its own.

## Multi-select

```kotlin
section.multiSelect("layers", "Layers", options, selectedIds = setOf("grid"))
```

<img src="images/05_multiselect_page_light.png" width="300" alt="Multi-select page">

Selections are a local draft until **Done**. Back discards them.

## Text input

```kotlin
val name = section.textInput("name", "Panel name", hint = "Not set", maxLength = 40)
name.setValidator { if (it.isBlank()) "Cannot be empty" else null }
```

Defaults to `BindingKind.LOCAL`.

## Color picker

```kotlin
section.colorPicker("accent", "Accent color", default = 0xFF6AA7F0.toInt(), alphaEnabled = true)
```

<img src="images/06_color_page_dark.png" width="300" alt="Color picker">

Saturation/brightness plane, hue strip, optional alpha strip, HEX field and eight swatches.
The row previews the color while you edit. **Done** commits; Back restores the old value.

Colors are ARGB `Int`s in code. As text they are `#RRGGBB` or `#RRGGBBAA` with alpha last,
which is different from Android's `0xAARRGGBB` integer order.

## Button

```kotlin
section.button("reset", "Restore defaults", confirmVerb = "Restore", destructive = false) {
    section.requestDefaults()
}
```

With `confirmVerb` set, a confirmation page asks first, using that verb instead of "OK".
`setBusy(true, "Restoring…")` disables the button while real work is running.

## Display rows

```kotlin
section.label("note", "Changes apply to the next session.", LabelStyle.SECONDARY)
val fps = section.keyValue("fps", "Frame rate", "60")
fps.setValue("58")
section.divider("sep")
```

## Common handle methods

| Method | Effect |
|---|---|
| `setLabel`, `setDescription` | Change text |
| `setEnabled(false, reason)` | Disable; the reason is shown as status |
| `setVisible`, `setReadOnly` | Hide or lock |
| `requestValue(v)` | Submit a change (a request, not a confirmed value) |
| `setDraftValue(v)` / `clearDraft()` | Preview only |
| `reset()` | Request the default |
| `getValue()` | Confirmed value or `null` |
| `requires(toggle)` | Disable until the toggle is confirmed on |
| `destroy()` | Remove from every window and drop its listeners |
| `section.move(handle, index)` | Reorder |

## Mini panel contents

```kotlin
main.miniWindow { add(enabled); add(amount) }
```

These are defaults. Users long-press any control in the Main panel and choose
**Add to Mini** or **Remove from Mini**. Their choice is saved.
