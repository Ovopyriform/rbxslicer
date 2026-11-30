# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-model`.

## What This Is

Standalone 3D model library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Defines a ZIP-container `.rbxmlib`
archive format that holds a catalog of model files (mesh bytes stored opaquely — this module
never parses geometry) plus catalog metadata, and ships a bundled sample set in that same
format. Not part of the `openautomaker-parent` reactor. Inherits version/plugin management from
`rbxslicer-build` (a sibling module — see root CLAUDE.md) and still builds standalone from this
directory, Java 25.

`ModelLibraryManager` opens **multiple** user libraries at once (`ModelLibrary`, one per open
archive) alongside the always-present, read-only bundled libraries (the main sample set plus four
curated ones — see "Bundled Sample Models" below), tracks one user library as the
*active* (write-target) library, and persists the open set + active selection via
`java.util.prefs` so a relaunch reopens what the user had open. It also tracks a per-user set of
favourited models, persisted separately. See "Multiple Libraries", "Persistence", and "Favourites"
below.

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
persists the open library set + active selection, and `PreferencesModelFavouritesStore` persists
per-user favourites (see "Persistence" and "Favourites" below); a JDK platform module, so no new
Maven dependency, and both persistence types stayed in the existing (already `exports`/`opens`)
`org.rbxslicer.model` package specifically to avoid a second `exports`/`opens` pair. **`requires
io.avaje.inject;`** and `provides io.avaje.inject.spi.InjectExtension with
org.rbxslicer.model.ModelModule;` — `ModelLibraryManager` is **not** `@Singleton`; it is provided
by `ModelInjectFactory`, which has three `@Bean` methods: `ModelLibraryRegistryStore`
(`PreferencesModelLibraryRegistryStore`), `ModelFavouritesStore`
(`PreferencesModelFavouritesStore`), and `ModelLibraryManager` itself, which takes both stores as
method parameters plus a user-directory `Path` resolved from
`rbxslicer.userdir.models`/`rbxslicer.userdir`, defaulting to `~/.rbxslicer` — see "The Default
User Library" below and root CLAUDE.md's "RBXSlicer" section for the reactor-wide DI story. When adding a new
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
| `org.rbxslicer.model` | `RbxModel` (a model's catalog metadata), `RbxmlibManifest` (`manifest.json` — version + `libraryId` + `name`/`description` + all `RbxModel`s), `RbxmlibArchive` (reads/writes the `.rbxmlib` ZIP container), `ModelLibrary` (one open archive — models, mutators, writability, minted `libraryId`; bundled or one user library), `ModelEntry`/`ModelOrigin` (`BUNDLED`/`USER` — now a property of a *library*, not an individual model), `ModelLibraryManager` (owns the open set of `ModelLibrary`s, the active-library selection, per-user favourites, and persistence for both), `ModelLibraryRegistryStore`/`PreferencesModelLibraryRegistryStore`/`PersistedLibraryRef` (persist the open set + active selection), `ModelFavouritesStore`/`PreferencesModelFavouritesStore`/`FavouriteRef` (persist favourites — see "Favourites" below) |
| `org.rbxslicer.model.seed` | `SeedArchiveBuilder` — one-time tool that packs a directory of sample model files into a `.rbxmlib`; `BundledThumbnailWriter` — one-time tool that bakes rendered preview PNGs into every bundled archive. Their *output*, not the tools themselves, is what ships: see below |
| `org.rbxslicer.model.debug` | `ModelLibraryTestApp` — Swing debug harness with a library selector (open/new/close/make-active) driving a per-library models table with a favourites toggle column and a "show favourites only" filter, `mvn exec:exec` |

## The `.rbxmlib` Format

ZIP container. **One archive holds one library** (all of that library's models, not one archive
per model): `manifest.json` (an `RbxmlibManifest` — format version, the library's own `name`/
`description`, and every model's `RbxModel` catalog metadata) plus each model's bytes, stored
opaquely (no geometry parsing) at `models/<id>/<originalFileName>`, an `.obj`'s companion `.mtl`
alongside it if one was found at import, and a generated `models/<id>/thumbnail.png` preview image
if one has been saved (`ModelLibrary#saveThumbnail`), and for a STEP model a `models/<id>/preview.stl`
display mesh (`ModelLibrary#savePreview`/`openPreview`; no manifest field). Field names are a stable wire contract. See
`RBXMLIB_FORMAT.md` for the full field reference, the bundled sample set, and known limits.

## Multiple Libraries

`ModelLibraryManager` opens the bundled libraries (always, main library first, all read-only —
`getBundledLibraries()`) plus zero or more user `ModelLibrary`s. There is deliberately **no
merged cross-library view** — `getLibraries()` returns handles; a caller reads a library's models
by calling `getModels()`/`findById(modelId)` on the handle it wants, and merges itself if it wants
a combined listing. `ModelLibraryManager.findById(libraryId, modelId)` is the one qualified
resolver kept on the manager, for a caller holding two strings (e.g. a reference persisted
elsewhere) rather than a handle.

**Library identity is a minted `libraryId` stored in the manifest itself** (`ModelLibrary#getId()`),
not the archive's path — format version 2 (`RBXMLIB_FORMAT.md`). It survives both a relaunch and
the archive file being moved or renamed, which a path-derived id could not. `ModelLibrary#openUser`
resolves it via `RbxmlibArchive#ensureLibraryId`, backfilling one into a writable version-1 archive
that predates the field (bumping it to version 2); a **read-only** version-1 archive can't be
backfilled, so it falls back to its absolute, normalized path string instead, with a warning — that
fallback id does *not* survive a move. Two libraries with the same file name in different
directories always got distinct ids for free under the old path-based scheme; under this one that's
still true (independently minted ids), and `getDisplayName()` (the manifest's `name`, falling back
to the archive file's base name if unset — see `RBXMLIB_FORMAT.md`'s "Library-level vs. per-model
metadata") may still collide, which is a presentation concern, not an identity bug. Each bundled
library has no stable on-disk path of its own (extracted to a fresh temp file every run) so it uses
its own fixed id constant (`ModelLibrary.BUNDLED_ID` and its four `*_BUNDLED_ID` siblings — see
"Bundled Sample Models" below), never consulting the manifest's `libraryId` at all — see
`RBXMLIB_FORMAT.md`'s "The bundled set" for the full detail.

**A copied archive collides.** Copying a `.rbxmlib` file copies its `libraryId` too; opening both
copies in the same session is detected by `ModelLibraryManager#register` (an id collision against
an already-open library) and resolved by its private `reidentify` helper — re-minting a fresh id
for the writable newcomer (via `RbxmlibArchive#setLibraryId` + reopen) or falling back to its path
if it isn't writable — either way logged, since it's expected to be rare.

**One user library is *active*** — the target of `ModelLibraryManager#addModel`, switched via
`setActiveLibrary(libraryId)`. The first writable library opened in a session becomes active by
default if none is set yet; closing the active library falls back to another open writable user
library, or to none if none remains (`addModel` then throws `IllegalStateException`).
`setActiveLibrary` returns `false` (does not throw) for an unknown id, the bundled library, or a
read-only library — it's a "try to switch" operation a caller can use to enable/disable UI without
exception-driven control flow.

**`closeLibrary` un-registers a library — it does not delete the archive file.** For a user library
it also drops the entry from the persisted registry; unlike `rbxslicer-project`'s `ProjectManager`,
there is no separate close-vs-forget split — "the libraries the user chose to open" *is* what's
persisted, so closing one is the same act as forgetting it. `closeLibrary` also accepts a bundled
library id — see "Ejecting a Bundled Library" below — but `setActiveLibrary(ModelLibrary.BUNDLED_ID)`
still always returns `false`; a bundled library can never be made active, open or ejected.

**Ejecting a Bundled Library.** Each bundled library loads by default every launch, but
`closeLibrary(bundledId)` can eject one for the rest of the session *and* persist a
per-library "don't reopen this one" preference via the injected `ModelLibraryRegistryStore`
(`isBundledLibraryEnabled`/`setBundledLibraryEnabled` — a `Preferences` boolean per bundled id
under `PreferencesModelLibraryRegistryStore`'s child `bundledLibraries` node; no key means
enabled). `ModelLibrary.openAllBundled(Predicate<String>)` is the constructor-time filter
`ModelLibraryManager` calls with that preference so an ejected bundled library isn't even
extracted/opened on the next launch. There is no "re-enable" call on `ModelLibraryManager`
itself — flipping a bundled library back on is a preference change (`setBundledLibraryEnabled(id,
true)`) that takes effect on the next relaunch, not a live re-open. Ejecting the main bundled
library makes `getBundledLibrary()` return `null` for the rest of the session; `getBundledLibraries()`
reflects the reduced set immediately. This does not touch favourites (never archive- or
bundled-set-scoped) or the user-library registry/active selection.

**Writability is per-library, sampled at open.** `ModelLibrary` runs a best-effort repair
(`File#setWritable(true)`) on an existing-but-not-writable file when opened; if that fails, the
library still opens successfully, just with `isWritable() == false`, rather than failing outright
(a library on a read-only share or backup mount is still worth browsing). Every mutator on
`ModelLibrary` (`addModel`/`removeModel`/`updateMetadata`/`updateLibraryMetadata`) guards on `isWritable()` and throws
`IllegalStateException` if not — this single guard now covers both "this is the bundled library"
and "this user library turned out to be read-only", replacing the old scattered
`origin != ModelOrigin.USER` checks. The bundled archive's extracted temp file is additionally
marked read-only **on disk** (`ModelLibrary#extractBundledArchive`) as defense-in-depth on top of
that guard. Writability is not re-sampled except on `reload()` — if permissions change mid-session
the flag goes stale and a write fails naturally with `IOException` instead.

`ModelEntry` pairs a model with its owning library's `ModelOrigin` *and* writability
(`isMutable()`/`isDeletable()` are `true` only for a `USER`-origin model in a writable library) —
without the writability half, a read-only user library would misreport its models as editable.

## The Default User Library

`ModelLibraryManager` bootstraps a writable default library, "My Models"
(`ModelLibraryManager.DEFAULT_USER_LIBRARY_FILENAME`, `"My Models.rbxmlib"`), at
`<userDirectory>/My Models.rbxmlib` on construction — see `ensureDefaultUserLibrary()`. Without
it a fresh install would have only the read-only bundled libraries and nowhere for `addModel` to
target. The archive sits **directly under `~/.rbxslicer`**, a literal sibling of
`rbxslicer-material`'s `materials/` directory — not in a `models/` subdirectory — because
`ModelInjectFactory` resolves `rbxslicer.userdir` verbatim for this module (see its javadoc).

**Existence of the file is the only creation gate; the persisted registry decides whether it's
open.** On each launch: if the file is missing, it's created (via `createLibrary`, which stamps
the "My Models" library-level name) and registered exactly like any user-opened library — it
becomes the active library because it's the first writable library registered on a fresh
install. If the file already exists, nothing happens at that point; whether it's actually open
is then purely down to `restore()` and the registry, same as any other user library. Closing it
therefore keeps it closed across relaunches — there is no separate "re-enable the default
library" preference, unlike a bundled library's eject/re-enable pair. **Deleting the file
resurrects it on the next launch** (existence, not "was this ever created", is the check) — a
deliberate, accepted tradeoff, not a bug.

`userDirectory == null` (the two-arg constructor, or `ModelInjectFactory` resolving
`rbxslicer.userdir.models`/`rbxslicer.userdir` to the literal `"none"`) disables the bootstrap
entirely — every existing test using `new ModelLibraryManager(store, favouritesStore)` gets this,
matching the `MaterialLibraryManager(null)`-style convention.

## Persistence

`ModelLibraryManager`'s constructor takes a `ModelLibraryRegistryStore` and a
`ModelFavouritesStore`, independently: either (or both) may be `null` to disable that half of
persistence — matching the `MaterialLibraryManager(null)`-style convention elsewhere in this
reactor. `PreferencesModelLibraryRegistryStore` is the real implementation of the first, following
the same `java.util.prefs`-backed, schema-versioned pattern as three existing copies in this
reactor (`rbxslicer-project`'s `PreferencesProjectRegistryStore`, `rbxslicer-printer`'s
`PreferencesRegisteredPrinterStore`/`PreferencesRegisteredServerStore`): node
`/org/rbxslicer/modellibraries`, one `PersistedLibraryRef` (path + cached display name + cached
`libraryId`) per open library under a child `entries` node keyed by index — not a single JSON
blob — to stay under `Preferences#MAX_VALUE_LENGTH` (8192 chars). The store never throws: a corrupt
entry is skipped with a warning, a `BackingStoreException` is warned and the read/write degrades
gracefully. `PersistedLibraryRef`'s `libraryId` is nullable (an entry saved before format version 2
has none) and exists so `restore()` can prune favourites for a library it's dropping without
needing to reopen the (now-missing) archive to learn its id — see "Favourites" below. The same
store also carries each bundled library's enabled/ejected preference under a separate child
`bundledLibraries` node — see "Ejecting a Bundled Library" above.

**The active library is a separate scalar key (`activeLibraryId`)** on the parent node — not a
flag on `PersistedLibraryRef` — so a corrupt registry can't claim two (or zero) active libraries
independently of the open set. (Schema 1 stored this as `activeLibraryPath`; schema 2's `migrate()`
drops that stale key rather than translating it, since the active selection is recomputed from
fresh state on the next `restore()` regardless.)

**Restore drops a persisted library whose file has been deleted or moved**, warning per entry and
re-saving the registry once at the end so the dead row doesn't get re-warned on every future
launch — mirroring `org.rbxslicer.project.manager.ProjectManager#restore()`'s missing-file
pruning. If the persisted active library is itself missing (or turns out read-only), the manager
falls back to the first remaining writable user library.

## Favourites

A per-user set of favourited models — `ModelLibraryManager#isFavourite`/`setFavourite`/
`getFavourites`/`getFavouriteModels`, backed by `Set<FavouriteRef>`. A `FavouriteRef` is a
qualified `(libraryId, modelId)` pair, since model ids are only library-unique (see
`RBXMLIB_FORMAT.md`'s "Identity is per-library, not global") — unlike its sibling persisted-ref
DTOs in this reactor, it implements `equals`/`hashCode`, since favourites are set-valued and
de-duplication is the point. `setFavourite(..., true)` refuses to favourite a model that doesn't
resolve via `findById` rather than storing a dead reference; unfavouriting never validates.

Favourites are **not** archive content — they live entirely in `java.util.prefs`
(`PreferencesModelFavouritesStore`, node `/org/rbxslicer/modelfavourites`), the same
schema-versioned, index-keyed-entries pattern as the registry store above. A favourite is **kept**
across `closeLibrary` + reopen (closing a library doesn't touch it), but **pruned** at `restore()`
if the library it belongs to is being dropped because its file is gone — using the dropped
`PersistedLibraryRef`'s cached `libraryId` to match, then re-saving the favourites set once so the
pruned entries aren't re-warned on every future launch.

## Bundled Sample Models

`src/main/resources/models/models.rbxmlib` is the bundled sample set (8 models as of writing —
2 tiny synthetic fixtures (`cube`/`bicube`, the latter a test fixture from
`openautomaker-project`'s importer tests) plus 6 real sample parts copied from
`openautomaker-test-environment`'s model set: `rbx_robot`, `RBX_ROBOT_MM`, `rbx_espresso`,
`rbx_spiral_cup_branded`, `rbx_vase`, `test_100sq` — see `ModelLibraryTest.loadsBundledSampleSet`),
tagged with `ModelLibraryManager.BUNDLED_CATEGORY` (`"Sample"`) so a consumer can distinguish
shipped samples from user models. **This file is committed to source control** — it is not
regenerated at build or run time. Because it's a single archive (not per-file classpath
resources), there is no `index.json` file-listing trick here unlike the sibling modules — the
archive's own `manifest.json` is the index. Regenerate via `SeedArchiveBuilder.main(sourceDir,
outputPath)` and commit the result if the seed set changes; bundled models' `dateAdded` is a
build-time stamp with no meaning as a user action. **Every bundled model (all five archives) carries
a baked-in `models/<id>/thumbnail.png`**, which a read-only library can't gain at runtime:
`rbxslicer-ui`'s `ui/scripts/render-bundled-thumbnails.mjs` renders each through the real
`<model-preview>` (headless Chromium — the model dialog's own initial render), then
`seed.BundledThumbnailWriter.main(archiveDir, pngDir)` writes them in via
`RbxmlibArchive.writeThumbnail` and fails loud on a model with no PNG or a PNG with no model.
`SeedArchiveBuilder.build` starts from an empty archive, so **rebuilding an archive drops its
thumbnails** — re-run both tools afterwards (`ModelLibraryTest.everyBundledModelHasAPreviewImage`
catches a miss). `pyramid.obj` (a tiny synthetic fixture) was
dropped from this archive as unneeded filler; it is not shipped anywhere.

**Four more curated `.rbxmlib` archives ship alongside it** — `sunglasses.rbxmlib`,
`packing-clips.rbxmlib`, `money-box.rbxmlib`, `cookie-cutter.rbxmlib`, each grouping a related set
of real sample parts (also copied from `openautomaker-test-environment`'s model set) that used to
live in the single bundled archive, each with its own library-level `name`/`description` and a
per-model `description` (rather than the generic `"Bundled sample model."` string). These **are**
wired in alongside the main bundled archive: an internal `ModelLibrary.BUNDLED_SPECS` list names
all five (resource, fixed id, fallback display name), `ModelLibrary#openAllBundled(Predicate<String>)`
extracts and opens every spec the predicate accepts (main library first), and `ModelLibraryManager`
opens that filtered list at construction (`bundledLibraries`, `getBundledLibraries()`) instead of
the single `bundled` field it used to have — `getBundledLibrary()` still returns just the main one
for callers that only care about that (or `null` if it's been ejected — see "Ejecting a Bundled
Library" above). Each has its own fixed `*_BUNDLED_ID` constant on `ModelLibrary`
(`SUNGLASSES_BUNDLED_ID`/`PACKING_CLIPS_BUNDLED_ID`/`MONEY_BOX_BUNDLED_ID`/
`COOKIE_CUTTER_BUNDLED_ID`), all read-only and un-writable/un-activatable exactly like the main
bundled library (`ModelLibraryManager#setActiveLibrary` rejects any id in `getBundledLibraries()`),
but — like the main one — closeable/ejectable via `ModelLibraryManager#closeLibrary`. See
`RBXMLIB_FORMAT.md`'s "The bundled set" and "The curated sample sets" for the full per-archive
model listing.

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
  a `ModelLibrary.forTesting(...)` seam (package-private, test-only) for exercising the
  read-only-**user**-library guard — genuinely making a file unwritable to its own owner is
  unreliable across platforms/CI (the owner can usually `chmod` it back), so this bypasses
  `openUser`'s repair to force the branch instead — and the `libraryId` backfill/fallback paths
  (`openUserOnAnArchiveWithNoLibraryIdBackfillsOne`, `idSurvivesTheArchiveBeingMoved`,
  `forTestingOnAReadOnlyArchiveWithNoLibraryIdFallsBackToPathId`).
- `ModelLibraryManagerTest` — multi-library behaviour: open/create/close, `getLibraries()`
  contents and origins, active-library switching (including that `addModel` actually lands in the
  right archive), fallback when the active library is closed, a **deliberate cross-library id
  collision** (`findByIdIsQualifiedPerLibrary`) — since minted ids are random, the same id is
  forced into two different archives via `RbxmlibArchive.addModel` directly, then both
  `findById(libraryId, modelId)` calls are asserted to resolve within their own library — plus id
  stability across a move-then-relaunch (`idSurvivesTheArchiveBeingMovedAcrossARelaunch`) and the
  re-mint-on-copy collision path (`openingACopiedArchiveReMintsAFreshIdOnCollision`). Registry
  round-trip/restore/active-selection tests use a hand-rolled in-memory `FakeStore implements
  ModelLibraryRegistryStore` so they never touch real `Preferences`; favourite set/unset/round-trip,
  kept-across-close-and-reopen, and pruned-when-its-library-is-dropped-at-restore tests use the
  equivalent `FakeFavouritesStore implements ModelFavouritesStore`.
- `PreferencesModelLibraryRegistryStoreTest` — round-trip test against a real but throwaway
  `Preferences` node (`/org/rbxslicer/modellibraries`, removed in `@AfterEach`) — same discipline
  `rbxslicer-project`'s `PreferencesProjectRegistryStoreTest` and `rbxslicer-printer`'s
  `PreferencesRegisteredPrinterStoreTest` follow; never touch the real node from a test without
  cleanup.
- `PreferencesModelFavouritesStoreTest` — the same round-trip discipline against
  `/org/rbxslicer/modelfavourites`.
- `RbxmlibArchiveTest` — exercises the ZIP container directly, including `create` (empty-archive
  creation, rejecting an existing path) — the seam most exposed to the `jdk.zipfs` JPMS risk above —
  plus `libraryId` minting/preservation across `addModel`/`removeModel`/`updateModel`/
  `updateLibraryMetadata`, and `ensureLibraryId`/`setLibraryId` (backfill, idempotency,
  unconditional overwrite).
- `RbxModelJsonTest` locks the `manifest.json` field-name contract (including `libraryId`) using a
  plain `ObjectMapper` (there is no standalone model-level codec class — models are never
  serialized as JSON outside the archive, so none is needed), and pins
  `RbxmlibManifest#withModels`' carry-every-other-field-over contract.

`src/test/resources`: `cube.stl` (ASCII STL), `cube.obj`+`cube.mtl` (matching pair; STEP cases write a header-only file in the test itself, as the library never parses geometry), `lonely.obj`
(no companion), `not-a-model.txt` (unsupported format). If the bundled sample count changes
(re-running `SeedArchiveBuilder`), update the expected count in `ModelLibraryTest.loadsBundledSampleSet`.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module). One deliberate
deviation: `ModelLibraryRegistryStore` carries no `I` prefix, matching the sibling persistence-store
interfaces this pattern is cloned from (`ProjectRegistryStore`, `RegisteredPrinterStore`), which
don't use one either.

## Reference Docs

- `RBXMLIB_FORMAT.md` — the `.rbxmlib` format spec: field reference, library-level vs. per-model
  metadata, companion-file/thumbnail handling, the bundled sample set, and known limits.
