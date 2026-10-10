# The `.rbxprinthead` Format

JSON, UTF-8. One print head per file. Serialized by `RbxPrintHeadCodec` (Jackson,
`SerializationFeature.INDENT_OUTPUT`). Field names are a stable on-disk/wire contract —
`RbxPrintHead`'s `@JsonProperty` names (`RbxPrintHead.java:14-15`) — renaming one is a breaking
change for every bundled file and any user print head saved by an older build.

**No version field.** Same gap `RBXMATERIAL_FORMAT.md` documents for `.rbxmaterial`: a future format
change has no migration hook to key off.

## Shape

A real bundled file, byte-faithful (`src/main/resources/printheads/RBX01-DM.rbxprinthead`) — the
only bundled head with a `"D"`-associated nozzle, so it exercises both two-element arrays:

```json
{
  "id" : "RBX01-DM",
  "name" : "Dual Material 0.4mm 0.4mm",
  "description" : "Two independently heated nozzles, one per reel. Prints two materials or a model plus soluble support.",
  "type" : "DUAL_MATERIAL_HEAD",
  "valves" : "FITTED",
  "hardened" : false,
  "zReductionMm" : 0.0,
  "nozzleHeaters" : [ {
    "maximumTemperatureC" : 280,
    "beta" : 4380.0,
    "tcal" : 19193.0
  }, {
    "maximumTemperatureC" : 280,
    "beta" : 4380.0,
    "tcal" : 19193.0
  } ],
  "nozzles" : [ {
    "diameterMm" : 0.4,
    "defaultXOffsetMm" : 14.0,
    "minXOffsetMm" : 13.0,
    "maxXOffsetMm" : 16.0,
    "defaultYOffsetMm" : 4.0,
    "minYOffsetMm" : 3.5,
    "maxYOffsetMm" : 5.5,
    "defaultZOffsetMm" : -0.4,
    "minZOffsetMm" : -3.0,
    "maxZOffsetMm" : 3.0,
    "defaultBOffsetMm" : 1.1,
    "minBOffsetMm" : 0.7,
    "maxBOffsetMm" : 2.0,
    "defaultExtrusionWidthMm" : 0.0,
    "minExtrusionWidthMm" : 0.0,
    "maxExtrusionWidthMm" : 0.0,
    "associatedExtruder" : "D"
  }, {
    "diameterMm" : 0.4,
    "defaultXOffsetMm" : 0.0,
    "minXOffsetMm" : -1.0,
    "maxXOffsetMm" : 1.5,
    "defaultYOffsetMm" : 4.0,
    "minYOffsetMm" : 3.5,
    "maxYOffsetMm" : 5.5,
    "defaultZOffsetMm" : -0.4,
    "minZOffsetMm" : -3.0,
    "maxZOffsetMm" : 3.0,
    "defaultBOffsetMm" : -1.1,
    "minBOffsetMm" : -2.0,
    "maxBOffsetMm" : -0.7,
    "defaultExtrusionWidthMm" : 0.0,
    "minExtrusionWidthMm" : 0.0,
    "maxExtrusionWidthMm" : 0.0,
    "associatedExtruder" : "E"
  } ]
}
```

## Field reference

### Head — 9 fields, constructor order (`RbxPrintHead.java`)

| Field | JSON type | Unit | Description |
|---|---|---|---|
| `id` | string | — | Head type code, e.g. `"RBX01-DM"`, or a `"U..."` user id. Doubles as the filename stem and the shadow key — see "Identity" below. |
| `name` | string | — | Human-friendly name, e.g. `"Dual Material 0.4mm 0.4mm"`. |
| `description` | string | — | One-paragraph description shown in the print head library UI. Optional — absent/`null` for a user head or a legacy import, which carry none. |
| `type` | string | — | `HeadType` enum constant name (`STYLUS_HEAD`, `SINGLE_MATERIAL_HEAD`, `DUAL_MATERIAL_HEAD`). |
| `valves` | string | — | `ValveType` enum constant name (`FITTED`, `NOT_FITTED`). |
| `hardened` | boolean | — | Hardened-steel nozzles, safe for abrasive (carbon/glass-filled) filaments. Optional, defaults to `false` when absent. Only `RBXDV-S1` is `true` in the bundled set. Informational today — nothing in `rbxslicer-*` gates a material on it yet. |
| `zReductionMm` | number | mm | Z-height allowance the head consumes (legacy `spiralOffset = 0.5 + zReduction`, model-too-high checks). See "The `zReductionMm` Jackson trap" below for why this field carries an explicit `@JsonProperty`. No reader in `rbxslicer-*` today — see Consumers. |
| `nozzleHeaters` | array of objects | — | One entry per physical heater — see below. Not one per nozzle; see "Nozzles, heaters, and extruders". |
| `nozzles` | array of objects | — | One entry per orifice — see below. |

### `NozzleHeater` — 3 fields, constructor order

| Field | JSON type | Unit | Description |
|---|---|---|---|
| `maximumTemperatureC` | integer | °C | Safety cutoff. 260/280/300 across the bundled set. |
| `beta` | number | K (dimensionless constant) | Thermistor beta value, Steinhart-Hart-style. `4380.0` on every bundled heater. |
| `tcal` | number | Ω (calibration constant) | Thermistor calibration resistance. `19193.0` on every bundled heater. |

Passed verbatim into the head EEPROM (`VirtualPrinterState.head()`); no other reader.

### `Nozzle` — 17 fields, constructor order

| Field | JSON type | Unit | Description |
|---|---|---|---|
| `diameterMm` | number | mm | Nominal orifice diameter. → Cura `machine_nozzle_size`. |
| `default/min/maxXOffsetMm` | number | mm | Machine-coordinate X offset from the head's reference position. `default` → Cura `machine_nozzle_offset_x`. |
| `default/min/maxYOffsetMm` | number | mm | As above, Y axis. `default` → Cura `machine_nozzle_offset_y`. |
| `default/min/maxZOffsetMm` | number | mm | Head-EEPROM Z calibration offset. No `rbxslicer-*` reader beyond the EEPROM round-trip. |
| `default/min/maxBOffsetMm` | number | mm | Head-EEPROM calibration offset on the Robox B (valve/needle) axis. **Not** the gcode `B` word — see below. |
| `default/min/maxExtrusionWidthMm` | number | mm | `0.0` on every bundled nozzle; absent from both legacy test fixtures (see "Legacy mapping"). No reader. |
| `associatedExtruder` | string | — | Extruder letter (`"E"`, `"D"`), matching legacy `Extruder.getExtruderLetterForNumber` (`0`→`"E"`, `1`→`"D"`). Looked up via `RbxPrintHead.getNozzleIndexForExtruder` (`equalsIgnoreCase`, `RbxPrintHead.java:73-81`). |

## Nozzles, heaters, and extruders

The three counts on a head — `nozzles.size()`, `nozzleHeaters.size()`, and the number of distinct
`associatedExtruder` values — are independent, not interchangeable:

- `RBX01-SM` and `RBX01-S2` each have **two nozzles that are both `associatedExtruder: "E"`** — two
  orifices (0.3mm and 0.8mm) fed by one extruder — while carrying only **one** `nozzleHeaters` entry.
  `nozzles.size()` is therefore not the extruder count.
- `rbxslicer-workflow`'s `CuraSettingsAssembler` nonetheless uses `getNozzles().size()` directly as
  Cura's `machine_extruder_count`/`extruders_enabled_count`. `rbxslicer-printprofile`'s
  `PostProcessorSettingsAdapter` deliberately does **not** do this — it derives its own nozzle count
  from `roboxSettings.ejectionVolume`'s array length instead, and its javadoc says so.
- `RbxPrintHead.getNozzleIndexForExtruder(String)` returns `Optional.empty()` when no nozzle matches
  (case-insensitive on the extruder letter). `rbxslicer-workflow`'s `PostProcessorFactory` swallows a
  miss with `.orElse(0)` — a model assigned to an extruder letter absent from the head silently prints
  on nozzle index 0 rather than failing.

## B offsets are not the gcode `B` word

`default/min/maxBOffsetMm` are head-EEPROM calibration values in millimetres on the Robox B
(valve/needle) axis. They are unrelated to the `B` word `rbxslicer-postprocessor` writes into sliced
gcode, which is a 0–1 open/close fraction, not a position (`rbxslicer-postprocessor/GCODE_POSTPROCESSING.md`:
`B1.0` = fully open, `B0` = fully closed). Nothing in `rbxslicer-*` reads a nozzle's B offsets except
`VirtualPrinterState` writing them back into the synthesised head EEPROM response — don't confuse the
two when tracing a `B` value through the pipeline.

## `HeadType`/`ValveType`, and the `zReductionMm` Jackson trap

Both enums serialize as their bare constant name — no `@JsonValue`, no `@JsonEnumDefaultValue`, and
critically **no `fromCode`-style fallback**. An unrecognised `"type"` or `"valves"` string is a hard
Jackson parse failure for that file: `RbxPrintHeadCodec` has no relaxed-parsing mode, so
`PrintHeadLibraryManager` logs a warning and skips the whole file. This is a deliberate divergence
from `.rbxmaterial`, where an unrecognised `material` code falls back to `MaterialType.SPC` rather
than dropping the file.

`RbxPrintHead.getZReductionMm()` carries an explicit `@JsonProperty("zReductionMm")`
(`RbxPrintHead.java:64`): Jackson's legacy getter-name mangling collapses a leading two-capital run
(`getZReductionMm` → `"ZReductionMm"` → mangled to `"zreductionmm"`), which would otherwise diverge
from the `"zReductionMm"` name declared via `@JsonProperty` on the constructor parameter and break
the read/write round trip. Watch for the same trap on any future field whose property name starts
with a single lowercase letter immediately followed by a capitalized word (`z` + `Reduction`, cf. an
`x`/`y` prefix elsewhere) — mid-word occurrences like `defaultXOffsetMm` are unaffected, since the
capital run isn't at the start of the mangled name.

## The bundled set and distribution

| id | name | type | valves | hardened | zReductionMm | heaters (maxTempC) | nozzles (diameterMm / extruder) |
|---|---|---|---|---|---|---|---|
| `RBX01-DM` | Dual Material 0.4mm 0.4mm | `DUAL_MATERIAL_HEAD` | `FITTED` | no | 0.0 | 2 × 280 | 0.4/`D`, 0.4/`E` |
| `RBX01-SM` | Single Material 0.3mm 0.8mm | `SINGLE_MATERIAL_HEAD` | `FITTED` | no | 0.0 | 1 × 260 | 0.3/`E`, 0.8/`E` |
| `RBX01-S2` | Single Material v2 0.3mm 0.8mm | `SINGLE_MATERIAL_HEAD` | `FITTED` | no | 0.0 | 1 × 280 | 0.3/`E`, 0.8/`E` |
| `RBXDV-S1` | SingleX Experimental 0.6mm | `SINGLE_MATERIAL_HEAD` | `NOT_FITTED` | **yes** | 4.0 | 1 × 300 | 0.6/`E` |
| `RBXDV-S3` | SingleLite | `SINGLE_MATERIAL_HEAD` | `NOT_FITTED` | no | 4.0 | 1 × 280 | 0.4/`E` |

`STYLUS_HEAD` is a declared `HeadType` constant with no bundled head of that type —
`rbxslicer-workflow`'s `PostProcessorFactory` gates on the structural type regardless, since no id
for a stylus head exists to gate on instead.

## Identity, filenames, and the override model

A file's `id` is both its filename stem and its shadow key — the same model `.rbxmaterial` uses.
`PrintHeadLibraryManager` loads the bundled default set, then a user directory's `.rbxprinthead`
files: a user file whose `id` matches a bundled default shadows it (`PrintHeadOrigin.OVERRIDDEN`,
replacing the default in place in list order); one with no match is appended
(`PrintHeadOrigin.USER`, sorted by id); an unmatched bundled entry is `PrintHeadOrigin.DEFAULT`.
`saveUserPrintHead` writes `id + ".rbxprinthead"` verbatim and never rewrites it — the id is not
sanitised, so an id containing a path separator would escape the user directory. User ids are
`"U"` followed by the first 15 uppercase hex characters of a UUID, retried until unique.

The user-override directory is DI-resolved (`PrintHeadInjectFactory`) from
`rbxslicer.userdir.printheads`, else `rbxslicer.userdir` + `/printheads`, else
`~/.rbxslicer/printheads`; either property set to the literal `"none"` disables the user layer.

**Cross-format id coupling:** a head's `id` also appears verbatim in every `.rbxprinter`'s
`compatibleHeads` array (`rbxslicer-printer`, see `RBXPRINTER_FORMAT.md`) and as a directory name
under `rbxslicer-printprofile`'s bundled `printprofiles/<headId>/` tree. Renaming or removing a
bundled head id breaks both.

## The bundled set and `index.json`

`src/main/resources/printheads/` ships 5 `.rbxprinthead` files plus `index.json` — a flat JSON array
of bare filenames, on one line (classpath resources inside a jar can't be directory-listed, so
`PrintHeadLibraryManager` reads this to know what to load). Both are committed to source control,
produced once by `LegacyHeadMigrator` from the legacy `.roboxhead` catalog, and not regenerated at
build or run time. The migrator names output files by **id**, while the legacy source *filename*
supplied `name` — so migrated filenames differ from the legacy ones
(`SingleLite.roboxhead` → `RBXDV-S3.rbxprinthead`). `description`/`hardened` have no legacy source and were added to the committed files by hand afterwards — re-running the migrator would drop them (`LegacyRoboxHeadReader` emits `null`/`false`), so re-apply them. If the legacy catalog changes, re-run the
migrator and commit the new output — don't hand-edit the generated files except to fix a one-off
data bug.

## Legacy `.roboxhead` mapping

Unlike `.roboxfilament`, `.roboxhead` is already JSON — `LegacyRoboxHeadReader` is a straight field
rename, not a format translation.

### Head level

| Legacy key | `.rbxprinthead` field | Notes |
|---|---|---|
| `version` | *(dropped)* | Parsed then discarded. Both legacy fixtures carry `"version" : 2`. `.rbxprinthead` has no version field. |
| `typeCode` | `id` | |
| *(none)* | `name` | No legacy source key — caller-supplied, conventionally the source file's base name. |
| *(none)* | `description` | No legacy source key — `null` on import. |
| `type` | `type` | Same enum constant names. |
| `valves` | `valves` | Same enum constant names. |
| *(none)* | `hardened` | No legacy source key — `false` on import. |
| `zReduction` | `zReductionMm` | Unit suffix added. |
| `nozzleHeaters[]` | `nozzleHeaters[]` | Element-wise, see below. |
| `nozzles[]` | `nozzles[]` | Element-wise, see below. |

### Nozzle heater

| Legacy key | `.rbxprinthead` field |
|---|---|
| `maximum_temperature_C` | `maximumTemperatureC` |
| `beta` | `beta` |
| `tcal` | `tcal` |

### Nozzle

All 16 numeric keys gain an `Mm` unit suffix (matching `RbxMaterial`'s `diameterMm` convention);
`associatedExtruder` is unchanged: `diameter`→`diameterMm`, `defaultXOffset`→`defaultXOffsetMm`,
`minXOffset`→`minXOffsetMm`, `maxXOffset`→`maxXOffsetMm`, `defaultYOffset`→`defaultYOffsetMm`,
`minYOffset`→`minYOffsetMm`, `maxYOffset`→`maxYOffsetMm`, `defaultZOffset`→`defaultZOffsetMm`,
`minZOffset`→`minZOffsetMm`, `maxZOffset`→`maxZOffsetMm`, `defaultBOffset`→`defaultBOffsetMm`,
`minBOffset`→`minBOffsetMm`, `maxBOffset`→`maxBOffsetMm`,
`defaultExtrusionWidth`→`defaultExtrusionWidthMm`, `minExtrusionWidth`→`minExtrusionWidthMm`,
`maxExtrusionWidth`→`maxExtrusionWidthMm`.

The three `*ExtrusionWidth` keys are absent from both real legacy test fixtures — the migrator
emitted `0.0` for all three on every bundled nozzle, via Jackson's default-`0` behaviour for a
missing primitive rather than an explicit optional-key default (see "Known limits").

## Consumers

| Consumer | What it reads |
|---|---|
| `rbxslicer-workflow`'s `MachineSettings.perExtruder` | `Nozzle.diameterMm` → Cura `machine_nozzle_size`; `associatedExtruder` → `machine_nozzle_id`; `defaultX/YOffsetMm` → `machine_nozzle_offset_x`/`_y` |
| `rbxslicer-workflow`'s `CuraSettingsAssembler` | `nozzles.size()` → `machine_extruder_count`/`extruders_enabled_count`; per-index nozzle → per-extruder settings |
| `rbxslicer-workflow`'s `PostProcessorFactory` | `type` (→ post-processor `HeadType`, gates `OPEN_AND_CLOSE_NOZZLES` off for `STYLUS_HEAD`), `id` (head type code passed to `PostProcessor`), `nozzles[].associatedExtruder` (extruder list), `getNozzleIndexForExtruder` (object→nozzle map, `.orElse(0)` on a miss) |
| `rbxslicer-workflow`'s `PrintContext` | Holds the whole `RbxPrintHead`; throws `IllegalStateException` if no head is resolved |
| `rbxslicer-printer`'s `VirtualPrinterState.head()` | `id`, `nozzleHeaters` (size, `maximumTemperatureC`/`beta`/`tcal`), `nozzles` (size, X/Y/Z/B offsets) → synthesised head EEPROM response. Missing heater/nozzle → `0f`. Reads nothing else — not `valves`, `zReductionMm`, `name`, `type`, or any min/max. |
| `rbxslicer-printer`'s `PrinterStatePoll`/`HeadState`/`VirtualPrinterConfig` | Resolve/hold an `Optional<RbxPrintHead>` by `id`; an unrecognised EEPROM type code yields a `HeadState` with no head, not an error |
| `rbxslicer-printprofile` | Profiles are keyed by head `id` (bundled resource tree has one directory per bundled head id) — does not import `RbxPrintHead` itself |
| `rbxslicer-postprocessor` | Deliberately clones its own 3-constant `HeadType` rather than depending on this module (module CLAUDE.md §19 decision); `PostProcessorFactory.mapHeadType` bridges the two |

**No reader anywhere in `rbxslicer-*` today** for `zReductionMm`, `name`, `valves`, or any
`min*`/`max*`/`*ExtrusionWidthMm` field. (`zReductionMm` is consumed only by the legacy app's
model-too-high / spiral-offset checks.) `rbxslicer-ui` reads nothing from this module.

## Known limits

- **No version field.** The legacy format had one (`"version": 2`); the new format deliberately
  drops it, with no migration hook for a future format change.
- **Missing numeric key silently becomes `0`/`0.0f`.** All `Nozzle`/`NozzleHeater` numerics are Java
  primitives — a missing key parses without warning. This is not hypothetical: the three
  `*ExtrusionWidth` keys hit this path on every bundled nozzle (see "Legacy mapping").
- **Missing string/enum/list field silently becomes `null`, with no guard.** `id`, `name`, `type`,
  `valves`, `associatedExtruder`, `nozzles`, `nozzleHeaters` are reference types assigned unchecked
  in the constructor. A file missing `nozzles` parses fine and NPEs on first use
  (`getNozzleIndexForExtruder`, `getNozzles().size()`).
- **Unrecognised enum value drops the whole file**, unlike `.rbxmaterial`'s `fromCode` fallback — see
  "`HeadType`/`ValveType`" above.
- **`FAIL_ON_UNKNOWN_PROPERTIES` is left at Jackson's default (`true`).** A stray/extra JSON key is a
  hard parse failure for that file, logged and skipped by the manager rather than partially applied.
  A raw `.roboxhead` renamed to `.rbxprinthead` will not load — `version`/`typeCode`/`zReduction` are
  all unrecognised keys under the new names.
- **`id` is never sanitised on save.** `saveUserPrintHead` writes `id + ".rbxprinthead"` verbatim.
- **Duplicate user ids: first loaded wins**, with a warning — directory-listing order decides which
  file is kept.
- **No validation layer.** A nozzle with `min > max`, an absurd diameter, or a heater with
  `maximumTemperatureC: 0` is accepted silently.
