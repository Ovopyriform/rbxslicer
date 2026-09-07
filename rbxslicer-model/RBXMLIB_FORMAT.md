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
deliberately left at version 1 with no `libraryId`** — see "The bundled set" below.

## Shape

Archive layout (see the bundled sample library for the full byte-faithful example table below):

```
manifest.json                      — RbxmlibManifest: version, libraryId, name, description, models[]
models/<id>/<originalFileName>     — the model's bytes, verbatim, original file name preserved
models/<id>/<companionFileName>    — an .obj's companion .mtl, if one was found alongside it at import
models/<id>/thumbnail.png          — reserved; no writer exists yet (see "Thumbnails" below)
```

`manifest.json` from the real bundled archive (`src/main/resources/models/models.rbxmlib`),
truncated to two entries — the full 16-model manifest is in "The bundled set" below. This is a
version-1 example with no `libraryId`; a freshly created or backfilled archive is version 2 and
carries one — see "Identity is per-library, not global" below for the shape of that field:

```json
{
  "version" : 1,
  "name" : "Bundled models",
  "description" : "Models bundled with rbxslicer.  This library contains models originally bundled with the original AutoMaker package from CEL.",
  "models" : [ {
    "id" : "SAMPLE-CUBE",
    "originalFileName" : "cube.stl",
    "displayName" : "cube",
    "description" : "Bundled sample model.",
    "categories" : [ "Sample" ],
    "format" : "stl",
    "fileSizeBytes" : 1255,
    "dateAdded" : "2026-07-19T22:12:22.403619Z",
    "thumbnailPath" : null,
    "companionFileName" : null
  }, {
    "id" : "SAMPLE-PYRAMID",
    "originalFileName" : "pyramid.obj",
    "displayName" : "pyramid",
    "description" : "Bundled sample model.",
    "categories" : [ "Sample" ],
    "format" : "obj",
    "fileSizeBytes" : 78,
    "dateAdded" : "2026-07-19T22:12:22.878446Z",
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

### `RbxmlibManifest` — 5 fields, constructor order (`RbxmlibManifest.java`)

| Field | JSON type | Description |
|---|---|---|
| `version` | integer | Format version — `1` or `2`, see the intro above. |
| `libraryId` | string, nullable | The library's own minted identifier (a random UUID string) — see "Identity is per-library, not global" below. `null` on an unbackfilled version-1 manifest. |
| `name` | string, nullable | The **library's own** display name, e.g. `"Bundled models"`. `null` for an archive created before this field existed, or whose caller declined to set it. |
| `description` | string, nullable | The **library's own** description. Same nullability as `name`. |
| `models` | array of objects | Every model's catalog metadata — see `RbxModel` below. `null` on read is normalised to an empty list (`RbxmlibManifest`'s constructor: `models == null ? List.of() : List.copyOf(models)`), never returned as `null`. |

`RbxmlibManifest.withModels(List<RbxModel>)` returns a copy with only the model list replaced —
`version`, `libraryId`, `name`, and `description` all carried over. `RbxmlibArchive.addModel`/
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
| `format` | string | Lower-case file extension without the leading dot, e.g. `"stl"`, `"obj"` — the only two values `ModelLibrary#addModel` accepts on import, though nothing enforces that constraint on read (a hand-edited manifest could claim any string). |
| `fileSizeBytes` | integer (long) | Byte size of the stored model file, captured via `Files.size(sourceFile)` at import — not re-verified against the actual ZIP entry length on read. |
| `dateAdded` | string | ISO-8601 instant (`Instant.toString()`), e.g. `"2026-07-19T22:12:22.403619Z"`. For a bundled model this is a seed-build-time stamp, not a meaningful user action — see "The bundled set" below. |
| `thumbnailPath` | string, nullable | Reserved archive-relative path to a thumbnail entry (e.g. `"models/<id>/thumbnail.png"`). Always `null` today — see "Thumbnails" below. |
| `companionFileName` | string, nullable | File name of an `.obj` model's companion `.mtl`, stored alongside its own bytes at `models/<id>/<companionFileName>`, or `null` if none was found (or the model isn't an `.obj`). See "Companion files" below. |

`RbxModel.copy(newDisplayName, newDescription, newCategories)` is the one mutation path — it
returns a new instance with `id`, `originalFileName`, `format`, `fileSizeBytes`, `dateAdded`,
`thumbnailPath`, and `companionFileName` all carried over unchanged; only the three catalog-editing
fields can move.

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
survive the archive being moved, unlike a real `libraryId`. The one bundled library uses the fixed
constant `ModelLibrary.BUNDLED_ID` (`"bundled"`) instead of either — it has no stable on-disk path
of its own (extracted to a fresh temp file every run), so `openBundled()` never consults the
manifest's `libraryId` at all (see "The bundled set" below).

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

`ModelLibrary#addModel` accepts only `.stl` and `.obj` (`IllegalArgumentException` otherwise). For
an `.obj`, it looks — case-insensitively, existence only, the `.obj`'s own content is never parsed
— for a sibling `<baseName>.mtl` next to the source file at import time. If found, its bytes are
stored alongside the model's own at `models/<id>/<companionFileName>` and recorded on
`RbxModel.getCompanionFileName()`; `RbxmlibArchiveTest`'s `cube.obj`/`cube.mtl` fixture pair
exercises this (`addModelWithCompanionStoresBothFiles`). No match leaves the field `null` — this is
the common case even for bundled `.obj` models: the bundled `SAMPLE-PYRAMID` (`pyramid.obj`) has no
`.mtl` and so carries `companionFileName: null`. Retrieve the stored bytes via
`ModelLibrary#openCompanionData(modelId)` / `RbxmlibArchive.readCompanionData(archivePath, model)`
— both return `Optional.empty()` for a model with none.

## Thumbnails

`thumbnailPath` and a `models/<id>/thumbnail.png` entry are a **reserved slot, not implemented**.
`RbxmlibArchive.readThumbnail`/`ModelLibrary#openThumbnail` exist so a future writer has somewhere
to put a generated preview image; nothing in this module currently generates or writes one, and
every model's `thumbnailPath` is `null` today, bundled or user.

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

`src/main/resources/models/models.rbxmlib` — 16 models, `name: "Bundled models"`,
`description: "Models bundled with rbxslicer.  This library contains models originally bundled
with the original AutoMaker package from CEL."` (double space after the first sentence is verbatim
in the committed file). Every entry carries `categories: ["Sample"]`,
`description: "Bundled sample model."`, and `thumbnailPath`/`companionFileName` both `null`.

**This archive is deliberately left at `version 1` with no `libraryId`** rather than being
regenerated when the field was added — it has no move/rename problem to begin with (it's extracted
to a fresh temp file every run, and `ModelLibrary#openBundled()` always uses the fixed
`ModelLibrary.BUNDLED_ID` regardless of what the manifest says), and regenerating it would rewrite
every model's `dateAdded` and churn a multi-MB binary in git for no behavioural gain.
`SeedArchiveBuilder` does stamp `libraryId = ModelLibrary.BUNDLED_ID` (via
`RbxmlibArchive.setLibraryId`, so a future regeneration stays consistent) but has not been re-run
to produce the currently-committed file.

| id | originalFileName | format | fileSizeBytes |
|---|---|---|---|
| `SAMPLE-CUBE` | `cube.stl` | stl | 1,255 |
| `SAMPLE-RBX-ROBOT-MM` | `RBX_ROBOT_MM.stl` | stl | 3,472,884 |
| `SAMPLE-RBX-ROBOT` | `rbx_robot.stl` | stl | 5,000,984 |
| `SAMPLE-RBX-SUNGLASSES-SIDE-L` | `rbx_sunglasses_side_l.stl` | stl | 1,238,284 |
| `SAMPLE-TEST-100SQ` | `test_100sq.stl` | stl | 355,584 |
| `SAMPLE-RBX-SPIRAL-CUP-BRANDED` | `rbx_spiral_cup_branded.stl` | stl | 981,884 |
| `SAMPLE-RBX-ESPRESSO` | `rbx_espresso.stl` | stl | 813,684 |
| `SAMPLE-RBX-COOKIE-CUTTER` | `rbx_cookie_cutter.stl` | stl | 4,711,984 |
| `SAMPLE-RBX-VASE` | `rbx_vase.stl` | stl | 1,139,384 |
| `SAMPLE-RBX-MONEY-BOX-L` | `rbx_money_box_l.stl` | stl | 3,693,584 |
| `SAMPLE-RBX-MONEY-BOX-WINDOW` | `rbx_money_box_window.stl` | stl | 2,508,284 |
| `SAMPLE-PYRAMID` | `pyramid.obj` | obj | 78 |
| `SAMPLE-RBX-SUNGLASSES` | `rbx_sunglasses.stl` | stl | 4,718,184 |
| `SAMPLE-RBX-COOKIE-CUTTER-LOGO` | `rbx_cookie_cutter_logo.stl` | stl | 4,772,184 |
| `SAMPLE-RBX-SUNGLASSES-SIDE-R` | `rbx_sunglasses_side_r.stl` | stl | 1,571,984 |
| `SAMPLE-BICUBE` | `bicube.stl` | stl | 73,384 |

13 of these (everything except `cube`, `pyramid`, `bicube`) are real sample parts copied from
`openautomaker-test-environment`'s model set; `cube`/`pyramid` are tiny synthetic fixtures and
`bicube` is a test fixture borrowed from `openautomaker-project`'s importer tests. All 16
`dateAdded` values are a single seed-build-time stamp (`SeedArchiveBuilder`, run once,
2026-07-19), not a real per-model import history. Regenerate via
`SeedArchiveBuilder.main(sourceDir, outputPath)` and commit the result if the seed set changes —
see `CLAUDE.md`'s "Bundled Sample Models" for the full regeneration/test-count-update procedure.
This file is committed to source control and is **not** regenerated at build or run time.

## Consumers

No module outside `rbxslicer-model` imports `org.rbxslicer.model` today (confirmed by grep across
the reactor) — this library isn't wired into `rbxslicer-ui`, `rbxslicer-project`, or
`rbxslicer-workflow` yet. The only consumer of this format currently is this module's own
`ModelLibrary`/`ModelLibraryManager`/`ModelLibraryTestApp`.

## Known limits

- **`version` only gates the `libraryId` backfill, nothing else.** A manifest whose `version` is
  newer than `RbxmlibArchive.FORMAT_VERSION` only gets a log warning on read, not a rejection or a
  migration path — it is otherwise parsed exactly like any other manifest.
- **`format` is not validated on read.** `addModel` only ever writes `"stl"`/`"obj"`, but a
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
- **No thumbnail writer.** `thumbnailPath` and the `thumbnail.png` entry are read-only reserved
  slots today — see "Thumbnails" above.
- **`FAIL_ON_UNKNOWN_PROPERTIES` is left at Jackson's default (`true`).** A stray/extra key in a
  hand-edited `manifest.json` is a hard parse failure for the whole archive — `RbxmlibArchive`
  has no partial-recovery mode, unlike `PrintHeadLibraryManager`'s per-file skip-and-warn behaviour
  for a bad `.rbxprinthead` (there is only one manifest per archive, so "skip this entry" isn't a
  meaningful degradation here).
