# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-model`.

## What This Is

Standalone 3D model library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Defines a ZIP-container `.rbxmlib`
archive format that holds a catalog of model files (mesh bytes stored opaquely — this module
never parses geometry) plus catalog metadata, and ships a bundled sample set in that same
format. Not part of the `openautomaker-parent` reactor. Inherits version/plugin management from
`rbxslicer-parent` (a sibling module — see root CLAUDE.md) and still builds standalone from this
directory, Java 25.

Unlike `rbxslicer-material`/`rbxslicer-printhead`, there is no legacy catalog to migrate from —
no `Legacy*Reader` and no `migrate` package here. The bundled seed is built directly from raw
sample files by `seed.SeedArchiveBuilder`, a one-time tool analogous to the sibling migrators.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.model`) is committed
and live — the real Maven build compiles under it. Exports `org.rbxslicer.model` only;
`debug`/`seed` stay unexported. `opens org.rbxslicer.model to com.fasterxml.jackson.databind`
for `@JsonCreator`-based deserialization. **`requires jdk.zipfs`** — the NIO ZIP FileSystem
provider (`FileSystems.newFileSystem(Path, ...)`) that `RbxmlibArchive` depends on lives in the
JDK platform module `jdk.zipfs`, not `java.base`; without this `requires`, opening a `.rbxmlib`
throws `ProviderNotFoundException` under JPMS (the classpath/unnamed-module case gets it for
free, masking the problem in ad-hoc runs — a real `mvn -o test` exercising `RbxmlibArchiveTest`
is what actually proves this works). When adding a new package or a dependency on a JDK/third-party
module, update this file and verify with a real `mvn -o compile` — IDE diagnostics can disagree
with the actual build.

## Build Commands

```bash
cd rbxslicer-model
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
mvn exec:exec                      # ModelLibraryTestApp debug UI
```

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.model` | `RbxModel` (a model's catalog metadata), `RbxmlibManifest` (`manifest.json` — version + all `RbxModel`s), `RbxmlibArchive` (reads/writes the `.rbxmlib` ZIP container), `ModelEntry`/`ModelOrigin` (`BUNDLED`/`USER`), `ModelLibraryManager` (loads the bundled sample archive + a user archive) |
| `org.rbxslicer.model.seed` | `SeedArchiveBuilder` — one-time tool that packs a directory of sample model files into a `.rbxmlib`. Its *output*, not the tool itself, is what ships: see below |
| `org.rbxslicer.model.debug` | `ModelLibraryTestApp` — Swing debug harness, `mvn exec:exec` |

## The `.rbxmlib` Format

A ZIP container. **One archive holds the whole library** (all models, not one archive per
model). Layout:

```
manifest.json                      — RbxmlibManifest: version + List<RbxModel>
models/<id>/<originalFileName>     — the model's bytes, verbatim, original file name preserved
models/<id>/<companionFileName>    — an .obj's companion .mtl, if one was found alongside it at import
models/<id>/thumbnail.png          — reserved; absent until thumbnail generation is implemented
```

`<id>` is a library-unique id (`"M" + 15 hex chars` for user models, minted by
`ModelLibraryManager`; `"SAMPLE-..."` for bundled ones). `manifest.json` field names are a
stable wire contract — renaming one is a breaking change for the bundled archive and every
user's library archive. `ModelLibraryManager` takes the user archive's file path directly (not a
directory) — the archive may be named anything; `ModelLibraryManager.DEFAULT_LIBRARY_FILENAME`
(`"Model Library.rbxmlib"`) is the suggested default for a caller with no preference of its own.
That file is mutated in place by `RbxmlibArchive` on every add/remove/metadata-edit (opens the
ZIP via `FileSystems.newFileSystem`, edits, closes — the same technique `RbxprojWriter` in
`openautomaker-project` uses for `.rbxproj`, reimplemented here since `rbxslicer-model` cannot
depend across reactors on that module).

**Mesh bytes are stored opaquely.** This module does not parse STL/OBJ/etc. geometry, validate
mesh content, or count vertices/faces — `addModel` records only what it can read without parsing:
original file name, extension (`format`), size, and an import timestamp. Any geometry parsing
belongs in a consuming layer (e.g. `rbxslicer-ui` or a future importer module), not here.

**`addModel` only accepts `.stl` and `.obj`** — `ModelLibraryManager.SUPPORTED_FORMATS` — and
throws `IllegalArgumentException` for anything else. For an `.obj`, it looks (case-insensitively,
existence only — the `.obj`'s content is not parsed) for a sibling `<baseName>.mtl` next to the
source file and, if found, imports it alongside as `models/<id>/<companionFileName>`, recorded on
`RbxModel.getCompanionFileName()`. No companion means the field stays `null`; retrieve the stored
bytes via `ModelLibraryManager.openCompanionData(id)` / `RbxmlibArchive.readCompanionData`.

**Bundled archive is read-only; user archive write access is checked at open.** The bundled
archive's extracted temp file is marked read-only on disk (`extractBundledArchive`) as
defense-in-depth on top of the manager already refusing bundled writes at the API level. A user
archive that already exists but isn't writable (e.g. a stale read-only flag) is made writable at
construction (`ModelLibraryManager#ensureWritable`) — best-effort; a file that still can't be
made writable is left alone and the next write against it fails naturally with `IOException`.

**No override layer.** Unlike `MaterialOrigin`, `ModelOrigin` has only `BUNDLED`/`USER` — a
bundled sample cannot be shadowed by a user model sharing its id, and there is no reset-to-default
operation. Every `addModel` call mints a fresh id.

**Thumbnails are a reserved slot, not implemented.** `RbxModel.getThumbnailPath()` and
`RbxmlibArchive.readThumbnail`/`ModelLibraryManager.openThumbnail` exist so a future writer has
somewhere to put a generated preview image; nothing in this module currently writes one.

## Bundled Sample Models

`src/main/resources/models/models.rbxmlib` is the bundled sample set (16 models as of writing —
2 tiny synthetic fixtures (cube/pyramid) plus 13 real sample parts copied from
`openautomaker-test-environment`'s model set (rbx_cookie_cutter, rbx_cookie_cutter_logo,
rbx_espresso, rbx_money_box_l, rbx_money_box_window, rbx_robot, RBX_ROBOT_MM,
rbx_spiral_cup_branded, rbx_sunglasses, rbx_sunglasses_side_l, rbx_sunglasses_side_r, rbx_vase,
test_100sq) plus `bicube.stl` (test fixture from `openautomaker-project`'s importer tests) — see
`ModelLibraryManagerTest.loadsBundledSampleSet`), tagged with
`ModelLibraryManager.BUNDLED_CATEGORY` (`"Sample"`) so a consumer can distinguish shipped samples
from user models. **This file is committed to source control** — it is not regenerated at build
or run time. Because it's a single archive (not per-file classpath resources), there is no
`index.json` file-listing trick here unlike the sibling modules — the archive's own
`manifest.json` is the index. Regenerate via `SeedArchiveBuilder.main(sourceDir, outputPath)` and
commit the result if the seed set changes; bundled models' `dateAdded` is a build-time stamp with
no meaning as a user action.

Because the NIO ZIP FileSystem provider needs a real, seekable `Path` (a ZIP's central directory
is read from the end of the file) and a classpath resource is only available as an
`InputStream`, `ModelLibraryManager` copies the bundled resource to a deleted-on-exit temp file
at construction before reading it — unlike the sibling modules, which read their (plain JSON)
bundled resources directly via `getResourceAsStream`.

## Testing

JUnit 5 + AssertJ. `src/test/resources/cube.stl` is a real (small, valid) ASCII STL fixture used
by both `RbxmlibArchiveTest` (exercises the ZIP container directly — the seam most exposed to
the `jdk.zipfs` JPMS risk above) and `ModelLibraryManagerTest`. `cube.obj`/`cube.mtl` (a matching
pair) and `lonely.obj` (no companion) exercise the companion-`.mtl` detection path; `not-a-model.txt`
exercises the unsupported-format rejection. `RbxModelJsonTest` locks the
`manifest.json` field-name contract using a plain `ObjectMapper` (there is no standalone
model-level codec class — models are never serialized as JSON outside the archive, so none is
needed). If the bundled sample count changes (re-running `SeedArchiveBuilder`), update the
expected count in `ModelLibraryManagerTest`.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).
