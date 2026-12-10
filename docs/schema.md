# JSON schema

A panel can be described in JSON and loaded at runtime. The file is validated completely
before anything is created. If it has an error, nothing changes and you get the list of errors.

```kotlin
val json = assets.open("features.json").bufferedReader().use { it.readText() }
when (val result = sdk.loadSchema(json, main) { key -> myStrings[key] ?: key }) {
    is SchemaResult.Ok -> result.document.warnings.forEach { Log.w("Schema", it) }
    is SchemaResult.Error -> result.errors.forEach { Log.e("Schema", it) }
}
```

The lambda turns label keys into display text, so the file stays language-neutral.

## Example

```json
{
  "schemaVersion": 1,
  "categories": [{ "id": "display", "labelKey": "cat.display" }],
  "features": [
    { "id": "enabled", "labelKey": "feature.enabled", "category": "display",
      "component": "toggle", "valueType": "boolean", "default": false, "quickAccess": true },
    { "id": "amount", "labelKey": "feature.amount", "category": "display",
      "component": "slider", "valueType": "number", "default": 50,
      "constraints": { "min": 0, "max": 100, "step": 1, "unit": "%" },
      "commitPolicy": "onRelease", "requires": ["enabled"] },
    { "id": "quality", "labelKey": "feature.quality", "category": "display",
      "component": "dropdown", "valueType": "optionId", "default": "medium",
      "options": [
        { "id": "low", "labelKey": "quality.low" },
        { "id": "medium", "labelKey": "quality.medium" }
      ] }
  ]
}
```

Each category becomes a tab with one section.

## Fields

| Field | Required | Notes |
|---|---|---|
| `schemaVersion` | yes | Must be `1`. Any other version is rejected. |
| `id` | yes | `[A-Za-z0-9_.-]{1,64}`, unique |
| `labelKey`, `descriptionKey` | no | Passed to your resolver; `id` is used if missing |
| `category` | yes | Must match a category id |
| `component` | yes | See the table below |
| `valueType` | yes | Must match the component |
| `default` | yes | Validated against type, range and options |
| `constraints` | numbers | `min`, `max` (required), `step`, `unit` |
| `options` | choices | Non-empty, unique ids |
| `commitPolicy` | no | `immediate` (default), `onRelease`, `explicit` |
| `requires` | no | Ids of boolean features; cycles are rejected |
| `binding` | no | `engine` (default) or `local` |
| `quickAccess` | no | Adds the control to the default Mini contents |

| `component` | `valueType` |
|---|---|
| `toggle`, `checkbox` | `boolean` |
| `slider`, `stepper`, `number` | `number` |
| `dropdown`, `segmented` | `optionId` |
| `multiselect` | `optionIds` (default is an array) |
| `text` | `text` |
| `color` | `color` (default is `"#RRGGBB"` or `"#RRGGBBAA"`) |

## Safety limits

Schemas are treated as untrusted input:

- at most 256,000 characters, nesting depth 24, 5,000 entries and 1,000 features;
- duplicate keys, trailing content and non-finite numbers are errors;
- unknown fields are ignored and reported as warnings;
- there is no way to reference code, classes or callbacks. Buttons with actions can only be
  created from Kotlin.
