# The `.rbxmaterial` Format

JSON, UTF-8. One material per file, flat object, no nesting. Serialized by `RbxMaterialCodec`
(Jackson, `SerializationFeature.INDENT_OUTPUT`). Field names are a stable on-disk/wire contract —
`RbxMaterial`'s `@JsonProperty` names — renaming one is a breaking change for every bundled file
and any user material saved by an older build.

**No version field.** Unlike `.rbxproj` (`RbxprojFile`'s version guard), `.rbxmaterial` has no
schema version on the wire. A future format change has no migration hook to key off — see
"Known limits".

## Shape

A real bundled file, byte-faithful (`src/main/resources/materials/RBX-PLA-BK001.rbxmaterial`):

```json
{
  "id" : "RBX-PLA-BK001",
  "name" : "Robox® Black As Night",
  "material" : "PLA",
  "brand" : "Robox®",
  "category" : "Generic",
  "diameterMm" : 1.75,
  "filamentMultiplier" : 1.0,
  "feedRateMultiplier" : 1.0,
  "ambientTemperatureC" : 30,
  "firstLayerBedTemperatureC" : 70,
  "bedTemperatureC" : 65,
  "firstLayerNozzleTemperatureC" : 205,
  "nozzleTemperatureC" : 195,
  "displayColourHex" : "0A0A0D",
  "costGbpPerKg" : 37.89,
  "defaultLengthM" : 240,
  "filled" : false
}
```

## Field reference

The 17 always-present fields, in constructor order, followed by five optional cooling overrides (see "Cooling" below):

| Field | JSON type | Unit | Description |
|---|---|---|---|
| `id` | string | — | Reel/material id, e.g. `"RBX-PLA-BK001"`. Doubles as the filename stem (`MaterialLibraryManager.saveUserMaterial` writes `id + ".rbxmaterial"` verbatim) *and* the shadow key: a user file whose id matches a bundled default overrides it in the effective library. User-minted ids are `"U"` + 15 uppercase hex chars (`generateUserId`, `MaterialLibraryManager.java:201-205`). |
| `name` | string | — | Display name, e.g. `"Robox® Black As Night"`. Snapshotted (with `id`/`brand`/`material`/colour) into a sliced project's `GcodeMaterialRecord` so a cached slice is self-describing. |
| `material` | string | — | `MaterialType` enum constant name (`"PLA"`, `"PTG"`, …) — not the friendly name (`PETG`). See "`MaterialType` — the ordinal wire contract" below. |
| `brand` | string | — | Free text, display/filtering only. `""` when the legacy file omitted it. |
| `category` | string | — | Free text, display/filtering only. `""` when the legacy file omitted it. |
| `diameterMm` | number | mm | Nominal filament diameter. 1.75 on every bundled material except `RBX-ASA-FFBK1.rbxmaterial` (1.71). Emitted as Cura's `material_diameter` (`MaterialSettingsOverlay.java:28`) and into the synthesised reel EEPROM by `VirtualPrinterState.reel` (`VirtualPrinterState.java:92`). Nominal only: with volumetric E output (see below) this value does not affect the extrusion volume the gcode actually encodes — firmware applies the real diameter from the physical reel itself. |
| `filamentMultiplier` | number | ratio, 1.0 = no correction | Extrusion-flow calibration scalar. See "The two calibration scalars" below. |
| `feedRateMultiplier` | number | ratio, 1.0 = no correction | Print-speed calibration scalar. See "The two calibration scalars" below. |
| `ambientTemperatureC` | integer | °C | Target chamber/ambient temperature. **No Cura counterpart** — reaches the printer only via the reel EEPROM path (`VirtualPrinterState.java:91`, `ReelEEPROMDataResponse`), never emitted into gcode. |
| `firstLayerBedTemperatureC` | integer | °C | → Cura `material_bed_temperature_layer_0` (`MaterialSettingsOverlay.java:38`). |
| `bedTemperatureC` | integer | °C | → Cura `material_bed_temperature` (`MaterialSettingsOverlay.java:37`). |
| `firstLayerNozzleTemperatureC` | integer | °C | → Cura `material_print_temperature_layer_0` (`MaterialSettingsOverlay.java:36`). |
| `nozzleTemperatureC` | integer | °C | → Cura `material_print_temperature` (`MaterialSettingsOverlay.java:35`). |
| `displayColourHex` | string | — | Bare `RRGGBB` hex, no leading `#`. Deliberately a plain string, not a JavaFX/Swing colour type — this module has no UI dependency. Consumers that need a CSS-style value re-add the `#` themselves (`VirtualPrinterState.java:97`, `VirtualPrinterConnectionTest:102`). |
| `costGbpPerKg` | number | £/kg | Cost estimation metadata. Legacy default `40` when the optional legacy key was absent. |
| `defaultLengthM` | integer | m | Reel length estimation metadata. Legacy default `240` when the optional legacy key was absent. |
| `filled` | boolean | — | Whether the material is filled (carbon/glass/metal fill, etc.). Legacy default `false` when the optional legacy key was absent. |
| `fanEnabled` | boolean, optional | — | Part-cooling fan on/off → Cura `cool_fan_enabled`. Absent = inherit the `MaterialType` default. |
| `fanSpeedMinPct` | integer, optional | % | Regular fan speed → `cool_fan_speed_min`. Absent = inherit. |
| `fanSpeedMaxPct` | integer, optional | % | Fan speed on the minimum layer time → `cool_fan_speed_max`. Absent = inherit. |
| `bridgeFanSpeedPct` | integer, optional | % | Fan speed while bridging → `bridge_fan_speed` (global in Cura — the highest among the loaded reels is used). Absent = inherit. |
| `fanFullLayer` | integer, optional | layer | Layer at which the fan reaches regular speed → `cool_fan_full_layer`. Absent = inherit. |

## Cooling

The part-cooling (head) fan follows the plastic, so it is material data, not a head-profile setting.
Each of the five fields above is **optional and inherited**: a field that is absent (omitted from the
JSON entirely, never `null`) takes its value from the material's `MaterialType`
(`MaterialType#getDefaultCooling`, a `MaterialCooling`), and `RbxMaterial#getCooling()` resolves the
merge per field. A material that overrides nothing therefore serialises exactly as it did before these
fields existed, so the bundled set and every earlier user file are unchanged. A UI save stores a value
equal to the type's default as absent, so a material keeps inheriting rather than freezing today's
default into its file.

**Precedence at slice time**, lowest to highest (applied by `rbxslicer-workflow`'s
`MaterialSettingsOverlay.applyCooling`/`applyBridgeFanSpeed`): schema default, the `MaterialType`
default, the material's own override, then an explicit value in the print profile (a quality delta, a
user/project profile or a project's `settingOverrides`). A head's bundled base profile no longer sets
any of these keys, so a profile value is always a deliberate choice. `cool_min_layer_time`,
`cool_min_layer_time_fan_speed_max`, `cool_min_speed`, `cool_lift_head` and `bridge_fan_speed_2`/`_3`
stay in the profile: they depend on geometry and head, not the plastic.

**`MaterialType` defaults** (enabled / min % / max % / bridge % / full-speed layer):

| Types | Default | Reasoning |
|---|---|---|
| PLA, PLA/PHA, PCL | on / 100 / 100 / 100 / 2 | Wants full cooling; same as the legacy PLA hack |
| PVB | on / 60 / 100 / 100 / 2 | PLA-like, slightly softer |
| PETG, CO-PET, TPC | on / 30 / 60 / 100 / 3 | Too much fan weakens layer bonds |
| TPU | on / 40 / 80 / 100 / 3 | |
| BVOH, PVOH | on / 50 / 100 / 100 / 3 | Support materials |
| ABS, ASA, mABS, HIPS | on / 15 / 40 / 60 / 3 | Warps with a strong fan; Robox is enclosed |
| PC-ABS, PC, PA12, PA6, PA6/66 | on / 0 / 30 / 50 / 3 | Only short layers and bridges get cooling |
| PP | on / 10 / 30 / 50 / 3 | |
| PEEK, PEKK, PPSU, PPS, PSU, PEI, PVDF | off / 0 / 0 / 0 / 3 | High-temperature engineering plastics: no fan |
| Special | on / 60 / 100 / 100 / 0 | Keeps the old head-profile behaviour for an unknown reel |

These are **slicer-side only**: a reel's EEPROM has no fan field, so `ReelMaterialSync` carries a
bundled material's cooling overrides across a resync and never creates them from a reel.
The values are starting points chosen from general printing guidance, not tuned on Robox hardware.

## The two calibration scalars

`filamentMultiplier` and `feedRateMultiplier` are per-reel calibration trims, not nominal material
properties — two reels of nominally the same filament can carry different values. Real
distribution across the 163 bundled materials:

- `filamentMultiplier`: {0.8, 0.85, 0.9, 0.92, 0.93, 0.95, 0.97, 1.0, 1.05} — **109 of 163 are
  non-1.0** (0.95 alone accounts for 62 files). This is a routinely-exercised correction, not an
  edge case.
- `feedRateMultiplier`: 1.0 on every bundled material except `RLH-PVA-NT001`, at 1.2.

`filamentMultiplier` trims extrusion volume (per-reel flow calibration); `feedRateMultiplier` trims
print speed.

### Where they are applied — this changed with the `rbxslicer-workflow` port

**Legacy:** neither reached the slicer. `HardwarePrinter.printProject`
(`openautomaker-base/.../printerControl/model/HardwarePrinter.java:1860-1877`) pushed both to the
printer over USB at print start — `SET_E/D_FILAMENT_INFO` (0xC8/0xC9) and
`SET_E/D_FEED_RATE_MULTIPLIER` (0xC7/0xC4) — and `Robox-Firmware/src/position.c` applied them at
gcode-parse time: `:202` scales the volumetric E/D word by `filament_multiplier`; `:231-233` scales
`F` by `feed_rate_multiplier`, but only on moves carrying both XYZ and E/D.

**Now:** `rbxslicer-workflow` bakes both directly into the gcode.
`MaterialSettingsOverlay.applyMaterialScalars` (`MaterialSettingsOverlay.java:106-111`) scales the
per-feature Cura flow and speed leaves CuraEngine actually reads — not the `material_flow`
aggregate, which CuraEngine never reads (kept in the settings map for readability/intent only,
`MaterialSettingsOverlay.java:29-34`), and not the `*_layer_0` flow relatives, which multiply the
base leaf rather than standing alone — scaling both would square the multiplier on the first layer.
The full flow/speed key lists and their CuraEngine citations live in
`MaterialSettingsOverlay.java`'s `FLOW_KEYS`/`SPEED_KEYS`; see
`rbxslicer-workflow/PORTING_LEDGER.md` (entry W-15) and `rbxslicer-workflow/SLICE_WORKFLOW.md` for
the full account — this doc doesn't duplicate the key lists.

### The neutralisation contract — a hard requirement, not a note

Because the gcode now owns both scalars, **whatever streams a job to a printer must first send
neutral (1.0) values for both scalars to firmware**, or the multiplier applies twice
(0.95 × 0.95 = 0.9025 — roughly 10% under-extrusion, silently). `rbxslicer-printer`'s
`FilamentScalarNeutraliser` is that helper; see `rbxslicer-printer/CLAUDE.md`'s
"Filament-scalar neutralisation contract" section for the full ordering requirement — in short,
firmware reloads the reel's own EEPROM-sourced values whenever a reel/head EEPROM appears, on any
host-driven reel EEPROM write, and at job end/abort, so neutralisation must be sent after the last
such event and immediately before streaming. As of this writing no print-submission path exists in
the reactor yet, so nothing calls it — this is a documented contract for that future caller, not a
closed gap.

## `MaterialType` — the ordinal wire contract

`material` stores a `MaterialType` enum constant name (`PLA`, `PTG`, …). Each constant also carries
a friendly display name (`PTG` → `"PETG"`) and an approximate density in g/cm³ used for
weight/cost estimates (`MaterialType.java`). An unrecognised or blank code falls back to `SPC`
rather than throwing (`MaterialType.fromCode`), matching legacy `FilamentContainer` behaviour.

**Constant declaration order is itself a wire contract**, separate from the JSON field: `rbxslicer-printer`'s
`ReelEEPROMDataResponse` decodes a reel's material from firmware as
`MaterialType.values()[intMaterialType]` — an ordinal, not a name. New materials may only ever be
*appended* to the enum; existing constants must never be reordered or removed.

## Identity, filenames, and the override model

A file's `id` is both its filename stem and its shadow key. `MaterialLibraryManager` loads the
bundled default set, then a user directory's `.rbxmaterial` files: a user file whose `id` matches a
bundled default's shadows it (`MaterialOrigin.OVERRIDDEN`); one with no match is appended
(`MaterialOrigin.USER`); an unmatched bundled entry is `MaterialOrigin.DEFAULT`. Deleting the user
override file restores the bundled default. Whether a material is user-editable is derived from
this load source, not from any convention in `id` — there is deliberately no `mutable` field on the
wire (`RbxMaterial`'s class javadoc). Full detail: `MaterialLibraryManager`'s own javadoc.

## Favourites are not file content

A per-user favourite is **not** part of a `.rbxmaterial` file and never appears on the wire — there
is no `favourite` field, and adding one would be wrong: a bundled default is shared read-only by
every user of the machine. `MaterialLibraryManager` keeps favourites in `java.util.prefs`
(`MaterialFavouritesStore`/`PreferencesMaterialFavouritesStore`, node
`/org/rbxslicer/materialfavourites`).

A favourite is keyed on the bare `id`. Because an override reuses the shadowed default's `id`
verbatim (above), a favourite is stable across `DEFAULT` → `OVERRIDDEN` → `DEFAULT`: saving an
override, then resetting it, leaves the favourite intact. It is dropped only when the `id` itself
disappears — deleting a `MaterialOrigin.USER` material's file. Contrast `rbxslicer-model`, whose
model ids are only library-unique and whose favourites therefore key on a qualified
`(libraryId, modelId)` pair (`RBXMLIB_FORMAT.md`, "Identity is per-library, not global").

## The bundled set and `index.json`

`src/main/resources/materials/` ships 163 `.rbxmaterial` files plus `index.json` — a flat JSON
array of bare filenames (classpath resources inside a jar can't be directory-listed, so
`MaterialLibraryManager` reads this to know what to load). Both are committed to source control,
produced once by `LegacyFilamentMigrator` from the legacy `.roboxfilament` catalog, and not
regenerated at build or run time. If the legacy catalog changes, re-run the migrator and commit the
new output — don't hand-edit the generated files except to fix a one-off data bug.

## Legacy `.roboxfilament` mapping

`.roboxfilament` is a Java `Properties` file, ISO-8859-1 encoded with `\uXXXX` escapes. Parsed by
`LegacyRoboxFilamentReader` (`LegacyRoboxFilamentReader.java:20-40`):

| Legacy key | `.rbxmaterial` field | Notes |
|---|---|---|
| `name` | `name` | |
| `material` | `material` | Via `MaterialType.fromCode` — unrecognised → `SPC` |
| `reelID` | `id` | Note the differently-named source key |
| `brand` | `brand` | Optional, defaults to `""` |
| `category` | `category` | Optional, defaults to `""` |
| `diameter_mm` | `diameterMm` | Required |
| `filament_multiplier` | `filamentMultiplier` | Required |
| `feed_rate_multiplier` | `feedRateMultiplier` | Required |
| `ambient_temperature_C` | `ambientTemperatureC` | Required |
| `first_layer_bed_temperature_C` | `firstLayerBedTemperatureC` | Required |
| `bed_temperature_C` | `bedTemperatureC` | Required |
| `first_layer_nozzle_temperature_C` | `firstLayerNozzleTemperatureC` | Required |
| `nozzle_temperature_C` | `nozzleTemperatureC` | Required |
| `display_colour` | `displayColourHex` | Leading `#` stripped if present |
| `cost_gbp_per_kg` | `costGbpPerKg` | Optional, defaults to `40` |
| `default_length_m` | `defaultLengthM` | Optional, defaults to `240` |
| `filled` | `filled` | Optional, defaults to `"no"` (→ `false`) |

The three optional keys were introduced in later legacy app versions.
`LegacyRoboxFilamentReader` applies their defaults via `Properties.getProperty(key, default)`, not
try/catch — the legacy `FilamentContainer` loader relied on a `NullPointerException` from a missing
key being caught by an outer `catch (Exception)`, which silently failed parsing of the *entire
file* rather than applying a default. This reader doesn't reproduce that failure mode.

## Consumers

| Consumer | What it reads |
|---|---|
| `rbxslicer-workflow`'s `MaterialSettingsOverlay` | `diameterMm`, all five temperatures, both calibration scalars → Cura settings |
| `rbxslicer-workflow`'s `GcodeSettingsBuilder` | `id`, `name`, `brand`, `material`, `displayColourHex` → `GcodeMaterialRecord` snapshot in a project's cached slice |
| `rbxslicer-printer`'s `VirtualPrinterState.reel` | Near-complete field set → synthesised reel EEPROM response for the virtual/debug printer |
| `rbxslicer-printer`'s `ReelEEPROMDataResponse` | Decodes a real reel's `MaterialType` by ordinal — see the wire-contract note above |
| `rbxslicer-project` | Material `id` recorded in a `.rbxproj`'s cached gcode settings (by id, not by value — see "Known limits") |

## Known limits

- **No version field.** A future format change has no migration hook to key off, unlike `.rbxproj`.
- **Cooling defaults are untested on hardware.** See "Cooling" above.
- **Staleness is tracked by material id, not by scalar value.** Editing a material's
  `filamentMultiplier`/`feedRateMultiplier` in place does not invalidate a project's cached slice —
  the cached `GcodeMaterialRecord` only records which id was used, not what its scalars were at
  slice time.
- **No validation layer.** An out-of-range scalar (negative, absurdly large) or a malformed
  `displayColourHex` is accepted silently by `RbxMaterialCodec`/`RbxMaterial`. `MaterialLibraryManager`
  logs and skips a file that fails to parse at all, but does not validate one that parses.
- **Favourites are per-machine-user, not per-file.** Copying a `.rbxmaterial` to another machine
  does not carry its favourited state — see "Favourites are not file content" above.
