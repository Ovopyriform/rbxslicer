# `.rbxproj` — Project File Format

## Purpose

The `.rbxproj` format is the portable, self-contained project file type ported from
`openautomaker-project`. See that module's `RBXPROJ_FORMAT.md` for the format's original
history; this doc describes the format as owned by `rbxslicer-project`.

**Goals:**

- Single file — easy to share, copy, and archive
- Original model files preserved verbatim inside the archive — no lossy re-serialisation
- Human-readable JSON metadata — project settings and placement data are inspectable without tooling
- Format-agnostic model storage — any file format is stored as-is

**Version 2** (current). No `.rbxproj` file has ever existed in the wild at version 1 — no
`IProjectFactory` implementation had been written yet, so `RbxprojWriter` was never driven
end-to-end before this revision. Version 2 is the first version with any real files, and there is
no migration path from version 1.

---

## Archive Structure

A `.rbxproj` file is a standard ZIP archive with the following layout:

```
MyProject.rbxproj   (ZIP)
├── project.json
├── placements.json
├── profiles/
│   ├── P7F3A9C21D4E8B6.rbxprintprofile
│   └── P2C8D14A70F693E.rbxprintprofile
├── models/
│   ├── manifest.json
│   ├── a1b2c3d4-part-a.stl
│   ├── e5f6g7h8-bracket.obj
│   └── i9j0k1l2-base.stl
└── gcode/
    ├── output.gcode
    ├── settings.json
    └── profile.rbxprintprofile
```

Model filenames inside `models/` are prefixed with an 8-character hex UUID fragment to avoid
collisions when multiple imported files share the same name (e.g. two separate `part.stl` files).
`models/manifest.json` maps each stored filename back to the original and records the content hash
used for deduplication.

**A project holds at most one cached slice at a time.** A project records a single printer
model (`project.json`'s `printerModelId`), so `gcode/` has no per-printer-type subdirectory —
re-slicing replaces `output.gcode`, `settings.json`, and `profile.rbxprintprofile` together. If a
project is later opened against a different printer model, the cached slice's `printerModelId`
will disagree with the one it's now opened against — that is a staleness condition (see "GCode
Storage" below), not a case this format tries to hold multiple slices for.

**`profiles/` has no `index.json`**, unlike every bundled classpath print/material/head library in
the reactor. Those libraries need an index because classpath resources inside a jar can't be
directory-listed; `profiles/` is read via the NIO ZIP FileSystem provider, which supports ordinary
directory listing (`Files.list`), so no index is needed.

---

## `project.json`

Stores project identity, printer, and print profile selection. Settings themselves — the actual
Cura/Robox setting values — no longer live here; they live in `profiles/` as real
`org.rbxslicer.printprofile.RbxPrintProfile` documents (see "Print Profiles" below). This is a
deliberate break from the format's legacy `PrintSettingsData` shape (11 flat scalars in the legacy
Robox vocabulary — `printQuality`, `fillDensityOverride`, `printSupportTypeOverride`, …) which
predated `rbxslicer-printprofile`'s Cura-native settings model and duplicated it badly.

### Schema

```json
{
  "version": 2,
  "projectName": "MyProject",
  "lastModified": "2026-08-16T10:00:00Z",
  "printerModelId": "RBX01",
  "selectedProfile": { "headType": "RBX01-DM", "id": "P7F3A9C21D4E8B6" },
  "recommendedMaterials": ["PLA", "PTG"],
  "settingOverrides": { "layer_height": 0.15, "support_enable": true }
}
```

### Fields

| Field | Type | Description |
|---|---|---|
| `version` | int | Archive version. Current: `2`. Also governs the atomically co-written `placements.json` and `models/manifest.json` — neither carries its own `version` (see "Versioning" below) |
| `projectName` | string | Display name of the project |
| `lastModified` | string | ISO-8601 UTC timestamp of last save |
| `printerModelId` | string | `org.rbxslicer.printer.definition.RbxPrinter` id of the printer model the project was last opened on, e.g. `"RBX01"`. Bundled-only. Opening the project file on another model asks the user first, then rewrites this; `placements.json` is left as it is and the cached slice reads as stale. Bed coordinates in `placements.json` are meaningless without knowing which bed (RBX10 is 300×210×400mm vs. RBX01/RBX02's 210×150×100mm) |
| `selectedProfile` | object, nullable | `{headType, id}` reference to the profile currently active in the UI — may name a profile in this project's own `profiles/`, or a bundled/user profile in the print profile library. `null` if none selected yet |
| `recommendedMaterials` | array of string, optional | Advisory-only `org.rbxslicer.material.MaterialType` wire codes (e.g. `"PLA"`, `"PTG"`) this project prints well in. Not an extruder assignment — see `gcode/settings.json`'s `materials` for what a project was actually sliced with. Typed as the material *family* rather than a specific `RbxMaterial` id deliberately: a closed enum needs no library lookup and is portable by construction, unlike a material id which may be user-minted (`U…`, per-installation) or silently shadowed by a user override. Omitted (not `[]`) when the author set none |
| `settingOverrides` | object, optional | Sparse Cura-setting overrides the user applied on top of `selectedProfile` in the Prepare view, keyed by Cura setting id with JSON-native values (`{"layer_height": 0.15, "support_enable": true}`). Resolved as a third layer after the profile — see "Resolution" below. Additive to version 2: an archive without it reads as no overrides, and no version bump was needed. Omitted when empty. Cleared by the UI when the selected profile or the fitted head type changes (the values are head-specific) |

**Deliberately not stored here:** a printer *serial number* or `RegisteredPrinter.getIdentity()`
(machine-local unit identity — belongs in `PreferencesProjectRegistryStore`'s
`PersistedProjectRef`, not a travelling file); `RbxPrinterEdition.typeCode` (regional/branding
variant — doesn't affect bed volume or head compatibility); a project-level head type code (each
profile in `profiles/` carries its own `headType` — see below); any per-job flag like
`safetyFeaturesRequired` or `spiralPrintOverride` (an app preference and a profile setting
respectively — see `gcode/settings.json`).

---

## Print Profiles (`profiles/`)

A project may carry its own print profiles — settings that are a delta from a head's `base`
profile, the same mechanism the bundled `draft`/`normal`/`fine` qualities use.

### Shape

Identical to the library's own `.rbxprintprofile` shape (`org.rbxslicer.printprofile.RbxPrintProfile`)
— no new format:

```json
{
  "id": "P7F3A9C21D4E8B6",
  "name": "My tweaks",
  "headType": "RBX01-DM",
  "settings": { "layer_height": 0.15, "infill_sparse_density": 25.0 },
  "extruderSettings": [ {}, {} ],
  "roboxSettings": {}
}
```

### Identity

`id` is minted — `"P" + 15 uppercase hex`, mirroring `MaterialLibraryManager.generateUserId()`'s
`"U" + 15 hex` and `PrintProfileLibraryManager.copyProfile`'s `"U…"` ids. A minted id can never
collide with a bundled quality id (`base`/`draft`/`normal`/`fine`), a user library id (`U…`), or
another project's, so project profiles are purely **additive** to any profile selection list —
they never shadow a library profile, and the shadow-vs-default question that
`PrintProfileLibraryManager` resolves for bundled/user profiles simply never arises here.

The id is used verbatim as the archive entry name: `profiles/<id>.rbxprintprofile`.

### Resolution — two profile layers, then the project's overrides

```
head base  →  selected profile's delta  →  project.json's settingOverrides
```

The first two layers are the profile chain below. The third, `project.json`'s `settingOverrides`,
is deliberately **not** a profile: it is a sparse map layered over whichever profile is selected —
library or project-local — and it is what the Prepare view's per-setting "changed from profile"
indicator and reset are measured against. (A `P…` profile can't serve that role: it is a delta
over `base` with no pointer to the quality it was tweaked from, so "reset to profile" would have
nothing to reset to.) `ProjectProfileCatalog.resolveSelected` applies all three layers;
`resolveSelectedIgnoringOverrides` stops after the second. Overrides only touch global
`settings`, and an explicit `null` removes a key exactly as in a delta (the writer's validation
then rejects the result if the key was required).

A project profile is a **sibling** of `draft`/`normal`/`fine`, not a layer stacked on top of one
of them. `ProfileResolver.resolve(base, projectDelta)` — unchanged, no new merge semantics:

```java
RbxPrintProfile base = printProfileLibrary.findById(headType, RbxPrintProfile.BASE_PROFILE_ID).orElseThrow();
RbxPrintProfile effective = ProfileResolver.resolve(base, projectDelta);
```

`org.rbxslicer.project.ProjectProfileCatalog` provides both the unified selection list (bundled +
user + this project's profiles, flagged by `PrintProfileOrigin` — `DEFAULT`/`OVERRIDDEN`/`USER`/
`PROJECT`) and `resolveSelected(library, project, ref)`, which resolves a `selectedProfile`
reference whether it names a project-local profile or a library one.

### Validation

`org.rbxslicer.printprofile.ProfileValidator` checks a *resolved* profile (base + delta merged,
never a bare delta in isolation) for two things: a required key
(`org.rbxslicer.postprocessor`'s `PostProcessorSettingsAdapter` needs `wall_line_count`,
`layer_height`, `ejectionVolume`, etc. unconditionally) removed by an explicit `null`, and an
unrecognised Cura setting key. `RbxprojWriter` runs this on every project profile at `write()`
time when constructed with a `PrintProfileLibraryManager` — see "Java API" below — turning a
slice-time `IllegalStateException` into an immediate, attributable save-time error.

### Referential integrity of `selectedProfile`

Checked on read, asymmetrically:

- **Hard failure** (the archive is self-contradictory, `read()` returns `null`): `selectedProfile.headType`
  disagrees with the referenced project profile's own `headType`, or a `P…` id names no file
  actually present in `profiles/`.
- **Soft warning** (logged, load proceeds): `selectedProfile` names a *library* profile — bundled
  quality or `U…` user profile — that doesn't resolve on this machine. Legitimate and expected: a
  project selecting a colleague's user profile can't resolve locally, and that must not block
  opening the project.

`RbxprojReader` has no `PrintProfileLibraryManager` of its own, so it can only check the first
case directly against the project's own `profiles/`; the second case is inherently unverifiable
without a library and is left to whichever caller resolves `selectedProfile` for real (see
`ProjectProfileCatalog.resolveSelected`).

---

## `placements.json`

Describes where each model or group sits on the print bed, as a nested tree.

### Schema

```json
{
  "placements": [
    {
      "type": "model",
      "modelFile": "models/a1b2c3d4-part-a.stl",
      "modelName": "Part A",
      "extruder": 0,
      "transform": {
        "x": 50.0, "y": 0.0, "z": 30.0,
        "xScale": 1.0, "yScale": 1.0, "zScale": 1.0,
        "rotationTurn": 0.0, "rotationLean": 0.0, "rotationTwist": 0.0
      }
    },
    {
      "type": "group",
      "transform": {
        "x": 0.0, "y": 0.0, "z": 0.0,
        "xScale": 1.0, "yScale": 1.0, "zScale": 1.0,
        "rotationTurn": 0.0, "rotationLean": 0.0, "rotationTwist": 0.0
      },
      "children": [
        { "type": "model", "modelFile": "models/e5f6g7h8-bracket.obj", "modelName": "Bracket", "extruder": 1, "transform": { "...": "..." } },
        { "type": "model", "modelFile": "models/i9j0k1l2-base.stl", "modelName": "Base", "extruder": 0, "transform": { "...": "..." } }
      ]
    }
  ]
}
```

### Top-level fields

| Field | Type | Description |
|---|---|---|
| `placements` | array | One entry per item placed directly on the bed — a leaf model or a group; groups may nest to any depth |

Carries no `version` of its own — written atomically alongside `project.json` by
`RbxprojWriter.write`, so `project.json`'s `version` governs both (see "Versioning" below).

### Placement node fields (`"type": "model"`)

| Field | Type | Description |
|---|---|---|
| `modelFile` | string | Path within the ZIP to the model file, e.g. `models/a1b2c3d4-part.stl` |
| `modelName` | string | Display name shown in the UI |
| `extruder` | int | Extruder assignment: `0` or `1` |
| `transform` | object | See transform fields below |
| `originalFile` | string | Optional. Path within the ZIP of the file `modelFile` was derived from — a STEP file, where `modelFile` is one solid's tessellation as binary STL. Omitted otherwise. Additive and optional, so the format stays at version 2 |
| `originalPart` | int | Optional; present exactly when `originalFile` is. Which part of that file this model is (for STEP, the solid's index in `StepMeshReader.readParts`), or `-1` when it holds the whole file |

### Group node fields (`"type": "group"`)

| Field | Type | Description |
|---|---|---|
| `name` | string | Optional. The group's display name. Omitted when unnamed (every file written before this field existed); a reader then keeps `IProjectFactory.createGroup`'s default name |
| `transform` | object | The group container's own placement — applied to the group as a whole, not to individual children |
| `children` | array | Nested placement nodes — models and/or further groups |
| `origin` | string | Optional; only ever `"user"`. A group made by gathering several models, which Arrange may pack member by member (the "pack grouped models separately" preference). Omitted for a group split from one imported model, which must never come apart — and a reader treats an absent `origin` as exactly that, so every file written before the field existed is unchanged (and its geometry hash with it: `origin` is not part of the digest). Additive and optional, so the format stays at version 2 |
| `locked` | boolean | Optional; only ever `true`, and only on a `"user"` group. The user locked the group, so Arrange packs it as one block even when "pack grouped models separately" is on. Omitted when unlocked, and a reader treats an absent `locked` as unlocked, so every file written before the field existed is unchanged (`locked` is not part of the geometry hash — it moves nothing). Additive and optional, so the format stays at version 2 |

### Transform fields

Positions are in bed coordinates (millimetres). Rotations are in degrees. The frame is
right-handed and `Z`-up — see `rbxslicer/COORDINATES.md` for the single authoritative
statement of the coordinate system and each rotation's sign convention.

| Field | Type | Description |
|---|---|---|
| `x` | double | Position along the X axis (bed width) |
| `y` | double | Position along the Y axis (bed depth) |
| `z` | double | Position along the Z axis (height) |
| `xScale` | double | Scale factor on X axis (1.0 = original size) |
| `yScale` | double | Scale factor on Y axis |
| `zScale` | double | Scale factor on Z axis |
| `rotationTurn` | double | Turn (yaw): rotation around Z, `+X` toward `+Y`. Outermost — a flat spin about the world vertical |
| `rotationLean` | double | Lean (pitch): rotation around X, `+Y` toward `+Z`. Innermost |
| `rotationTwist` | double | Twist (roll): rotation around Y, `+Z` toward `+X`. Applied after lean, before turn |

### Why a nested tree, not a flat `modelId`-keyed map

Version 1 of this format (ported unchanged from `openautomaker-project`) encoded groups as a flat
map — `groups: {groupModelId: [childModelId, ...]}`, `groupTransforms: {groupModelId: transform}`
— reconstructed bottom-up on load, with every placement carrying an integer `modelId` used only to
link it into that map. That `modelId` was a JavaFX scene-graph artifact with no meaning outside
the original AutoMaker UI and no relevance to rbxslicer's model representation
(`org.rbxslicer.model`'s `RbxModel` has no equivalent concept). Version 2 replaces both with a
real nested tree and drops `modelId` entirely — `IProjectModel.getChildren()` (empty for a leaf,
non-empty for a group) is the discriminator, matching `IProjectFactory.createGroup(children,
transform)` on the read side.

---

## Model Storage

Each model file referenced in `placements.json` is stored verbatim in the `models/` directory of
the ZIP. The original file format is preserved — whatever format it was imported as, it stays
that format. Unchanged from version 1 — this part of the format was already correct.

The one derivation: a format that has to be tessellated (STEP) is stored twice — `modelFile` is the
tessellated STL, which every read and slice uses, and the untouched source is stored beside it as
`originalFile`, so the geometry can always be re-read from it. Originals live in `models/`, are listed
in the manifest and are deduplicated like any model file, so the solids of one assembly share one.
They are not part of the geometry hash (the STL is what gets sliced). A build that predates
`originalFile` cannot open a project that uses it (its reader rejects unknown properties), as was
already true of a group's `origin`/`locked`.

Filenames follow the pattern `<8-char-hex>-<original-filename>` where the hex prefix is derived
from a random UUID, ensuring uniqueness even when multiple models share the same original filename.

### Deduplication

Identical model files (same content) are stored only once regardless of how many placements
reference them. Equality is determined by SHA-256 content hash, not filename. This avoids bloating
the archive when the user adds the same model multiple times or duplicates a model in the UI.

### `models/manifest.json`

Every stored model file has an entry in `models/manifest.json`:

```json
{
  "entries": [
    {
      "filePath": "models/a1b2c3d4-part.stl",
      "originalName": "part.stl",
      "contentHash": "e3b0c44298fc1c149afb..."
    }
  ]
}
```

| Field | Type | Description |
|---|---|---|
| `filePath` | string | Full path of the stored file within the ZIP |
| `originalName` | string | Filename as it appeared on disk before import |
| `contentHash` | string | Hex-encoded SHA-256 of the file content |

Carries no `version` field, same reasoning as `placements.json` (see "Versioning" below). The
manifest is the authoritative source of original filenames on load. Archives written before the
manifest was introduced are still supported — the reader falls back to stripping the UUID prefix
from the stored filename.

**No library cross-reference.** A project's embedded model bytes remain the sole source of truth
— they are not, and should not become, a reference to an `org.rbxslicer.model` library entry.
`RbxModel` ids are minted per-installation (`"M" + 15 hex`) and `ModelLibraryManager` has no
override layer, so a reference-only project would be unopenable on any other machine with no
recovery path. A future optional provenance field (linking back to a library model, non-
authoritative) is more likely to key off a content hash than an id, since `ModelFileEntry` already
carries one — no such field exists yet.

### Model loading

`RbxprojReader` rebuilds each placement's model node directly through `IProjectFactory.createModel`
— geometry-free, format-agnostic. The returned node's `sourcePath` is always `null` (it was not
imported from the base filesystem); its `rbxprojEntryPath`/`rbxprojContentHash` are set from the
archive, so a consumer that needs the actual bytes (e.g. a mesh parser) reaches them via
`IProjectModel#openContent()`, which resolves against the owning project's archive path — see
`rbxslicer-project/CLAUDE.md` for why format-specific parsing (mesh importers) is intentionally
not done in this module.

---

## GCode Storage

Sliced GCode is stored inside the archive under `gcode/output.gcode` — the project's single
cached slice (see "Archive Structure" above for why there is no per-printer-type subdirectory).

### Directory structure

```
gcode/
  output.gcode
  settings.json
  profile.rbxprintprofile
```

### `settings.json`

Every input that determined the cached slice, so staleness is actually detectable — the thing
version 1's equivalent file claimed to support but couldn't: it embedded a copy of
`project.json`'s legacy `printSettings` and told callers to "compare the snapshot against current
settings", but neither that class nor its container had an `equals()`, so there was no way to
actually perform the comparison it prescribed.

```json
{
  "version": 1,
  "slicedAt": "2026-08-16T09:14:00Z",
  "printerModelId": "RBX01",
  "headTypeCode": "RBX01-DM",
  "profileId": "P7F3A9C21D4E8B6",
  "profileDigest": "sha256:9c0e1d7a...",
  "geometryHash": "sha256:4a1f2b9c...",
  "materials": [
    { "materialId": "RBX-PLA-NT001", "name": "PLA Natural", "brand": "Robox", "materialType": "PLA", "colourHex": "F0F0F0", "settingsDigest": "sha256:7d2e..." },
    null
  ],
  "safetyFeaturesRequired": true,
  "engine": { "version": "5.13.0", "commit": "a3f9c21" }
}
```

| Field | Type | Description |
|---|---|---|
| `version` | int | This file's own version — written independently of `project.json`'s, since `updateGcode()` can run at any later time, potentially from a different build. Current: `1` |
| `slicedAt` | string | ISO-8601 UTC timestamp. Excluded from staleness comparison — see `GcodeSettingsData.isStaleAgainst` |
| `printerModelId` | string | The `RbxPrinter` id sliced for |
| `headTypeCode` | string | The `RbxPrintHead` id (fitted head) sliced for |
| `profileId` | string | The profile id (project-local or library) resolved and sliced with |
| `profileDigest` | string | `sha256:<hex>` over the *resolved* profile's `settings`/`extruderSettings`/`roboxSettings` (`ProfileDigest.of`, keys sorted), including the project's `settingOverrides`. `profileId` alone cannot see an edited project profile or a changed override, so this is what makes those stale. A cache written before this field existed has none and always reads as stale — it re-slices once |
| `geometryHash` | string | `sha256:<hex>` — see "Geometry hashing" below |
| `materials` | array, positional by extruder | Provenance snapshot of the material loaded per extruder at slice time — id plus display fields, `null` for an unassigned extruder. `settingsDigest` is `sha256:<hex>` over the slice-relevant material values (`MaterialDigest.of`: family, diameter, flow/feed-rate scalars, the four temperatures, the effective part-cooling settings), so editing a material without changing its id still makes the cache stale; a cache written before it existed has none and re-slices once. Adding the cooling settings changed every digest, so each existing cached slice re-slices once more. A snapshot, not a live `RbxMaterial` reference, because the same id can resolve to a different material elsewhere (a user override shadowing a bundled id) or nowhere at all (a `U…` user-minted id on another machine) |
| `safetyFeaturesRequired` | bool | The macro-resolver safety-axis preference active at slice time — an app preference, not project state, but it does change emitted gcode so it belongs in a staleness record |
| `engine` | object | `{version, commit}` — which CuraEngine build produced this slice, mirroring `org.rbxslicer.curaengine.CuraEngineManifest` |

**`gcode/profile.rbxprintprofile`** stores the fully **resolved** profile (base + delta merged) —
not a reference — so a cached slice remains self-describing and reproducible even if the profile
it was resolved from is later edited, deleted, or (for a library profile) shadowed by a user
override. Read via the same `RbxPrintProfileCodec` used for `profiles/`.

### Geometry hashing

`org.rbxslicer.project.GeometryHasher` folds the placement tree and every referenced model file's
content hash into one digest — the input `settings.json`'s `printerModelId`/`headTypeCode`/
`profileId` alone can't cover: moving a model, reassigning its extruder, or swapping in different
content at the same archive path all change sliced output without changing any of those three
fields.

Canonical rendering, so the hash is reproducible regardless of incidental ordering: each level
(the root placement list, and each group's children) is rendered then sorted lexically before
hashing — sibling order carries no geometric meaning, so two structurally-identical trees loaded
in different orders hash identically. `modelName` is deliberately excluded (display only). Doubles
render via `Double.toString(double)` — deterministic per value, locale-independent.

### GCode lifecycle

GCode is **not** written during the initial project save — it is generated separately after
slicing and added to an existing archive via `RbxprojWriter.updateGcode()`, which replaces
`output.gcode`, `settings.json`, and `profile.rbxprintprofile` together. The rest of the archive
is preserved unchanged.

On load, callers should:
1. Call `RbxprojReader.readGcodeSettings()` to load the settings snapshot
2. Build a fresh `GcodeSettingsData` from the project's current live state
3. Call `storedSnapshot.isStaleAgainst(freshSnapshot)` to decide whether to re-slice
4. If not stale, `RbxprojReader.readGcode()` extracts the cached GCode without re-slicing

---

## Versioning

Only `project.json` carries a `version` field (current: `2`) — `placements.json` and
`models/manifest.json` do not. All three are written atomically by `RbxprojWriter.write()`, so
they cannot legitimately diverge; three counters that would always agree are not meaningfully
"version-tolerant", they are three chances to branch on the wrong one. `gcode/settings.json` is
different — `updateGcode()` writes it independently, at any later time, so it carries its own
`version` (current: `1`).

`RbxprojFile.requireSupportedVersion(int)` is the guard, run by both `RbxprojReader.read()` and
`readMetadata()`:

| Condition | Result |
|---|---|
| `version` > `CURRENT_VERSION` | Rejected — "written by a newer version of rbxslicer" |
| `version` < `MINIMUM_SUPPORTED_VERSION` | Rejected — "unsupported project version" (this is where a future migration would hook in) |
| `version` field absent | Jackson defaults a missing primitive `int` to `0`, which is caught by the "too old" branch above — no separate handling needed |

An archive whose version this build cannot read is rejected outright rather than parsed
optimistically — parsing an old, materially different `project.json` shape against this reader
would silently drop fields it doesn't recognise and produce a project that opens looking emptier
than it should, with no indication why.

`MINIMUM_SUPPORTED_VERSION` currently equals `CURRENT_VERSION` (`2`) — there is no version 1
migration path because no version 1 archive has ever existed (see "Purpose" above).

---

## Java API

The module exposes its entry points in `org.rbxslicer.project`:

### `RbxprojFile`

Constants and helpers for the format: file extension, ZIP entry names (`GCODE_ENTRY`,
`GCODE_SETTINGS_ENTRY`, `GCODE_PROFILE_ENTRY` are now fixed strings, not per-printer-type-code
functions — see "Archive Structure" above), `profileEntry(id)` (validates `id` contains no path
separator before building `profiles/<id>.rbxprintprofile` — ids are minted safely, so this only
fires on a hand-edited or imported profile), and `requireSupportedVersion(int)`.

### `RbxprojWriter`

```java
// No profile validation on write — nothing to resolve a project profile's base against.
RbxprojWriter writer = new RbxprojWriter();

// With validation — every project profile is resolved against its head's base and checked
// via ProfileValidator before the archive is written; throws IOException naming the failure.
RbxprojWriter validatingWriter = new RbxprojWriter(printProfileLibrary);

// Initial save — writes project.json, placements.json, models/*, profiles/*
writer.write(project, Path.of("MyProject.rbxproj"));

// After slicing — replace this project's single cached slice
GcodeSettingsData snapshot = new GcodeSettingsData(1, Instant.now().toString(), "RBX01", "RBX01-DM",
        "P7F3A9C21D4E8B6", ProfileDigest.of(resolvedProfile), geometryHash, materials, safetyFeaturesRequired, engineInfo);
writer.updateGcode(Path.of("MyProject.rbxproj"), Path.of("output.gcode"), snapshot, resolvedProfile);

// Add a single model file to an existing archive without a full re-save
ModelFileEntry entry = writer.addModel(Path.of("MyProject.rbxproj"), someProjectModel);

// Remove a model's stored file, but only if no placement still references it
boolean removed = writer.removeModel(Path.of("MyProject.rbxproj"), someProjectModel);
```

`write()` creates the archive from scratch (or overwrites an existing one) — metadata,
placements, and `profiles/` (the project's full profile set, replacing whatever was there) are
always overwritten; models already present by content hash are reused, not re-copied.
`updateGcode()` rewrites the archive in-place, replacing the prior slice while preserving all
other entries.

`addModel()` and `removeModel()` are incremental, `placements.json`-preserving operations —
neither touches `placements.json` or `project.json`. `addModel()` hashes the source file and
returns the existing `ModelFileEntry` if identical content is already stored (see
"Deduplication" above), otherwise copies it in and appends a manifest entry. `removeModel()`
checks the archive's current `placements.json` (walking the full nested tree) for any remaining
reference to the given stored path — since a stored file can be shared by more than one
placement, it only deletes the file and its manifest entry when nothing references it anymore;
otherwise it leaves both in place and returns `false`. The expected sequence for removing a model
from a project is: drop its placement from the in-memory project, call `write()` so
`placements.json` no longer references it, then call `removeModel()` to prune the now-orphaned
file.

### `RbxprojReader`

```java
RbxprojReader reader = new RbxprojReader(projectFactory, tempDirectory);

// Load project — applies printerModelId, selectedProfile, recommendedMaterials, and profiles/
// onto the project (unlike version 1, where these were parsed and then silently discarded)
IProject project = reader.read(Path.of("MyProject.rbxproj"));

// project.json only — no IProjectFactory required
Optional<ProjectMetadata> metadata = reader.readMetadata(Path.of("MyProject.rbxproj"));

// Check if the cached slice is stale before re-slicing
Optional<GcodeSettingsData> snapshot = reader.readGcodeSettings(Path.of("MyProject.rbxproj"));

// Extract the cached GCode to a temp file
Optional<Path> gcode = reader.readGcode(Path.of("MyProject.rbxproj"));

// Fold the archive's stored placements + model manifest into the gcode-staleness digest
Optional<String> geometryHash = reader.readGeometryHash(Path.of("MyProject.rbxproj"));

// The fully-resolved profile the cached slice was produced with
Optional<RbxPrintProfile> gcodeProfile = reader.readGcodeProfile(Path.of("MyProject.rbxproj"));

// One stored model file's raw bytes, by its archive entry path
Optional<byte[]> bytes = reader.readModelContent(Path.of("MyProject.rbxproj"), "models/abc12345-part.stl");
```

**Invariant:** `RbxprojReader`/`RbxprojWriter` are the only code in the reactor that opens a
`.rbxproj` via `FileSystems.newFileSystem` — every other module, including `RbxProjectModel`'s own
`openContent()`, reaches archive content through one of the two classes above.

`read()` rebuilds each placement's model node via `IProjectFactory.createModel`, applies
transforms, and rebuilds the nested placement tree via `IProjectFactory.createGroup` (a model whose
archive entry is missing is skipped with a warning — see "Model loading" above); it also validates
`selectedProfile`'s referential integrity against the archive's own `profiles/` (see "Print
Profiles" above) and rejects an unsupported archive `version` (see "Versioning" above) — either
failure makes `read()` return `null`. `readGcode()`/`readGcodeSettings()` operate on the project's
single cached slice; there is no `listGcodeTargets()` (version 1 had one, keyed by printer type
code — obsolete now that a project holds only one slice). All methods must be called from a
background thread.

### `ProjectProfileCatalog`

```java
// Unified, flagged selection list for one head type — bundled/user library profiles plus this
// project's own, base excluded (it's the merge target, not a selectable option)
List<PrintProfileEntry> options = ProjectProfileCatalog.forHead(printProfileLibrary, project, "RBX01-DM");

// Resolve a selectedProfile reference end-to-end, whether it names a project-local or library
// profile, with the project's settingOverrides applied on top — what a slice uses
Optional<RbxPrintProfile> effective = ProjectProfileCatalog.resolveSelected(printProfileLibrary, project, project.getSelectedProfile());

// The same without the overrides — the value each overridden setting reverts to
Optional<RbxPrintProfile> profileOnly = ProjectProfileCatalog.resolveSelectedIgnoringOverrides(printProfileLibrary, project, project.getSelectedProfile());
```

Deliberately stateless — takes the library and project as parameters rather than holding onto
either, and never mutates `PrintProfileLibraryManager`, which stays global and context-free per
its own contract.

### `GeometryHasher`

```java
String hash = GeometryHasher.hash(placementsData, modelsManifest);
```

See "Geometry hashing" above.
