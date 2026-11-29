# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-project`.

## What This Is

Standalone project-file library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Defines the ZIP-container
`.rbxproj` project file format — project identity, printer/profile references, this project's own
print profiles, print-bed placements (a nested model/group tree), a model manifest for
content-hash deduplication, and one cached GCode slice per project. Not part of the
`openautomaker-parent` reactor. Inherits version/plugin management from `rbxslicer-build` (a
sibling module — see root CLAUDE.md) and still builds standalone from this directory, Java 25.

Depends on `rbxslicer-printer` (for `RegisteredPrinter`) — added for
`org.rbxslicer.project.manager.ProjectManager`, which scopes every project to the registered
printer it was created/opened against, per the
product brief's rule: "Each printer has its own projects list. Opening a project always happens
in the context of a specific printer. Projects can't float free." (`rbxslicer-ui/mockup/CLAUDE.md`).

Also depends on `rbxslicer-printprofile` (for `RbxPrintProfile`/`RbxPrintProfileCodec`/
`ProfileResolver`/`PrintProfileLibraryManager`/`ProfileValidator` — a project's own print profiles
are stored and resolved using the library's own types, not a duplicated shape) and
`rbxslicer-material` (for `MaterialType` — `IProject.getRecommendedMaterials()`, already reachable
transitively via `rbxslicer-printer` but declared directly since the use is direct). The
`rbxslicer-printprofile` dependency transitively pulls in `rbxslicer-postprocessor` at the Maven
level, but `module-info.java` deliberately does **not** require it — see "JPMS status" below.
These, plus `rbxslicer-printer`, are the only cross-`rbxslicer-*`-module dependencies in this
library beyond the JDK/Jackson/log4j baseline every sibling module has.

Ported from `openautomaker-project`'s `org.openautomaker.project.rbxproj` /
`org.openautomaker.project.rbxproj.data` / `org.openautomaker.project.api` packages. Originally
the wire format (JSON field names, archive layout) was carried over unchanged from that port —
**that is no longer true.** The format is now on version 2, redesigned to let a project carry its
own print profiles (deltas from a head's base profile, the same mechanism `draft`/`normal`/`fine`
use) and to fix several defects the v1 port inherited unexamined — see `RBXPROJ_FORMAT.md` for the
full spec and rationale. In brief: the legacy `PrintSettingsData` (11 flat scalars in the Robox
settings vocabulary) is gone, replaced by real `RbxPrintProfile` documents in `profiles/`;
`placements.json` is a nested tree instead of a flat `modelId`-keyed map; a project holds one
cached slice, not one per printer type; and `gcode/settings.json` records enough (a geometry hash,
plus printer/head/profile/material identity) to make staleness actually detectable, which the v1
shape claimed to support but couldn't (no `equals()` anywhere in the chain). No `.rbxproj` file
has ever existed at version 1 — no `IProjectFactory` implementation had been written yet, so
nothing could have written one — so this was a clean redesign, not a migration.

**One entry per file.** A `.rbxproj` is on at most one printer's list (`findProject` matches by
file, not path spelling); registering/saving it for a printer removes any other printer's entry,
and `restore` drops persisted duplicates (keeping the active one). `rbxslicer-ui` switches to the
owning printer instead of moving a file that a tracked printer already lists.

**Open vs. active.** `ProjectManager` distinguishes a project that's merely *open* — a registered
`ProjectSummary`, metadata only, no archive load — from a printer's one *active* project, the one
currently *shown* (`getActiveSession`/`getActiveProjectSummary`). Every open project that has been
touched has a `ProjectSession`: its loaded `IProject` plus the **one thread all work on it runs on**
(`call`/`run`/`callEdit`/`runEdit`/`submit`/`execute`), so a busy or slicing project never delays
another. The archive loads lazily as the session's first task, and a loaded project **stays live**
until it is closed (`closeProject`), forgotten (`forgetProject`) or its printer is released
(`releasePrinter`, called by the caller — `ProjectManager` itself never observes the printer set);
making another project active (`setActiveProject`, two overloads: by `ProjectSummary`, which loads
via `IProjectReader#read` and throws if the archive won't load; by an already-live
`ProjectSession`, e.g. one just returned by `createProject`) only repoints the selection. A
`ProjectSummary` carries a stable per-run `id` (a path can't be one — a new project has none)
that survives every re-save; `ProjectSession` is looked up by it (`getSession`). Closing or
forgetting the active project activates the *next* entry in that printer's list (registry order,
via the private `successorOf`/`activate` helpers) — never falls back to an earlier one, and leaves
the printer with no active project if the closed one was last or fails to load. `PersistedProjectRef.active`
marks which ref was active when last persisted; `restore()` eagerly reloads it (a failed load just
logs and leaves that printer with no active project, rather than throwing from the constructor).
`ProjectSession` also holds a project's slice state (`beginSlice`/`endSlice`/`cancelSlice`): while
a slice runs, `callEdit`/`runEdit` reject at *submit* time with `IllegalStateException`.
**Threading:** `ProjectManager`'s registry (project list, session map, active selection) is guarded
by its monitor, which is never held across archive I/O or a wait on a session; everything that touches an
`IProject` goes through its session. `ArchiveLocks` (package-private) wraps every `FileSystems.newFileSystem`
on a `.rbxproj` in a per-file read/write lock, so a slice worker rewriting an archive and the
project's thread reading it can't have two ZIP file systems open at once; `RbxprojReader#readGcode`
extracts to a unique temp name per call. `rbxslicer-ui`'s `ProjectCoordinator` is the sole consumer
translating this into `CMD_SET_ACTIVE_PROJECT`/the `projects[].active` wire field — see its own class Javadoc.

This module owns the concrete `IProject`/`IProjectModel`/`IProjectFactory` implementation —
`RbxProject`/`RbxProjectModel`/`RbxProjectFactory` (package `org.rbxslicer.project`, alongside
`RbxprojReader`/`RbxprojWriter`). `RbxprojReader` rebuilds every placement's model node directly
via `IProjectFactory.createModel` — no format-specific parsing, no `IModelLoader` seam (removed;
see below). A `RbxProjectModel` rebuilt from an archive carries `sourcePath == null`; a consumer
that needs the model's actual bytes (e.g. `rbxslicer-mesh`'s geometry parser) calls
`IProjectModel#openContent()`, which resolves against the owning project's `.rbxproj` — this
module is the only place that ever opens the archive's ZIP filesystem.
`RbxprojWriter#write` records each leaf's stored `rbxprojEntryPath`/`rbxprojContentHash` back onto it (as the incremental `addModel` always did), so a model added from a since-deleted temp file — e.g. a library model copied out to import it — still resolves through `openContent()` once the project has saved.

**A leaf may keep the file it was derived from.** `IProjectModel#getOriginal`/`setOriginal`
(`api.ModelOriginal`: source path or archive entry, hash, part index, `WHOLE_FILE`) and
`openOriginal()` — a STEP import stores each solid's tessellation as the leaf's STL content and the
STEP file as its original. `RbxprojWriter` stores originals in `models/` with the same hash dedup,
writes `originalFile`/`originalPart` on the placement, and `removeModel` keeps (and counts) an
original still referenced; `RbxprojReader` restores it. Not part of `GeometryHasher`.
`ModelOriginalRoundTripTest` covers it.

Two things were deliberately dropped in the original port and remain dropped:

- **Mesh importers were not ported.** `StlImporter`/`ObjImporter`/`SvgImporter`/`RawMeshData`/
  `MeshImporter` stay behind in `openautomaker-project` — rbxslicer handles model display
  differently (see `rbxslicer-model`'s opaque-bytes `.rbxmlib` library, and `rbxslicer-mesh`'s
  `ProjectMeshLoader`, which parses geometry against this module's `IProjectModel#openContent()`
  rather than reading the archive itself). The original port's `IModelLoader` seam (a
  per-model-format loader `RbxprojReader` would delegate to) has since been **removed outright** —
  `RbxprojReader` no longer needs a per-format seam at all, since it never parses model content,
  only rebuilds nodes and records where their bytes live.
- **DI was stripped from the original port, then added back via avaje-inject, not Guice.** The
  source module's `RbxprojReader`/`RbxprojWriter` carried `@Inject`/`@Singleton` (Guice); those
  were stripped during the initial port since no `rbxslicer-*` module had any DI framework wired
  in yet. That's since changed reactor-wide (see root CLAUDE.md's "Key Technology") — avaje-inject
  now wires this module too: `RbxProjectFactory` and `RbxprojWriter` carry `@Singleton`
  (`RbxprojWriter`'s `@Inject` picks its `PrintProfileLibraryManager` constructor over its no-arg
  overload); `ProjectManager` carries `@Singleton`; `PreferencesProjectRegistryStore` and
  `RbxprojReader` (its `Path tempDirectory` resolved from `rbxslicer.tempdir`, defaulting to
  `<java.io.tmpdir>/rbxslicer`) are wired via `@Bean` methods on `ProjectInjectFactory`
  (`org.rbxslicer.project.manager`). There is still no `guice` or `jakarta.annotation-api`
  dependency in this module's `pom.xml` — `jakarta.inject`'s annotations arrive transitively via
  `io.avaje:avaje-inject`.
- **No `TempPathPreference`.** The source `RbxprojReader.readGcode()` took an
  `openautomaker-environment` preference to resolve a temp directory. This module cannot depend
  on `openautomaker-environment` (separate reactor, no version alignment intended per root
  CLAUDE.md). `RbxprojReader`'s constructor instead takes a plain `java.nio.file.Path` for the
  temp/output directory — the caller resolves it however it likes.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.project`) is
committed and live — the real Maven build compiles under it. Exports `org.rbxslicer.project`,
`org.rbxslicer.project.api`, `org.rbxslicer.project.data`, `org.rbxslicer.project.manager`.
`opens org.rbxslicer.project.data` and `opens org.rbxslicer.project.manager` to
`com.fasterxml.jackson.databind` for `@JsonCreator`-based deserialization. **`requires
jdk.zipfs`** — same real risk as `rbxslicer-model` (see its CLAUDE.md): the NIO ZIP FileSystem
provider `RbxprojReader`/`RbxprojWriter` depend on (`FileSystems.newFileSystem(Path, ...)`)
lives in the JDK platform module `jdk.zipfs`, not `java.base`. Without this `requires`, opening
a `.rbxproj` throws `ProviderNotFoundException` under JPMS — the classpath/unnamed-module case
gets it for free, masking the problem in ad-hoc runs; a real `mvn -o test` is what actually
proves this works. Also `requires java.prefs` (`PreferencesProjectRegistryStore`); `requires
transitive org.rbxslicer.printer` (`RegisteredPrinter` appears in `ProjectManager`'s public API, so
downstream consumers need readability to it too — same reasoning `rbxslicer-printer` itself uses
for its own `requires transitive org.rbxslicer.printhead`); `requires transitive
org.rbxslicer.printprofile` (`RbxPrintProfile` appears in `IProject`'s public API — same reasoning
again); `requires org.rbxslicer.material` (`MaterialType` is used directly in `IProject`'s public
API too, but declared non-transitive since consumers already reach it via
`requires transitive org.rbxslicer.printer` → `org.rbxslicer.material`, and a second transitive
path would be redundant). **Deliberately does not `requires org.rbxslicer.postprocessor`** even
though `rbxslicer-printprofile` depends on it (non-transitively) at the Maven level — this
module's own validation code (`ProfileValidator`, called from `RbxprojWriter`) lives in
`rbxslicer-printprofile` and is written specifically to not need postprocessor types, so nothing
here needs readability to that module. When adding a new package or a dependency on a JDK/
third-party module, update this file and verify with a real `mvn -o compile` — IDE diagnostics
can disagree with the actual build.

## Build Commands

```bash
cd rbxslicer-project
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
```

No debug app exists for this module (unlike the sibling library modules) — not requested when
this module was created.

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.project` | `RbxprojFile` (format constants, `profileEntry(id)`, `requireSupportedVersion(int)`), `RbxprojReader` (also implements `readMetadata`, `readGeometryHash`, `readGcodeProfile`, `readModelContent` — the latter three are the sole zipfs read path for `GeometryHasher`, the resolved profile of the cached slice, and one stored model's raw bytes respectively, so nothing outside this class ever opens the archive to get them; a package-private no-arg constructor serves these factory/temp-dir-free reads, with `read()`/`readGcode()` throwing `IllegalStateException` if called on that form), `RbxprojWriter` (`write`/`updateGcode` plus incremental `addModel`/`removeModel` — the latter dedup-aware; an overloaded constructor takes a `PrintProfileLibraryManager` to validate project profiles on `write`, see `RBXPROJ_FORMAT.md`; implements `IProjectWriter`), `GeometryHasher` (folds the placement tree + model content hashes into a gcode-staleness digest), `ProjectProfileCatalog` (unified bundled/user/project profile selection list, and end-to-end `selectedProfile` resolution — `resolveSelected` applies the project's `settingOverrides` as a third layer, `resolveSelectedIgnoringOverrides` stops at the profile), `ProfileDigest` (content digest of a resolved profile, recorded in `gcode/settings.json` so an edited profile or changed override reads as stale), `RbxProject`/`RbxProjectModel`/`RbxProjectFactory` (the concrete `IProject`/`IProjectModel`/`IProjectFactory` implementation — see above; `RbxProjectModel#openContent()` no longer opens the archive itself, it delegates to `RbxprojReader#readModelContent`) |
| `org.rbxslicer.project.data` | Jackson data classes serialized into the archive: `ProjectMetadata`, `ProfileRef`, `PlacementsData`, `PlacementNode` (sealed — `ModelPlacementNode`/`GroupPlacementNode`; a group's optional `origin`, `GroupOrigin` SPLIT/USER, is written only for USER and read as SPLIT when absent, and its optional `locked` (`IProjectModel#isLocked`/`setLocked`, USER groups only, written only when true) makes Arrange treat the group as one block — `IProjectModel#getGroupOrigin`, `IProjectFactory#createGroup(children, transform, origin)`, the two-argument form defaulting to SPLIT), `ModelTransformData`, `ModelsManifest`, `ModelFileEntry`, `GcodeSettingsData` (a record — `equals`/`hashCode`/`isStaleAgainst` for staleness comparison), `GcodeMaterialRecord`, `EngineInfo` |
| `org.rbxslicer.project.api` | `IProject`, `IProjectModel`, `IProjectFactory`, `IProjectReader`, `IProjectWriter` — interfaces that decouple the reader/writer from any concrete scene/project representation; `RbxProject`/`RbxProjectModel`/`RbxProjectFactory`/`RbxprojReader`/`RbxprojWriter` (in `org.rbxslicer.project`, above) is this module's own implementation. `IProjectModel` also carries `openContent()` — the sanctioned way a consumer reaches a leaf's bytes without touching the archive. `IModelLoader` was removed (see "What This Is" above). `IProjectSettings` was removed — settings are plain data with no alternative representation to abstract over, so its fields moved directly onto `IProject`. `IProjectWriter` mirrors `IProjectReader` on the write side so `ProjectManager` depends on neither concrete class. |
| `org.rbxslicer.project.manager` | `ProjectManager` — scopes projects to a `RegisteredPrinter` (create/open/save/close, plus `registerExistingProject` for metadata-only listing without a model-loading pipeline), and tracks each printer's one shown (active) project on top of that registry — see "Open vs. active" above. `ProjectSession` — one open project's loaded `IProject`, its dedicated thread, and its slice state. `ProjectSummary` (lightweight listing entry), `ProjectRegistryStore` / `PreferencesProjectRegistryStore` / `PersistedProjectRef` (now carrying an `active` flag) persist the per-printer project registry — and which entry was active — across restarts, same `Preferences`-backed, index-chunked pattern as `rbxslicer-printer`'s `RegisteredPrinterStore`. |

## The `.rbxproj` Format

See `RBXPROJ_FORMAT.md` in this directory for the full wire-format spec (archive layout, JSON
schemas, field tables). Summary: a ZIP archive containing `project.json` (identity, printer,
selected-profile reference, recommended materials), `profiles/*.rbxprintprofile` (this project's
own print profiles), `placements.json` (a nested tree of model/group bed placements),
`models/manifest.json` + `models/<uuid>-<name>.<ext>` (deduplicated by SHA-256 content hash), and
`gcode/{output.gcode,settings.json,profile.rbxprintprofile}` for the project's one cached slice.

`ModelTransformData`'s axis/rotation fields (`x`/`y`/`z`, `rotationTurn`/`rotationLean`/
`rotationTwist`) follow `rbxslicer/COORDINATES.md`'s coordinate system — right-handed,
`Z`-up — see that doc for the single authoritative statement.

## Testing

JUnit 5 + Mockito + AssertJ:
- `RbxProjFileTest` — format constants, `profileEntry` validation, `requireSupportedVersion` guard branches.
- `RbxProjWriterReaderTest` — Mockito-based round-trip tests (archive structure, metadata,
  model storage/dedup, manifest, GCode write/read, nested groups, project profile round-trip,
  `selectedProfile` referential-integrity hard/soft cases, version-guard rejection). Constructs
  `RbxprojReader` with the test's `@TempDir Path` directly (no `TempPathPreference` mock, per the
  DI change noted above).
- `RbxprojWriterValidationTest` — write-time `ProfileValidator` integration against a real
  `PrintProfileLibraryManager(null)` (bundled defaults only): rejects a project profile missing a
  required key, accepts a valid one, and confirms validation is skipped both when the writer has
  no library and when a profile names an unknown head type.
- `RbxProjectRoundTripTest` — the first `.rbxproj` write/read round trip against this module's own
  concrete implementation (no mocks): models, a nested group, content-hash dedup, and a loaded
  leaf's `openContent()` resolving against the archive (its `sourcePath` is always `null`).
- `RbxProjectModelContentTest` — `openContent()`'s three resolution paths: a still-accessible
  source file, an archive entry on a model loaded via a real project round trip, and the
  `IOException` when neither is reachable. Also the regression proof that routing the archive
  branch through `RbxprojReader#readModelContent` preserved all three cases.
- `RbxProjWriterReaderTest` additionally covers `readGeometryHash` (matches `GeometryHasher.hash`
  over the same stored placements/manifest; empty for an unreadable archive), `readGcodeProfile`
  (round-trips the profile `updateGcode` stored; empty when no slice is cached), and
  `readModelContent` (a stored model's bytes; empty for an unknown entry).
- `GeometryHasherTest` — a pinned fixture hash (regenerate only on a deliberate canonicalisation
  change — see the test's own comment), stability across sibling reordering (root level and within
  a group), and sensitivity to transform/extruder/content-hash/headType changes while ignoring
  `modelName`.
- `ProjectProfileCatalogTest` — `forHead` origin flagging (`DEFAULT`/`PROJECT`, base excluded,
  wrong-head-type profiles excluded) and `resolveSelected`'s three paths (base, library quality,
  project delta) against a real bundled `PrintProfileLibraryManager`.
- `data/GcodeSettingsDataTest` — Jackson round-trip serialization and `isStaleAgainst` semantics, including a changed `profileDigest` under the same profile id and a pre-digest cache always reading stale. `ProfileDigestTest` — content-only, order-independent.
- `settingOverrides` — round-trip in `RbxProjectRoundTripTest`, write-time validation in `RbxprojWriterValidationTest`, three-layer resolution in `ProjectProfileCatalogTest`.
- `manager/ProjectManagerTest` — Mockito-based tests of `ProjectManager`'s printer-scoping,
  create/open/save/forget lifecycle, `restore()`'s missing-file pruning, and the active-project
  behaviour: `setActiveProject` loading via the reader and leaving the previous active project
  live (loaded, not re-read, not closed — an unreadable archive throws and leaves the previous one
  in place); `closeProject`/`forgetProject` closing the session and activating the successor entry,
  or leaving no active project when the closed one was last; `releasePrinter` closing only that
  printer's sessions; re-registering an open file keeping its id and session; `restore()` eagerly
  loading a ref marked active (and tolerating one that fails to load).
- `manager/ProjectSessionTest` — one thread per project, in submission order; a busy project not
  delaying another; edits refused at submit time while slicing (reads still run); per-project slice
  and cancel flags; lazy single load on the session thread; reentrant calls not deadlocking; `close`
  draining queued tasks.
- `ArchiveLocksTest` — concurrent `RbxprojWriter.write`s and `RbxprojReader.read`s of one archive
  never fail or see a torn archive; `readGcode`'s extracted file is unique per call.
- `manager/PreferencesProjectRegistryStoreTest` — round-trip test (including `active`) against a
  real but throwaway `Preferences` node (`/org/rbxslicer/projects`, removed in `@AfterEach`) — same
  discipline `rbxslicer-printer/.../PreferencesRegisteredPrinterStoreTest` follows; never touch the
  real node from a test without cleanup.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).
