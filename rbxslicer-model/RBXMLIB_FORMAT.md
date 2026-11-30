# The `.rbxmlib` Format

ZIP container, UTF-8 JSON manifest. **One archive holds one library** — every model in that
library, not one archive per model, unlike a single-document format such as `.rbxprinthead` or
`.rbxmaterial`. Read/written by `RbxmlibArchive` via the JDK's NIO ZIP FileSystem provider
(`jdk.zipfs`), the same technique `RbxprojWriter` in `rbxslicer-project` uses for `.rbxproj`
(reimplemented here — `rbxslicer-model` cannot depend across reactors on that module).

`manifest.json`'s field names are a stable wire contract, both `RbxmlibManifest`'s own fields and
each entry's `RbxModel` fields — renaming one is a breaking change for the bundled archive and
every user's library archive. Unlike `.rbxprinthead`/`.rbxmaterial`, `manifest.json` **does**
carry a `version` field: `1` for an archive predating the `libraryId` field (see "Identity is
per-library, not global" below), `2` for one that carries it. `RbxmlibArchive.FORMAT_VERSION` is
`2`; `create` always writes it, and `RbxmlibArchive#readManifest` warns (but still reads) if it
ever sees a manifest whose `version` is *newer* than that. Nothing branches on `version == 1` vs.
`2` at read time beyond `ModelLibrary#openUser`'s libraryId backfill — a version-1 manifest is
otherwise read exactly like a version-2 one; the field mainly documents which manifests still need
that backfill. **The committed bundled archive (`src/main/resources/models/models.rbxmlib`) is
version 2 with `libraryId` stamped to the fixed `ModelLibrary.BUNDLED_ID`** — see "The bundled
set" below.

## Shape

Archive layout (see the bundled sample library for the full byte-faithful example table below):

```
manifest.json                      — RbxmlibManifest: version, libraryId, name, description, colour, models[]
models/<id>/<originalFileName>     — the model's bytes, verbatim, original file name preserved
models/<id>/<companionFileName>    — an .obj's companion .mtl, if one was found alongside it at import
models/<id>/thumbnail.png          — a generated preview image, if one exists (see "Thumbnails" below)
models/<id>/preview.stl            — a STEP model's tessellated preview mesh, once made (see "STEP previews" below)
```

`manifest.json` from the real bundled archive (`src/main/resources/models/models.rbxmlib`),
truncated to one entry — the full 8-model manifest is in "The bundled set" below. This is a
version-2 example with a real `libraryId` (stamped to the fixed `ModelLibrary.BUNDLED_ID` rather
than a random UUID — see "The bundled set" below):

```json
{
  "version" : 2,
  "libraryId" : "bundled",
  "name" : "Bundled models",
  "description" : "Models bundled with rbxslicer.  This library contains models originally bundled with the original AutoMaker package from CEL.",
  "colour" : "#639922",
  "models" : [ {
    "id" : "SAMPLE-CUBE",
    "originalFileName" : "cube.stl",
    "displayName" : "cube",
    "description" : "Bundled sample model.",
    "categories" : [ "Sample" ],
    "format" : "stl",
    "fileSizeBytes" : 1255,
    "dateAdded" : "2026-09-08T00:00:00Z",
    "thumbnailPath" : null,
    "companionFileName" : null
  } ]
}
```

Matching ZIP entries for `SAMPLE-CUBE` (`unzip -l`):

```
models/SAMPLE-CUBE/            (directory entry)
models/SAMPLE-CUBE/cube.stl    1255 bytes
```

## Field reference

### `RbxmlibManifest` — 6 fields, constructor order (`RbxmlibManifest.java`)

| Field | JSON type | Description |
|---|---|---|
| `version` | integer | Format version — `1` or `2`, see the intro above. |
| `libraryId` | string, nullable | The library's own minted identifier (a random UUID string) — see "Identity is per-library, not global" below. `null` on an unbackfilled version-1 manifest. |
| `name` | string, nullable | The **library's own** display name, e.g. `"Bundled models"`. `null` for an archive created before this field existed, or whose caller declined to set it. |
| `description` | string, nullable | The **library's own** description. Same nullability as `name`. |
| `colour` | string, nullable | The **library's own** accent colour, an RGB hex string matching the `rbxslicer Design system`'s library-list "dot". `null` for a user library that has never had one set. **Written bare (`"639922"`, no `#`) by the app** — the bridge (`ModelJson`) normalises on the way out and in, and reads tolerate the `"#639922"` spelling the committed bundled/curated archives are still stamped with (they'll flip to bare whenever re-stamped; nothing needs the `#`). — editable via `ModelLibrary.updateLibraryMetadata(name, description, colour)` / `RbxmlibArchive.updateLibraryMetadata(path, name, description, colour)`, or set unconditionally via `RbxmlibArchive.setColour` (used to stamp the bundled archives). |
| `models` | array of objects | Every model's catalog metadata — see `RbxModel` below. `null` on read is normalised to an empty list (`RbxmlibManifest`'s constructor: `models == null ? List.of() : List.copyOf(models)`), never returned as `null`. |

`RbxmlibManifest.withModels(List<RbxModel>)` returns a copy with only the model list replaced —
`version`, `libraryId`, `name`, `description`, and `colour` all carried over. `RbxmlibArchive.addModel`/
`removeModel`/`updateModel` use it, so a model-level edit no longer touches the library's own
identity or metadata (an earlier version of this code round-tripped those three operations through
a 2-arg constructor that silently dropped `name`/`description`; that bug is fixed as part of adding
`libraryId`, since the same drop would otherwise have wiped library identity too).

### `RbxModel` — 10 fields, constructor order (`RbxModel.java:48-58`)

| Field | JSON type | Description |
|---|---|---|
| `id` | string | Unique **within this library only** — not globally (see "Identity is per-library" below). `"SAMPLE-..."` for a bundled model (`SeedArchiveBuilder`, upper-cased/sanitised source file base name prefixed `SAMPLE-`); `"M" + 15 uppercase hex chars` for a user model, minted by `ModelLibrary#generateUniqueId`. |
| `originalFileName` | string | The file name as originally imported, preserved verbatim (e.g. `"cube.stl"`, `"RBX_ROBOT_MM.stl"` — case as supplied, not normalised). Also the leaf path segment under `models/<id>/`. |
| `displayName` | string | User-facing name. Defaults to `originalFileName` without its extension at import time; editable afterwards via `ModelLibrary#updateMetadata` — this is the **per-model** name, distinct from the manifest's own library-level `name` (see "Library-level vs. per-model metadata" below). |
| `description` | string, nullable | User-facing description. Bundled models all carry the literal `"Bundled sample model."`. This is the **per-model** description — again distinct from the manifest's library-level `description`. |
| `categories` | array of strings | User-assigned tags. `null` on read normalises to `List.of()`. Bundled models carry exactly `["Sample"]` (`ModelLibraryManager.BUNDLED_CATEGORY`). |
| `format` | string | Lower-case file extension without the leading dot, e.g. `"stl"` — `ModelLibrary#addModel` accepts only `"stl"`, `"obj"`, `"step"` and `"stp"` on import (the last two are both STEP, kept as the file spelled it, so a consumer must handle both), though nothing enforces that constraint on read (a hand-edited manifest could claim any string). |
| `fileSizeBytes` | integer (long) | Byte size of the stored model file, captured via `Files.size(sourceFile)` at import — not re-verified against the actual ZIP entry length on read. |
| `dateAdded` | string | ISO-8601 instant (`Instant.toString()`), e.g. `"2026-07-19T22:12:22.403619Z"`. For a bundled model this is a seed-build-time stamp, not a meaningful user action — see "The bundled set" below. |
| `thumbnailPath` | string, nullable | Archive-relative path to a thumbnail entry (e.g. `"models/<id>/thumbnail.png"`), or `null` if none has been generated yet — see "Thumbnails" below. |
| `companionFileName` | string, nullable | File name of an `.obj` model's companion `.mtl`, stored alongside its own bytes at `models/<id>/<companionFileName>`, or `null` if none was found (or the model isn't an `.obj`). See "Companion files" below. |
| `thumbnailUpdatedAt` | string, nullable | ISO-8601 instant (`Instant.toString()`) of the most recent `ModelLibrary#saveThumbnail`, or `null` if no thumbnail has been saved yet. A content-derived cache-busting value for a consumer serving `thumbnailPath`'s bytes over a stable URL — not a meaningful timestamp otherwise. See "Thumbnails" below. |

`RbxModel.copy(newDisplayName, newDescription, newCategories)` is the one mutation path — it
returns a new instance with `id`, `originalFileName`, `format`, `fileSizeBytes`, `dateAdded`,
`thumbnailPath`, `thumbnailUpdatedAt`, and `companionFileName` all carried over unchanged; only the
three catalog-editing fields can move.

## Library-level vs. per-model metadata

Two distinct `name`/`description` pairs exist in the same file, easy to conflate:

- **Library-level** — `RbxmlibManifest.name`/`description`, describing the archive as a whole
  (e.g. `"Bundled models"` / `"Models bundled with rbxslicer. ..."`). Read via
  `ModelLibrary#getDisplayName()` (falls back to the archive file's base name if `name` is `null`
  or blank — see `ModelLibrary.java:122-125`) and `ModelLibrary#getDescription()` (`null` if never
  set, no fallback). Written via `RbxmlibArchive.create(path, name, description)` at creation time,
  or `RbxmlibArchive.updateLibraryMetadata(path, name, description)` /
  `ModelLibrary#updateLibraryMetadata(name, description)` afterwards — the latter guarded by the
  same `isWritable()` check as every other `ModelLibrary` mutator, throwing
  `IllegalStateException` on a read-only library.
- **Per-model** — each `RbxModel`'s own `displayName`/`description`, describing one model entry.
  Editable via `ModelLibrary#updateMetadata(modelId, ...)`.

Both pairs are nullable independently — a library can have a `name` but no per-model descriptions
set (or vice versa); nothing links them.

## Identity is per-library, not global

A model `id` is unique only within the archive that contains it — `ModelLibraryManager`
deliberately keeps no merged cross-library view, so two separately-opened `.rbxmlib` archives may
legitimately contain a model sharing the same `id` without conflict. A qualified reference is
always `(libraryId, modelId)` — `ModelLibraryManager#findById(libraryId, modelId)` is the one
resolver that takes both, and is exactly what a per-user preference like a favourite has to key on
(see `ModelFavouritesStore`/`FavouriteRef`).

`ModelLibrary#getId()` (the library's own identity, not to be confused with a model `id`) is the
manifest's own `libraryId` — a minted random UUID string, independent of the archive's file path.
`ModelLibrary#openUser` reads it directly for a version-2 archive, or backfills one
(`RbxmlibArchive#ensureLibraryId`, bumping the manifest to `version 2`) for a writable version-1
archive that predates the field. A **read-only** version-1 archive can't be backfilled, so it falls
back to its absolute, normalized path string instead, with a warning — that fallback id does not
survive the archive being moved, unlike a real `libraryId`. Every bundled library uses a fixed
constant instead of either — `ModelLibrary.BUNDLED_ID` (`"bundled"`) for the main one,
`SUNGLASSES_BUNDLED_ID`/`PACKING_CLIPS_BUNDLED_ID`/`MONEY_BOX_BUNDLED_ID`/`COOKIE_CUTTER_BUNDLED_ID`
for the four curated ones — since none has a stable on-disk path of its own (each is extracted to
a fresh temp file every run), so `openBundled()`/`openAllBundled()` never consult the manifest's
`libraryId` at all (see "The bundled set" below).

**A copied archive** carries its source's `libraryId` verbatim — opening both copies in the same
session collides. `ModelLibraryManager#register` detects this (a second library id-equal to an
already-open one) and re-mints a fresh id for the writable newcomer (`RbxmlibArchive#setLibraryId`
+ reopen), or falls back to its path if it isn't writable — either way logging the collision, since
it's expected to be rare.

## Mesh bytes are stored opaquely

This module never parses STL/OBJ/etc. geometry — `addModel` records only what it can read without
parsing: original file name, extension (`format`), size, and an import timestamp. There is no
vertex/face count, no bounding-box, no mesh validation anywhere in this format or the code that
reads/writes it. Any geometry parsing belongs in a consuming layer (`rbxslicer-mesh`'s STL/OBJ
readers, or `rbxslicer-ui`), not here.

## Companion files

`ModelLibrary#addModel` accepts only `.stl`, `.obj`, `.step` and `.stp` (`IllegalArgumentException` otherwise). For
an `.obj`, it looks — case-insensitively, existence only, the `.obj`'s own content is never parsed
— for a sibling `<baseName>.mtl` next to the source file at import time. If found, its bytes are
stored alongside the model's own at `models/<id>/<companionFileName>` and recorded on
`RbxModel.getCompanionFileName()`; `RbxmlibArchiveTest`'s `cube.obj`/`cube.mtl` fixture pair
exercises this (`addModelWithCompanionStoresBothFiles`). No match leaves the field `null`; none of
the bundled archives currently ship an `.obj` model, so every bundled `RbxModel` today carries
`companionFileName: null` regardless. Retrieve the stored bytes via
`ModelLibrary#openCompanionData(modelId)` / `RbxmlibArchive.readCompanionData(archivePath, model)`
— both return `Optional.empty()` for a model with none.

## Thumbnails

`ModelLibrary#saveThumbnail(modelId, pngBytes)` writes (or replaces) `models/<id>/thumbnail.png`
and stamps that model's manifest entry's `thumbnailPath` to the archive-relative path, verbatim —
this module does no image decoding/encoding of its own, it only stores whatever PNG bytes the
caller hands it (`rbxslicer-ui`'s model preview renders and hands over its own snapshot; see
`AppBridge#handleSaveModelThumbnail`). It also stamps `thumbnailUpdatedAt` to the current instant,
so a consumer serving the thumbnail over a stable URL (a save can replace one in place at the same
path) has a content-derived value to cache-bust with, distinguishing "the same thumbnail" from "a
new one just replaced it" without diffing bytes. `RbxmlibArchive.readThumbnail`/
`ModelLibrary#openThumbnail` read the bytes back. A bundled library is read-only
(`saveThumbnail` throws `IllegalStateException` on it like every other mutator), so its thumbnails
can't be saved at runtime — every bundled model instead carries one baked into the committed
archive, rendered through the same `<model-preview>` the model dialog opens with (512×512, transparent
background) by `rbxslicer-ui`'s `ui/scripts/render-bundled-thumbnails.mjs` and written in by
`seed.BundledThumbnailWriter`. A user model's `thumbnailPath`/`thumbnailUpdatedAt` are both `null`
until its first snapshot is saved.

## STEP previews

A STEP model can't be drawn without tessellating it, so `ModelLibrary#savePreview(modelId, stlBytes)`
keeps a binary STL as `models/<id>/preview.stl` and `ModelLibrary#openPreview` reads it back.
`rbxslicer-ui` makes it in the background after an import (or on first view, if missing). It is for
display only — the STEP file remains the model, and adding it to a project tessellates it again.
There is no manifest field: the entry existing is the record, so the manifest and `version` are
unchanged. Only STEP models can have one (another format's own file could be named `preview.stl`),
and removing a model removes it. A read-only library can't gain one at runtime.

## Creating and mutating an archive

`RbxmlibArchive.create(path)` / `create(path, name, description)` writes an empty manifest at
`version 2` with a freshly minted `libraryId` (`throws IOException` if `path` already exists) —
used by `ModelLibraryManager#createLibrary` so a freshly created, still-empty library survives a
restart before any model is added to it. `RbxmlibArchive.addModel` can also create the archive
lazily on first use (`create=true` open), for callers that don't need an empty library to persist
before the first import.

Every other operation — `addModel`, `removeModel`, `updateModel`, `updateLibraryMetadata` — opens
the ZIP via `FileSystems.newFileSystem`, edits it, and closes it; there is no batching or
transaction spanning multiple calls. `removeModel` deletes both the manifest entry and the
`models/<id>/` subtree recursively; `updateModel`/`updateLibraryMetadata` only ever rewrite
`manifest.json`, never touching stored model bytes. All four of `addModel`/`removeModel`/
`updateModel`/`updateLibraryMetadata` preserve `version` and `libraryId` — the first three via
`RbxmlibManifest#withModels`, the last by threading `manifest.getLibraryId()` through explicitly.

Two more manifest-only operations exist purely to manage `libraryId` itself:
`RbxmlibArchive.ensureLibraryId(path)` returns the existing `libraryId` unchanged, or mints and
persists one (bumping to `version 2`) if the manifest doesn't have one yet — idempotent, and what
`ModelLibrary#openUser` calls for a writable archive. `RbxmlibArchive.setLibraryId(path, id)`
unconditionally overwrites `libraryId` with a caller-supplied value; the only production caller is
`ModelLibraryManager#reidentify`, re-minting a fresh id for a writable archive that collided with
an already-open one's id (see "Identity is per-library, not global" above) — a real user archive
should use `ensureLibraryId` instead, which mints its own id rather than taking one.

## The bundled set

`src/main/resources/models/models.rbxmlib` — 8 models, `name: "Bundled models"`,
`description: "Models bundled with rbxslicer.  This library contains models originally bundled
with the original AutoMaker package from CEL."` (double space after the first sentence is verbatim
in the committed file). Every entry carries `categories: ["Sample"]`,
`description: "Bundled sample model."`, a baked-in `thumbnailPath` (`models/<id>/thumbnail.png`) and
`companionFileName` `null`.

This archive is `version 2` with `libraryId` stamped to the fixed `ModelLibrary.BUNDLED_ID`
(`"bundled"`) via `RbxmlibArchive.setLibraryId` — consulted only for consistency with what every
other archive's manifest carries, since `ModelLibrary#openBundled()` always uses the fixed
constant regardless of what the manifest says (it has no move/rename problem to begin with — it's
extracted to a fresh temp file every run).

`colour` is stamped to `ModelLibrary.BUNDLED_COLOUR` (`"#639922"`) via `RbxmlibArchive.setColour` —
the `rbxslicer Design system`'s own bundled-library dot colour (`--success`, `tokens/colors.css`).
`SeedArchiveBuilder.build` stamps it automatically, so a regenerated archive keeps it without
further action.

| id | originalFileName | format | fileSizeBytes |
|---|---|---|---|
| `SAMPLE-CUBE` | `cube.stl` | stl | 1,255 |
| `SAMPLE-RBX-ROBOT-MM` | `RBX_ROBOT_MM.stl` | stl | 3,472,884 |
| `SAMPLE-RBX-ROBOT` | `rbx_robot.stl` | stl | 5,000,984 |
| `SAMPLE-TEST-100SQ` | `test_100sq.stl` | stl | 355,584 |
| `SAMPLE-RBX-SPIRAL-CUP-BRANDED` | `rbx_spiral_cup_branded.stl` | stl | 981,884 |
| `SAMPLE-RBX-ESPRESSO` | `rbx_espresso.stl` | stl | 813,684 |
| `SAMPLE-RBX-VASE` | `rbx_vase.stl` | stl | 1,139,384 |
| `SAMPLE-BICUBE` | `bicube.stl` | stl | 73,384 |

6 of these (everything except `cube`/`bicube`) are real sample parts copied from
`openautomaker-test-environment`'s model set; `cube` is a tiny synthetic fixture and `bicube` is a
test fixture borrowed from `openautomaker-project`'s importer tests. All 8 `dateAdded` values are a
single seed-build-time stamp, not a real per-model import history. Regenerate via
`SeedArchiveBuilder.main(sourceDir, outputPath)` and commit the result if the seed set changes —
see `CLAUDE.md`'s "Bundled Sample Models" for the full regeneration/test-count-update procedure.
This file is committed to source control and is **not** regenerated at build or run time.

`pyramid.obj`, a tiny synthetic fixture with no real-world counterpart, previously shipped here and
has been dropped — it added no value beyond `cube`/`bicube`, which already exercise the same
"tiny synthetic STL" role. `SAMPLE-RBX-SUNGLASSES-SIDE-L`/`SAMPLE-RBX-SUNGLASSES`/
`SAMPLE-RBX-SUNGLASSES-SIDE-R`, `SAMPLE-RBX-COOKIE-CUTTER`/`SAMPLE-RBX-COOKIE-CUTTER-LOGO`, and
`SAMPLE-RBX-MONEY-BOX-L`/`SAMPLE-RBX-MONEY-BOX-WINDOW` also previously shipped here and have moved
into their own curated archives instead — see "The curated sample sets" below.

## The curated sample sets

Four more `.rbxmlib` archives ship in the same `src/main/resources/models/` directory, each
grouping a related multi-part model that used to live in the single bundled archive above. Each is
extracted and opened alongside `models.rbxmlib` by `ModelLibrary#openAllBundled()` — the
five-entry `ModelLibrary.BUNDLED_SPECS` list names every bundled resource, its fixed id, and a
fallback display name — and `ModelLibraryManager` opens that whole set at construction
(`getBundledLibraries()`), so all five appear in `getLibraries()` from startup, main library first,
each read-only (`ModelOrigin.BUNDLED`) and un-closeable exactly like the main one. Each has its own
fixed id constant on `ModelLibrary` (`SUNGLASSES_BUNDLED_ID`/`PACKING_CLIPS_BUNDLED_ID`/
`MONEY_BOX_BUNDLED_ID`/`COOKIE_CUTTER_BUNDLED_ID`) stamped into its manifest's `libraryId` the same
way `ModelLibrary.BUNDLED_ID` is stamped into the main archive's — see "The bundled set" above.
Unlike `models.rbxmlib`'s models, each model in these four carries its own descriptive
`description` rather than the generic `"Bundled sample model."` string.

Each curated archive's `colour` is also stamped from the design system's token set (`tokens/colors.css`,
`tokens/feature-colors.css`), one hue apart from every sibling and from the main bundled archive's
`--success` green: `sunglasses.rbxmlib` → `#185FA5` (`--info`), `packing-clips.rbxmlib` → `#BA7517`
(`--warning`), `money-box.rbxmlib` → `#534AB7` (`--accent-purple`), `cookie-cutter.rbxmlib` →
`#B4B2A9` (`--text-4`). `--brand` is deliberately not used for any library dot — it's rationed to
the single primary action per view, the EPROM chip, the Preview scrubber, and "currently doing"
indicators (see `rbxslicer-ui/CLAUDE.md`'s "Non-negotiables from `readme.md`").

**`sunglasses.rbxmlib`** — `name: "Sunglasses"`, 3 models (frame + left/right temple arms, all
copied from `openautomaker-test-environment`'s model set):

| id | originalFileName | displayName | fileSizeBytes |
|---|---|---|---|
| `SAMPLE-RBX-SUNGLASSES` | `rbx_sunglasses.stl` | Sunglasses frame | 4,718,184 |
| `SAMPLE-RBX-SUNGLASSES-SIDE-L` | `rbx_sunglasses_side_l.stl` | Sunglasses left arm | 1,238,284 |
| `SAMPLE-RBX-SUNGLASSES-SIDE-R` | `rbx_sunglasses_side_r.stl` | Sunglasses right arm | 1,571,984 |

**`packing-clips.rbxmlib`** — `name: "Packing Clips"`, 5 models (bed/gantry/Z-carriage transit
clips, all copied from `openautomaker-test-environment`'s model set):

| id | originalFileName | displayName | fileSizeBytes |
|---|---|---|---|
| `SAMPLE-RBX-BED-PACKING-CLIP` | `rbx_bed_packing_clip.stl` | Bed packing clip | 240,884 |
| `SAMPLE-RBX-GANTRY-PACKING-CLIP` | `rbx_gantry_packing_clip.stl` | Gantry packing clip | 238,584 |
| `SAMPLE-RBX-Z-CARRIAGE-PACKING-CLIP-L` | `rbx_z-carriage_packing_clip_l.stl` | Z-carriage packing clip (left) | 254,884 |
| `SAMPLE-RBX-Z-CARRIAGE-PACKING-CLIP-R-L` | `rbx_z-carriage_packing_clip_r_l.stl` | Z-carriage packing clip (right, lower) | 48,884 |
| `SAMPLE-RBX-Z-CARRIAGE-PACKING-CLIP-R-U` | `rbx_z-carriage_packing_clip_r_u.stl` | Z-carriage packing clip (right, upper) | 963,884 |

**`money-box.rbxmlib`** — `name: "Money Box"`, 2 models (box body + coin-slot window insert, both
copied from `openautomaker-test-environment`'s model set):

| id | originalFileName | displayName | fileSizeBytes |
|---|---|---|---|
| `SAMPLE-RBX-MONEY-BOX-L` | `rbx_money_box_l.stl` | Money box body | 3,693,584 |
| `SAMPLE-RBX-MONEY-BOX-WINDOW` | `rbx_money_box_window.stl` | Money box window | 2,508,284 |

**`cookie-cutter.rbxmlib`** — `name: "Cookie Cutter"`, 2 models (cutter body + embossed logo
insert, both copied from `openautomaker-test-environment`'s model set):

| id | originalFileName | displayName | fileSizeBytes |
|---|---|---|---|
| `SAMPLE-RBX-COOKIE-CUTTER` | `rbx_cookie_cutter.stl` | Cookie cutter | 4,711,984 |
| `SAMPLE-RBX-COOKIE-CUTTER-LOGO` | `rbx_cookie_cutter_logo.stl` | Cookie cutter logo | 4,772,184 |

All four are hand-built (not via `SeedArchiveBuilder`, which only tags a flat directory of files
with the generic bundled name/description/category) and committed to source control; regenerate by
rebuilding via `RbxmlibArchive.create`/`addModel` directly if their source set ever changes.

## Consumers

No module outside `rbxslicer-model` imports `org.rbxslicer.model` today (confirmed by grep across
the reactor) — this library isn't wired into `rbxslicer-ui`, `rbxslicer-project`, or
`rbxslicer-workflow` yet. The only consumer of this format currently is this module's own
`ModelLibrary`/`ModelLibraryManager`/`ModelLibraryTestApp`.

## Known limits

- **`version` only gates the `libraryId` backfill, nothing else.** A manifest whose `version` is
  newer than `RbxmlibArchive.FORMAT_VERSION` only gets a log warning on read, not a rejection or a
  migration path — it is otherwise parsed exactly like any other manifest.
- **`format` is not validated on read.** `addModel` only ever writes `"stl"`/`"obj"`/`"step"`/`"stp"`, but a
  hand-edited or foreign-tool-written manifest could claim any string; nothing downstream checks it
  against the actual stored file's extension or content.
- **`fileSizeBytes` is not re-verified.** Captured once at import via `Files.size`, never compared
  against the actual ZIP entry's length on subsequent reads.
- **`id` uniqueness is enforced only for library-minted ids, and only within one archive.**
  `ModelLibrary#generateUniqueId` retries against the in-memory index until unique, but
  `RbxmlibArchive.addModel` itself performs no uniqueness check — a caller supplying its own
  `RbxModel` with an `id` already present in that archive succeeds silently, appending a second
  entry under the same `id` rather than rejecting or overwriting it. Once duplicated,
  `RbxmlibArchive.updateModel`/`removeModel` then act on **every** entry sharing that `id` (both
  filter/map by equality, not by first match), not just one.
- **No override/shadow layer.** Unlike `MaterialOrigin`'s `OVERRIDDEN` state, `ModelOrigin` has
  only `BUNDLED`/`USER` — the bundled library is read-only and can't be shadowed by a user library
  sharing its fixed id, and there is no reset-to-default operation.
- **`FAIL_ON_UNKNOWN_PROPERTIES` is left at Jackson's default (`true`).** A stray/extra key in a
  hand-edited `manifest.json` is a hard parse failure for the whole archive — `RbxmlibArchive`
  has no partial-recovery mode, unlike `PrintHeadLibraryManager`'s per-file skip-and-warn behaviour
  for a bad `.rbxprinthead` (there is only one manifest per archive, so "skip this entry" isn't a
  meaningful degradation here).
