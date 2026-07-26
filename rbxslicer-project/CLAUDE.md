# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-project`.

## What This Is

Standalone project-file library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Defines the ZIP-container
`.rbxproj` project file format — project metadata, print settings, print-bed placements
(transforms + groups), a model manifest for content-hash deduplication, and per-printer-type
cached GCode. Not part of the `openautomaker-parent` reactor. Inherits version/plugin
management from `rbxslicer-parent` (a sibling module — see root CLAUDE.md) and still builds
standalone from this directory, Java 25.

Depends on `rbxslicer-printer` (for `RegisteredPrinter`) and `javafx-base` (for
`ObservableList`/`FilteredList`) — added for `org.rbxslicer.project.manager.ProjectManager`,
which scopes every project to the registered printer it was created/opened against, per the
product brief's rule: "Each printer has its own projects list. Opening a project always happens
in the context of a specific printer. Projects can't float free." (`rbxslicer-ui/mockup/CLAUDE.md`).
This is the only cross-`rbxslicer-*`-module dependency in this library beyond the JDK/Jackson/log4j
baseline every sibling module has.

Ported from `openautomaker-project`'s `org.openautomaker.project.rbxproj` /
`org.openautomaker.project.rbxproj.data` / `org.openautomaker.project.api` packages. The wire
format (JSON field names, archive layout) is unchanged — only the Java package moved and two
things were deliberately dropped:

- **Mesh importers were not ported.** `StlImporter`/`ObjImporter`/`SvgImporter`/`RawMeshData`/
  `MeshImporter` stay behind in `openautomaker-project` — rbxslicer handles model display
  differently (see `rbxslicer-model`'s opaque-bytes `.rbxmlib` library). `IModelLoader` (the
  interface `RbxprojReader` uses to turn an archived model file into an `IProjectModel`) *is*
  ported — it's the seam, not an importer — but **no implementation of it exists in this
  module or anywhere in rbxslicer yet**. `RbxprojReader.read()` is fully functional but will
  skip every model placement (logging a warning) until a consumer registers a loader.
- **No DI framework.** The source module's `RbxprojReader`/`RbxprojWriter` carry
  `@Inject`/`@Singleton` (Guice). No `rbxslicer-*` module uses Guice or `jakarta.inject` —
  they use plain constructor injection, wired up manually by whatever assembles them. Stripped
  here too; there is no `guice` or `jakarta.annotation-api` dependency in this module's `pom.xml`.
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
proves this works. Also `requires java.prefs` (`PreferencesProjectRegistryStore`), `requires
javafx.base` (`ObservableList`/`FilteredList` in `ProjectManager`), and `requires transitive
org.rbxslicer.printer` (`RegisteredPrinter` appears in `ProjectManager`'s public API, so
downstream consumers need readability to it too — same reasoning `rbxslicer-printer` itself uses
for its own `requires transitive org.rbxslicer.printhead`). When adding a new package or a
dependency on a JDK/third-party module, update this file and verify with a real `mvn -o compile`
— IDE diagnostics can disagree with the actual build.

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
| `org.rbxslicer.project` | `RbxprojFile` (format constants + path helpers), `RbxprojReader` (also implements `readMetadata` — a `project.json`-only peek that needs neither `IProjectFactory` nor `IModelLoader`), `RbxprojWriter` (`write`/`updateGcode` plus incremental `addModel`/`removeModel` — the latter dedup-aware, see `RBXPROJ_FORMAT.md`) |
| `org.rbxslicer.project.data` | Jackson data classes serialized into the archive: `ProjectMetadata`, `PrintSettingsData`, `PlacementsData`, `ModelPlacement`, `ModelTransformData`, `ModelsManifest`, `ModelFileEntry`, `GcodeSettingsData` |
| `org.rbxslicer.project.api` | `IProject`, `IProjectModel`, `IProjectSettings`, `IProjectFactory`, `IProjectReader`, `IModelLoader` — interfaces that decouple the reader/writer from any concrete scene/project representation. No implementations exist yet; a future rbxslicer consumer (probably in `rbxslicer-ui` or a new scene-graph module) implements them. |
| `org.rbxslicer.project.manager` | `ProjectManager` — scopes projects to a `RegisteredPrinter` (create/open/save/close, plus `registerExistingProject` for metadata-only listing without a model-loading pipeline). `ProjectSummary` (lightweight listing entry), `ProjectRegistryStore` / `PreferencesProjectRegistryStore` / `PersistedProjectRef` persist the per-printer project registry across restarts — same `Preferences`-backed, index-chunked pattern as `rbxslicer-printer`'s `RegisteredPrinterStore`. Built entirely against `IProjectFactory`/`IProjectReader`, so it compiles and is logically complete today even though nothing implements those two interfaces yet; `createProject`/`openProject` become usable once a real implementation is wired in by the caller. |

## The `.rbxproj` Format

See `RBXPROJ_FORMAT.md` in this directory for the full wire-format spec (archive layout, JSON
schemas, field tables). Summary: a ZIP archive containing `project.json` (metadata + print
settings), `placements.json` (bed transforms + group hierarchy), `models/manifest.json` +
`models/<uuid>-<name>.<ext>` (deduplicated by SHA-256 content hash), and
`gcode/<printerTypeCode>/{output.gcode,settings.json}` for cached per-printer-type slices.

## Testing

JUnit 5 + Mockito + AssertJ, ported from `openautomaker-project`'s test suite:
- `RbxProjFileTest` — format constants and path-building helpers.
- `RbxProjWriterReaderTest` — Mockito-based round-trip tests (archive structure, metadata,
  model storage/dedup, manifest, GCode add/update/list, groups). Constructs `RbxprojReader`
  with the test's `@TempDir Path` directly (no `TempPathPreference` mock, per the DI change
  above).
- `data/GcodeSettingsDataTest` — Jackson round-trip serialization test.
- `manager/ProjectManagerTest` — Mockito-based tests of `ProjectManager`'s printer-scoping,
  create/open/save/forget lifecycle, and `restore()`'s missing-file pruning.
- `manager/PreferencesProjectRegistryStoreTest` — round-trip test against a real but throwaway
  `Preferences` node (`/org/rbxslicer/projects`, removed in `@AfterEach`) — same discipline
  `rbxslicer-printer/.../PreferencesRegisteredPrinterStoreTest` follows; never touch the real
  node from a test without cleanup.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).
