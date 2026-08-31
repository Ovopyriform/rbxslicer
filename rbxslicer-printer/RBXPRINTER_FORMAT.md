# The `.rbxprinter` Format

JSON, UTF-8. One printer hardware definition per file. Serialized by `RbxPrinterCodec` (Jackson,
`SerializationFeature.INDENT_OUTPUT`). Field names are a stable on-disk/wire contract —
`RbxPrinter`'s `@JsonProperty` names (`RbxPrinter.java:12-14`) — renaming one is a breaking change
for every bundled file.

**No version field.** The legacy `.roboxprinter` format had one (`"version": 1`); the migration
deliberately dropped it. A future format change has no migration hook to key off — the same gap
`RBXMATERIAL_FORMAT.md` documents for `.rbxmaterial`.

## Shape

A real bundled file, byte-faithful (`src/main/resources/printerdefinitions/RBX10.rbxprinter`) — the
shortest of the three, and its `printVolumeHeightMm: 400` is what distinguishes the PRO from the
other two models:

```json
{
  "id" : "RBX10",
  "name" : "RoboxPRO",
  "editions" : [ {
    "typeCode" : "SK",
    "name" : "RoboxPRO (UK)"
  }, {
    "typeCode" : "SU",
    "name" : "RoboxPRO (USA/Canada)"
  } ],
  "compatibleHeads" : [ "RBX01-SM", "RBX01-DM", "RBX01-S2", "RBXDV-S1", "RBXDV-S3" ],
  "printVolumeWidthMm" : 300,
  "printVolumeDepthMm" : 210,
  "printVolumeHeightMm" : 400
}
```

## Field reference

### `RbxPrinter` — 7 fields, constructor order (`RbxPrinter.java:30-37`)

| Field | JSON type | Unit | Description |
|---|---|---|---|
| `id` | string | — | Printer model code, e.g. `"RBX01"`. Matches `DiscoveredPrinter.getModel()` — see "Model resolution" below. Doubles as the filename stem and the `PrinterDefinitionLibrary` lookup key, but is **not** a shadow key — see "Identity" below. |
| `name` | string | — | Human-friendly model name, e.g. `"Robox"`, `"RoboxPRO"`. No consumer beyond display/`toString()`. |
| `editions` | array of objects | — | Regional/market SKU variants — see below. Descriptive only; see "Editions are descriptive-only". |
| `compatibleHeads` | array of strings | — | Print-head type codes this printer accepts, e.g. `"RBX01-SM"`. Cross-format id contract with `rbxslicer-printhead` — see `RBXPRINTHEAD_FORMAT.md`. The only field of this whole format with a runtime consumer beyond Cura machine settings. |
| `printVolumeWidthMm` | integer | mm | → Cura `machine_width`. |
| `printVolumeDepthMm` | integer | mm | → Cura `machine_depth`. |
| `printVolumeHeightMm` | integer | mm | → Cura `machine_height`. |

### `RbxPrinterEdition` — 2 fields, constructor order

| Field | JSON type | Description |
|---|---|---|
| `typeCode` | string | Two-letter regional/SKU code, e.g. `"BK"`, `"KS"`, `"SW"`. |
| `name` | string | e.g. `"Robox (UK)"`. |

## No user-override layer

Unlike `.rbxmaterial`/`.rbxprinthead`, `.rbxprinter` has no user-override layer — stated twice in
source (`RbxPrinter.java:16-17`, `PrinterDefinitionLibrary` class javadoc): printer hardware
definitions are immutable, bundled-only data. `PrinterDefinitionLibrary` takes no constructor
arguments at all — contrast `MaterialLibraryManager(userDir)`/`PrintHeadLibraryManager(userDir)`.
There is no `saveUserPrinter`, no `Origin`/shadow-key concept. `id` is the filename stem and the
lookup key, but a user file cannot exist to override it.

## Model resolution, and two different casing rules

`PrinterManager` resolves each `RegisteredPrinter`'s `RbxPrinter` via
`PrinterDefinitionLibrary.findByModel(DiscoveredPrinter.getModel())`. The lookup map is
case-insensitive (`TreeMap(String.CASE_INSENSITIVE_ORDER)`, matching legacy
`PrinterType.getPrinterTypeForTypeCode`) because the model code's casing off a USB EEPROM or a Root
server isn't guaranteed to match the bundled definition's `id` exactly.

`compatibleHeads.contains(typeCode)`, however — `rbxslicer-printer`'s `PrinterStatePoll.resolveHead`,
the only runtime reader of that field — is a plain `List.contains`, exact-match case-sensitive. This
is an inconsistency between the two lookups worth being aware of if either side's casing ever drifts.

**When a definition attaches** is asymmetric by transport. USB and virtual printers have a real
model code at discovery time (`UsbPrinterScanTask` reads `PRINTER_ID` before registering;
`VirtualPrinterConfig.getModel()` is set directly), so `resolveDefinition` runs immediately. Network
printers don't: the Root `listPrinters` ID is an opaque per-session connection handle, not a
hardware code, so `NetworkPrinterScanTask.parseNetworkPrinter` leaves `model` blank at discovery — a
network printer has **no** resolved definition until `PrinterManager.submitConnect` queries
`READ_PRINTER_ID` post-connect and re-resolves it (best-effort: a failed read leaves the printer
connected with discovery-time placeholders rather than failing the connect).

## Unknown model is a silent empty

`findByModel` on an unrecognised code returns `Optional.empty()` — no exception, no log. That
propagates through `resolveDefinition` to `null`, and `RegisteredPrinter.getDefinition()` returns
empty. **The printer still registers and connects.** Nothing warns. Downstream:

- `PrinterStatePoll` reports every attached head as incompatible (`Optional.empty().map(...)
  .orElse(false)`).
- `rbxslicer-workflow`'s `PrintContext.fromRegisteredPrinter` throws `IllegalStateException` — the
  workflow's hard dependency on a resolved definition.

## Editions are descriptive-only

`editions` is parsed and round-tripped but read by nothing outside `toString()` and tests —
`RbxPrinterEdition`'s own javadoc: *"the printer's hardware behaviour does not vary by edition."*
`DiscoveredPrinter` carries its own separate `edition` string sourced from the printer's EEPROM,
never cross-referenced against `RbxPrinter.getEditions()`. Real edition counts: RBX01 = 12,
RBX02 = 20 (10 base + 10 `"SE"` variants), RBX10 = 2.

## The bundled set and `index.json`

`src/main/resources/printerdefinitions/` ships 3 `.rbxprinter` files (`RBX01`, `RBX02`, `RBX10`)
plus `index.json` — a flat JSON array of bare filenames, on one line, alphabetically sorted
(classpath resources inside a jar can't be directory-listed, so `PrinterDefinitionLibrary` reads
this to know what to load):

```json
[ "RBX01.rbxprinter", "RBX02.rbxprinter", "RBX10.rbxprinter" ]
```

Both are committed to source control, produced once by `LegacyPrinterMigrator` from the legacy
`.roboxprinter` catalog in `openautomaker-test-environment/env/app/openautomaker/printers/`, and not
regenerated at build or run time. If the legacy catalog changes, re-run the migrator and commit the
new output — don't hand-edit the generated files except to fix a one-off data bug.

All three definitions share the identical `compatibleHeads` list
(`RBX01-SM`, `RBX01-DM`, `RBX01-S2`, `RBXDV-S1`, `RBXDV-S3`); RBX01 and RBX02 share the identical
210×150×100mm print volume.

## Legacy `.roboxprinter` mapping

`.roboxprinter` is already JSON (unlike `.roboxfilament`), so this is a pure key rename — the
simplest of the three migrations in the repo: no optional keys, no defaults, no unit conversions.

| Legacy key | `.rbxprinter` field | Notes |
|---|---|---|
| `version` | *(dropped)* | Parsed then discarded. Both legacy fixtures carry `"version": 1`. `.rbxprinter` has no version field. |
| `typeCode` | `id` | |
| `friendlyName` | `name` | |
| `editions[]` | `editions[]` | Element-wise, see below. |
| `editions[].typeCode` | `editions[].typeCode` | Unchanged. |
| `editions[].friendlyName` | `editions[].name` | Renamed. |
| `compatibleHeads` | `compatibleHeads` | Unchanged. |
| `printVolumeWidth` | `printVolumeWidthMm` | Unit suffix added. |
| `printVolumeDepth` | `printVolumeDepthMm` | Unit suffix added. |
| `printVolumeHeight` | `printVolumeHeightMm` | Unit suffix added. |

Unlike the legacy `.roboxhead` format, `typeCode` and `friendlyName` are both present in
`.roboxprinter`, so both `id` and `name` come directly from the file — no filename fallback is
needed (contrast `RBXPRINTHEAD_FORMAT.md`'s legacy mapping).

## Consumers

| Consumer | What it reads |
|---|---|
| `rbxslicer-workflow`'s `MachineSettings.global` | `printVolumeWidthMm`/`DepthMm`/`HeightMm` → Cura `machine_width`/`_depth`/`_height` |
| `rbxslicer-workflow`'s `PostProcessorFactory.create` | Same three dimensions → `PrinterInfo` for `rbxslicer-postprocessor` |
| `rbxslicer-printer`'s `PrinterStatePoll.resolveHead` | `compatibleHeads` → `HeadState.isCompatible()` — the only runtime consumer of that field |
| `PrinterDefinitionLibrary` / `LegacyPrinterMigrator` | `id`, as lookup key and filename stem |
| `rbxslicer-workflow`'s `PrintContext` / `debug.SliceWorkflowTestApp` | Whole object |

`PrintContext.printerModelId` — which feeds `rbxslicer-macro`'s macro-subdirectory selection and a
`.rbxproj`'s cached-slice metadata (`GcodeSettingsData.printerModelId`) — is sourced from
`DiscoveredPrinter.getModel()`, **not** `RbxPrinter.getId()`. They're expected to agree (the
definition is resolved *from* that same model string) but are not the same field.

`name` and `editions` have no consumer beyond display. `rbxslicer-ui` reads nothing from this
package — no bridge wiring exists yet. `rbxslicer-printprofile` reads nothing either; profiles are
keyed by print-head id, not printer model.

## Known limits

- **No version field.** The legacy format had one; the new format deliberately drops it, with no
  migration hook for a future format change.
- **`int` dimensions silently default to `0` on a missing key** — `printVolumeWidthMm` etc. are Java
  primitives, so an incomplete file parses without warning and reaches Cura as `machine_width: 0.0`.
- **Reference-typed fields default to `null`, not an empty list, with no defensive copy.** A file
  missing `editions` parses fine and then NPEs on `toString()`'s `editions.size()`. The constructor
  stores the caller's `List` reference directly — "immutable" holds only because the codec always
  hands it a freshly Jackson-built list.
- **No validation layer.** A negative dimension, or a `compatibleHeads` entry naming a head id that
  doesn't exist in `rbxslicer-printhead`'s bundled set, is accepted silently.
- **`FAIL_ON_UNKNOWN_PROPERTIES` is left at Jackson's default (`true`).** An unknown key is a hard
  parse failure for that file, swallowed to a `LOGGER.warn` and skipped by
  `PrinterDefinitionLibrary` — additive schema changes are not forward-compatible for older builds.
- **`index.json` is authoritative, not the directory.** A `.rbxprinter` file present but absent from
  `index.json` is invisible; a typo'd entry in `index.json` silently shrinks the catalog (warned,
  not failed).
