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

`ModelLibraryManager` opens **multiple** user libraries at once (`ModelLibrary`, one per open
archive) alongside the single always-present, read-only bundled library, tracks one of them as the
*active* (write-target) library, and persists the open set + active selection via
`java.util.prefs` so a relaunch reopens what the user had open. See "Multiple Libraries" and
"Persistence" below.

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
is what actually proves this works). **`requires java.prefs`** — `PreferencesModelLibraryRegistryStore`
persists the open library set + active selection; a JDK platform module, so no new Maven
dependency, and the persistence types stayed in the existing (already `exports`/`opens`)
`org.rbxslicer.model` package specifically to avoid a second `exports`/`opens` pair. **`requires
io.avaje.inject;`** and `provides io.avaje.inject.spi.InjectExtension with
org.rbxslicer.model.ModelModule;` — `ModelLibraryManager` carries `@Singleton` directly (its
constructor already takes the `ModelLibraryRegistryStore` interface); `ModelInjectFactory`'s
`@Bean` method provides that interface's `PreferencesModelLibraryRegistryStore` implementation
(see root CLAUDE.md's "RBXSlicer" section for the reactor-wide DI story). When adding a new
package or a dependency on a JDK/third-party module, update this file and verify with a real
`mvn -o compile` — IDE diagnostics can disagree with the actual build.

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
| `org.rbxslicer.model` | `RbxModel` (a model's catalog metadata), `RbxmlibManifest` (`manifest.json` — version + all `RbxModel`s), `RbxmlibArchive` (reads/writes the `.rbxmlib` ZIP container), `ModelLibrary` (one open archive — models, mutators, writability; bundled or one user library), `ModelEntry`/`ModelOrigin` (`BUNDLED`/`USER` — now a property of a *library*, not an individual model), `ModelLibraryManager` (owns the open set of `ModelLibrary`s, the active-library selection, and persistence), `ModelLibraryRegistryStore`/`PreferencesModelLibraryRegistryStore`/`PersistedLibraryRef` (persist the open set + active selection) |
| `org.rbxslicer.model.seed` | `SeedArchiveBuilder` — one-time tool that packs a directory of sample model files into a `.rbxmlib`. Its *output*, not the tool itself, is what ships: see below |
| `org.rbxslicer.model.debug` | `ModelLibraryTestApp` — Swing debug harness with a library selector (open/new/close/make-active) driving a per-library models table, `mvn exec:exec` |

## The `.rbxmlib` Format

A ZIP container. **One archive holds one library** (all of that library's models, not one archive
per model). Layout:

```
manifest.json                      — RbxmlibManifest: version + List<RbxModel>
models/<id>/<originalFileName>     — the model's bytes, verbatim, original file name preserved
models/<id>/<companionFileName>    — an .obj's companion .mtl, if one was found alongside it at import
models/<id>/thumbnail.png          — reserved; absent until thumbnail generation is implemented
```

`<id>` is a model id unique **within its library** (`"M" + 15 hex chars` for user models, minted
by `ModelLibrary`; `"SAMPLE-..."` for bundled ones) — not globally unique. Two open libraries may
legitimately contain a model with the same id; there is no merged view to make that ambiguous (see
"Multiple Libraries" below). `manifest.json` field names are a stable wire contract — renaming one
is a breaking change for the bundled archive and every user's library archive.

An archive is created empty via `RbxmlibArchive.create` (used by `ModelLibraryManager#createLibrary`
so a freshly created library survives a restart before any model is added to it) or lazily by
`RbxmlibArchive.addModel`'s own `create=true` open. Either way it's then mutated in place on every
add/remove/metadata-edit (opens the ZIP via `FileSystems.newFileSystem`, edits, closes — the same
technique `RbxprojWriter` in `openautomaker-project` uses for `.rbxproj`, reimplemented here since
`rbxslicer-model` cannot depend across reactors on that module).

**Mesh bytes are stored opaquely.** This module does not parse STL/OBJ/etc. geometry, validate
mesh content, or count vertices/faces — `addModel` records only what it can read without parsing:
original file name, extension (`format`), size, and an import timestamp. Any geometry parsing
belongs in a consuming layer (e.g. `rbxslicer-ui` or a future importer module), not here.

**`addModel` only accepts `.stl` and `.obj`** and throws `IllegalArgumentException` for anything
else. For an `.obj`, it looks (case-insensitively, existence only — the `.obj`'s content is not
parsed) for a sibling `<baseName>.mtl` next to the source file and, if found, imports it alongside
as `models/<id>/<companionFileName>`, recorded on `RbxModel.getCompanionFileName()`. No companion
means the field stays `null`; retrieve the stored bytes via `ModelLibrary#openCompanionData` /
`RbxmlibArchive.readCompanionData`.

**No override layer.** Unlike `MaterialOrigin`, `ModelOrigin` has only `BUNDLED`/`USER` — the
bundled library is read-only and cannot be shadowed by a user library sharing its (fixed) id, and
there is no reset-to-default operation. Every `addModel` call mints a fresh, library-scoped id.

**Thumbnails are a reserved slot, not implemented.** `RbxModel.getThumbnailPath()` and
`RbxmlibArchive.readThumbnail`/`ModelLibrary#openThumbnail` exist so a future writer has
somewhere to put a generated preview image; nothing in this module currently writes one.

## Multiple Libraries

`ModelLibraryManager` opens the bundled library (always, first, read-only, `getId() ==
ModelLibrary.BUNDLED_ID`) plus zero or more user `ModelLibrary`s. There is deliberately **no
merged cross-library view** — `getLibraries()` returns handles; a caller reads a library's models
by calling `getModels()`/`findById(modelId)` on the handle it wants, and merges itself if it wants
a combined listing. `ModelLibraryManager.findById(libraryId, modelId)` is the one qualified
resolver kept on the manager, for a caller holding two strings (e.g. a reference persisted
elsewhere) rather than a handle.

**Library identity is the archive's absolute, normalized path string** (`ModelLibrary#getId()`).
It's stable within a session, meaningful across restarts, and needs no `.rbxmlib` format change.
Moving or renaming the file changes its id — but a moved/renamed library is already dropped from
the registry with a warning at the next restart (see "Persistence" below), so the two behaviours
agree rather than conflict. Two libraries with the same file name in different directories get
distinct ids for free; `getDisplayName()` (manifest file base name) may collide, which is a
presentation concern, not an identity bug. The bundled library has no stable on-disk path of its
own (extracted to a fresh temp file every run) so it uses the fixed constant `ModelLibrary.BUNDLED_ID`.

**One user library is *active*** — the target of `ModelLibraryManager#addModel`, switched via
`setActiveLibrary(libraryId)`. The first writable library opened in a session becomes active by
default if none is set yet; closing the active library falls back to another open writable user
library, or to none if none remains (`addModel` then throws `IllegalStateException`).
`setActiveLibrary` returns `false` (does not throw) for an unknown id, the bundled library, or a
read-only library — it's a "try to switch" operation a caller can use to enable/disable UI without
exception-driven control flow.

**`closeLibrary` un-registers a library — it does not delete the archive file, and it also drops
the entry from the persisted registry.** Unlike `rbxslicer-project`'s `ProjectManager`, there is no
separate close-vs-forget split: "the libraries the user chose to open" *is* what's persisted, so
closing one is the same act as forgetting it. `closeLibrary(ModelLibrary.BUNDLED_ID)` always
returns `false` — the bundled library can't be closed or made active.

**Writability is per-library, sampled at open.** `ModelLibrary` runs a best-effort repair
(`File#setWritable(true)`) on an existing-but-not-writable file when opened; if that fails, the
library still opens successfully, just with `isWritable() == false`, rather than failing outright
(a library on a read-only share or backup mount is still worth browsing). Every mutator on
`ModelLibrary` (`addModel`/`removeModel`/`updateMetadata`) guards on `isWritable()` and throws
`IllegalStateException` if not — this single guard now covers both "this is the bundled library"
and "this user library turned out to be read-only", replacing the old scattered
`origin != ModelOrigin.USER` checks. The bundled archive's extracted temp file is additionally
marked read-only **on disk** (`ModelLibrary#extractBundledArchive`) as defense-in-depth on top of
that guard. Writability is not re-sampled except on `reload()` — if permissions change mid-session
the flag goes stale and a write fails naturally with `IOException` instead.

`ModelEntry` pairs a model with its owning library's `ModelOrigin` *and* writability
(`isMutable()`/`isDeletable()` are `true` only for a `USER`-origin model in a writable library) —
without the writability half, a read-only user library would misreport its models as editable.

## Persistence

`ModelLibraryManager`'s constructor takes a `ModelLibraryRegistryStore` (`null` disables
persistence — matching the `MaterialLibraryManager(null)`-style convention elsewhere in this
reactor). `PreferencesModelLibraryRegistryStore` is the real implementation, following the same
`java.util.prefs`-backed, schema-versioned pattern as three existing copies in this reactor
(`rbxslicer-project`'s `PreferencesProjectRegistryStore`, `rbxslicer-printer`'s
`PreferencesRegisteredPrinterStore`/`PreferencesRegisteredServerStore`): node
`/org/rbxslicer/modellibraries`, one `PersistedLibraryRef` (path + cached display name) per
open library under a child `entries` node keyed by index — not a single JSON blob — to stay under
`Preferences#MAX_VALUE_LENGTH` (8192 chars). The store never throws: a corrupt entry is skipped
with a warning, a `BackingStoreException` is warned and the read/write degrades gracefully.

**The active library is a separate scalar key (`activeLibraryPath`)** on the parent node — not a
flag on `PersistedLibraryRef` — so a corrupt registry can't claim two (or zero) active libraries
independently of the open set.

**Restore drops a persisted library whose file has been deleted or moved**, warning per entry and
re-saving the registry once at the end so the dead row doesn't get re-warned on every future
launch — mirroring `org.rbxslicer.project.manager.ProjectManager#restore()`'s missing-file
pruning. If the persisted active library is itself missing (or turns out read-only), the manager
falls back to the first remaining writable user library.

## Bundled Sample Models

`src/main/resources/models/models.rbxmlib` is the bundled sample set (16 models as of writing —
2 tiny synthetic fixtures (cube/pyramid) plus 13 real sample parts copied from
`openautomaker-test-environment`'s model set (rbx_cookie_cutter, rbx_cookie_cutter_logo,
rbx_espresso, rbx_money_box_l, rbx_money_box_window, rbx_robot, RBX_ROBOT_MM,
rbx_spiral_cup_branded, rbx_sunglasses, rbx_sunglasses_side_l, rbx_sunglasses_side_r, rbx_vase,
test_100sq) plus `bicube.stl` (test fixture from `openautomaker-project`'s importer tests) — see
`ModelLibraryTest.loadsBundledSampleSet`), tagged with `ModelLibraryManager.BUNDLED_CATEGORY`
(`"Sample"`) so a consumer can distinguish shipped samples from user models. **This file is
committed to source control** — it is not regenerated at build or run time. Because it's a single
archive (not per-file classpath resources), there is no `index.json` file-listing trick here
unlike the sibling modules — the archive's own `manifest.json` is the index. Regenerate via
`SeedArchiveBuilder.main(sourceDir, outputPath)` and commit the result if the seed set changes;
bundled models' `dateAdded` is a build-time stamp with no meaning as a user action.

Because the NIO ZIP FileSystem provider needs a real, seekable `Path` (a ZIP's central directory
is read from the end of the file) and a classpath resource is only available as an
`InputStream`, `ModelLibrary#extractBundledArchive` copies the bundled resource to a
deleted-on-exit temp file before reading it — unlike the sibling modules, which read their (plain
JSON) bundled resources directly via `getResourceAsStream`.

## Testing

JUnit 5 + AssertJ.

- `ModelLibraryTest` — per-archive behaviour against `ModelLibrary` directly (no manager in the
  loop): bundled library read-only guards and category, add/remove/update round-trips, companion
  `.mtl` import/retrieval (`cube.obj`/`cube.mtl` matching pair, `lonely.obj` with none),
  unsupported-format rejection (`not-a-model.txt`), the best-effort writable-repair-on-open path,
  and a `ModelLibrary.forTesting(...)` seam (package-private, test-only) for exercising the
  read-only-**user**-library guard — genuinely making a file unwritable to its own owner is
  unreliable across platforms/CI (the owner can usually `chmod` it back), so this bypasses
  `openUser`'s repair to force the branch instead.
- `ModelLibraryManagerTest` — multi-library behaviour: open/create/close, `getLibraries()`
  contents and origins, active-library switching (including that `addModel` actually lands in the
  right archive), fallback when the active library is closed, and a **deliberate cross-library id
  collision** (`findByIdIsQualifiedPerLibrary`) — since minted ids are random, the same id is
  forced into two different archives via `RbxmlibArchive.addModel` directly, then both
  `findById(libraryId, modelId)` calls are asserted to resolve within their own library. Registry
  round-trip/restore/active-selection tests use a hand-rolled in-memory `FakeStore implements
  ModelLibraryRegistryStore` so they never touch real `Preferences`.
- `PreferencesModelLibraryRegistryStoreTest` — round-trip test against a real but throwaway
  `Preferences` node (`/org/rbxslicer/modellibraries`, removed in `@AfterEach`) — same discipline
  `rbxslicer-project`'s `PreferencesProjectRegistryStoreTest` and `rbxslicer-printer`'s
  `PreferencesRegisteredPrinterStoreTest` follow; never touch the real node from a test without
  cleanup.
- `RbxmlibArchiveTest` — exercises the ZIP container directly, including `create` (empty-archive
  creation, rejecting an existing path) — the seam most exposed to the `jdk.zipfs` JPMS risk above.
- `RbxModelJsonTest` locks the `manifest.json` field-name contract using a plain `ObjectMapper`
  (there is no standalone model-level codec class — models are never serialized as JSON outside
  the archive, so none is needed).

`src/test/resources`: `cube.stl` (ASCII STL), `cube.obj`+`cube.mtl` (matching pair), `lonely.obj`
(no companion), `not-a-model.txt` (unsupported format). If the bundled sample count changes
(re-running `SeedArchiveBuilder`), update the expected count in `ModelLibraryTest.loadsBundledSampleSet`.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module). One deliberate
deviation: `ModelLibraryRegistryStore` carries no `I` prefix, matching the sibling persistence-store
interfaces this pattern is cloned from (`ProjectRegistryStore`, `RegisteredPrinterStore`), which
don't use one either.
