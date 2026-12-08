# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What This Is

OpenAutoMaker is a Java/JavaFX desktop application for controlling Robox 3D printers. It is a modernized rebuild of the legacy AutoMaker software with current Java/Maven standards. The app handles serial communication with printers, GCode generation, 3D model visualization, and slicer integration (Cura 5).

A ground-up reimplementation is underway in the `rbxslicer-*` modules (`org.rbxslicer`) — a Swing/AWT shell hosting an embedded Chromium browser (JCEF) rendering a Lit.js web UI, backed by a standalone printer-discovery library. New feature work targets rbxslicer; `openautomaker-*` remains the current shipping app. See [RBXSlicer (reimplementation)](#rbxslicer-reimplementation) below.

## Build Commands

All builds are run from `openautomaker-parent/`:

```bash
cd openautomaker-parent

mvn clean install        # Full build
mvn clean compile        # Compile only
mvn test                 # Run all tests
mvn -pl openautomaker-base test -Dtest=SomeTest  # Run a single test class
mvn javafx:run           # Run the application
mvn javafx:run@debug     # Run with remote debug on port 8001
```

Requirements: Apache Maven 3.9.0+, JDK 25. No Maven wrapper exists.

Tests run sequentially (`forkCount=1`) with headless JavaFX (`prism.order=sw`, `glass.platform=headless`) to avoid threading conflicts. FXML resources are copied during `process-classes`.

MacOS profile builds a `.dmg` installer; Windows/Linux profiles handle platform-specific Cura slicer detection.

## Module Structure

The parent POM is `openautomaker-parent/pom.xml`. Modules in dependency order:

| Module | Purpose |
|---|---|
| `openautomaker-guice` | Guice DI base utilities |
| `openautomaker-i18n` | Internationalization framework |
| `openautomaker-environment` | App preferences, logging (Log4j2), OS environment |
| `openautomaker-javafx` | Shared JavaFX utilities and custom controls |
| `openautomaker-test-library` | Shared test fixtures and helpers |
| `openautomaker-test-environment` | OS-specific test runtime resources |
| `openautomaker-base` | Core domain: printer control, serial comms, slicing, model importers, crypto |
| `openautomaker-core` | JavaFX UI components, scene/state management, dialogs, visualisation |
| `openautomaker-discovery` | Hardware scanner / device enumeration |
| `openautomaker` | Entry point, application lifecycle, window management |

Separate standalone apps (`openautomaker-gcodeviewer`, `openautomaker-root`, `openautomaker-root-ui`) are commented out of the parent POM and not built by default.

## Architecture

**Dependency flow:**
```
openautomaker (main app)
  └─ openautomaker-core (UI + state)
  └─ openautomaker-base (domain logic)
  └─ openautomaker-discovery
      └─ openautomaker-environment, openautomaker-javafx, openautomaker-guice, openautomaker-i18n
```

**Entry point:** `openautomaker/src/main/java/org/openautomaker/Main.java` — a thin stub required for JavaFX 11+ module system. It sets `OpenAutomakerPreloader` and launches `OpenAutomaker extends Application`.

`OpenAutomaker.java` wires Guice modules, starts `RoboxCommsManager` (serial/device), `LocalWebInterface` (embedded web server), `TaskExecutor` (async tasks), `PrinterManager`, `DisplayManager`, and listens on `localhost:4444` for inter-app commands via the `InterAppCommsConsumer` protocol.

**Packages:**
- `org.openautomaker.ui.*` — JavaFX UI components, controllers, dialogs
- `org.openautomaker.base.*` — domain logic (printers, slicing, importers, cameras, crypto, filament)
- `celtech.*` — legacy inherited code from original AutoMaker (RoboxCommsManager, interapp comms, web server, 3D visualisation); being incrementally migrated to `org.openautomaker.*`

**DI:** Guice with `BaseModule`, `EnvironmentModule`, `JavaFXModule`, `UIModule`. Prefer constructor injection.

**Async:** Background work uses `TaskExecutor` / `TaskResponse`. Do not block the JavaFX Application Thread.

## RBXSlicer (reimplementation)

Ground-up rewrite of the OpenAutoMaker host under `org.rbxslicer`. Standalone builds, Java 25, no JavaFX anywhere in the reactor — async plumbing uses plain `java.util.concurrent` (`ScheduledExecutorService`/`CompletableFuture`) and debug harnesses are Swing, matching `rbxslicer-ui`'s Swing/AWT shell. **Not part of the `openautomaker-parent` reactor.**

**DI: avaje-inject, not Guice** — a deliberate divergence from `openautomaker-parent`'s Guice (see "Key Technology" below); the two reactors stay independent, so this is not a migration, just a different choice for a separate codebase. Compile-time bean wiring (no runtime reflection/classpath scanning): each module's manager/library classes carry plain `jakarta.inject` `@Singleton`/`@Inject`, or are provided via a per-module `@Factory`/`@Bean` class (named `<Module>InjectFactory`) when a constructor takes a config value (a `Path` resolved from a `rbxslicer.userdir.*`/`rbxslicer.tempdir` system property) or a shared collaborator like `ObjectMapper`. Every DI-enabled module's `module-info.java` carries `requires io.avaje.inject;` and `provides io.avaje.inject.spi.InjectExtension with <generated class>;` — the generated class name comes from the annotation processor (`target/generated-sources/annotations`) on a real `mvn compile`, not from guessing at the module's package name (it's occasionally not what you'd expect — e.g. `rbxslicer-ui`'s beans live outside `org.rbxslicer.ui`, so its generated class is `org.rbxslicer.RbxslicerModule`, not `org.rbxslicer.ui.UiModule`). Cross-module bean resolution additionally needs the `io.avaje:avaje-inject-maven-plugin` `provides` goal bound at `process-sources` in every DI-enabled module's `pom.xml` (declared in `rbxslicer-build`'s `pluginManagement`, opted into per-module) — **pin `avaje-inject.version` to `12.7-RC2` or later, never `12.6`**: 12.6's plugin has a confirmed upstream bug (avaje/avaje-inject#1057) that crashes any module consuming an upstream avaje bean with an unactionable `ServiceConfigurationError`, fixed only in the unreleased 12.7 milestone. `rbxslicer-ui`'s `App.main` is the composition root (`BeanScope.builder().build()`); each library module's own `*TestApp` Swing debug harness builds its own `BeanScope` the same way. `rbxslicer-mesh`, `rbxslicer-postprocessor`, and `rbxslicer-curaengine` have no DI beans (pure functions / per-call value types) and are untouched.

**Threading: one thread per open project.** In `rbxslicer-project`, `ProjectManager` is only a thread-safe registry; every loaded project lives in a `ProjectSession` that owns the single thread all its actions (edits, saves, mesh/preview reads) run on, so projects never wait on one another. Slices run on a bounded shared pool in `rbxslicer-ui`'s `ProjectCoordinator` against a copy of the saved project; a project that is slicing rejects edits (409), and every other project stays editable. See `rbxslicer-project/CLAUDE.md` ("Open vs. active") and `rbxslicer-ui/jcef-lit-architecture.md` Rule T-4.

**A note on flaky-looking rbxslicer builds if a Java IDE/language server is open on this repo:** a live Eclipse-JDT-based Java language server (e.g. VS Code's `redhat.java` extension) runs its own incremental Maven-aware build in the background and shares this reactor's `target/` directories and `~/.m2` with any CLI `mvn` you run — confirmed, in-session, to intermittently overwrite a module's `target/classes` with Eclipse's error-tolerant ECJ output (`java.lang.Error: Unresolved compilation problems`, or classes with impossible package/name combinations) mid-edit. A real `mvn`-reported failure with that signature is that background process racing your build, not a defect in the code — get a trustworthy read by building a copy of the affected module tree outside the IDE's watched workspace (or just retry once the IDE's own background build settles) before concluding the code is broken.

All eleven modules (`rbxslicer-material`, `rbxslicer-printhead`, `rbxslicer-printprofile`, `rbxslicer-printer`, `rbxslicer-model`, `rbxslicer-project`, `rbxslicer-postprocessor`, `rbxslicer-macro`, `rbxslicer-mesh`, `rbxslicer-workflow`, `rbxslicer-ui`) share version/plugin management via `rbxslicer-build` (a lean `packaging=pom` parent — `<properties>`/`<dependencyManagement>`/`<pluginManagement>` plus a `<modules>` aggregator listing all ten). This is a separate parent from `openautomaker-parent`; no version alignment between the two is intended. Each module still builds standalone from its own directory (`cd rbxslicer-printer && mvn install`), and `rbxslicer-build` installs to the local repo first the same way `openautomaker-parent` does. The distributable module, `rbxslicer`, aggregates all of the above plus `rbxslicer-curaengine` and `rbxslicer-jvm` and owns jpackage (installer, file associations, icons) — see its row below and `rbxslicer/CLAUDE.md`.

**`rbxslicer-curaengine` is not in `rbxslicer-build`'s `<modules>`** (see below), so a fresh `rbxslicer-build` reactor build does not build it — but `rbxslicer-workflow` depends on it. Build `rbxslicer-curaengine` standalone first (`cd rbxslicer-curaengine && mvn install`) before a reactor build that includes `rbxslicer-workflow`, and keep both that install and `rbxslicer-build`'s own installed POM (`cd rbxslicer-build && mvn -N install`) fresh — a stale install of either is a real trap: `mvn compile` succeeds but `mvn test` fails at JVM boot with `Module com.google.protobuf not found` (see `rbxslicer-workflow/CLAUDE.md`'s "What This Is" section for the full failure mode and fix). Building from `rbxslicer/` (below) sidesteps this — it puts `rbxslicer-curaengine` in the same reactor, ahead of `rbxslicer-workflow`.

`rbxslicer-curaengine` also inherits version/plugin management from `rbxslicer-build` (a `dependencyManagement` entry, so consumers get its version for free) but is **deliberately not in `rbxslicer-build`'s `<modules>` aggregator** — it drives a Conan/C++ build (clone + compile CuraEngine + OS-specific binary relocation), and a native build must not sit in the default `mvn clean install` of the Java reactor. Build it standalone (`cd rbxslicer-curaengine && mvn install`) or from `rbxslicer/`, whose reactor includes it.

Migrating to JPMS module-by-module (`module-info.java` per module, real module names `org.rbxslicer.*`). `rbxslicer-material`, `rbxslicer-printhead`, `rbxslicer-printprofile`, `rbxslicer-printer`, `rbxslicer-model`, `rbxslicer-project`, and `rbxslicer-ui` each have a committed `module-info.java` that the real Maven build compiles under and enforces (verify with `mvn -o compile`, not just IDE diagnostics — the two can disagree). `rbxslicer-postprocessor` has a committed `module-info.java` and its port is complete (M1-M5) — see its own CLAUDE.md for what landed milestone by milestone. `rbxslicer-macro` has a committed `module-info.java` and its port is complete — see its own CLAUDE.md and `rbxslicer-macro/PORTING_LEDGER.md`. `rbxslicer-mesh` has a committed `module-info.java` — binary/ASCII STL and Wavefront OBJ reading plus `ProjectMeshLoader`, which loads geometry for an `rbxslicer-project` `IProject`'s leaf models via each model's own `IProjectModel#openContent()` (the concrete `IProject`/`IProjectModel`/`IProjectFactory` implementation itself lives in `rbxslicer-project`, not here) — see its own CLAUDE.md. `rbxslicer-workflow` has a committed `module-info.java` and orchestrates every pipeline-stage library above into the actual `project -> CuraEngine -> post processor -> gcode` slice pipeline (M1-M5 complete, including a real-CuraEngine integration test) — see its own CLAUDE.md, `SLICE_WORKFLOW.md`, and `PORTING_LEDGER.md`. `rbxslicer-ui`'s module (`org.rbxslicer.ui`) exports nothing — it's a terminal application module — and still runs on the classpath (`exec-maven-plugin`'s `-cp`, not `--module-path`), so the descriptor is compile-time enforcement only, not a runtime module-path switch. Check each module's own CLAUDE.md for its current status.

### Modules

| Module | Purpose |
|---|---|
| `rbxslicer-build` | Shared version/plugin management + build aggregator for the library modules below |
| `rbxslicer-printer` | Robox printer discovery + comms library consumed over the CEF bridge |
| `rbxslicer-material` | Material (filament) library: legacy `.roboxfilament` reader, JSON `.rbxmaterial` format, bundled default material set, per-user favourites |
| `rbxslicer-printhead` | Print head library: legacy `.roboxhead` reader, JSON `.rbxprinthead` format, bundled default print head set |
| `rbxslicer-printprofile` | Print profile library: legacy `.roboxprofile` catalog migrated to a Cura-native JSON `.rbxprintprofile` format (base + quality-delta per head type), a distilled Cura setting schema, and adapters for `rbxslicer-postprocessor`/CuraEngine config emission |
| `rbxslicer-model` | 3D model library: ZIP-container `.rbxmlib` format (opaque mesh bytes + catalog metadata, minted per-library `libraryId`), bundled sample model set, per-user favourites |
| `rbxslicer-project` | Project-file library: ZIP-container `.rbxproj` format (identity, printer/profile references, this project's own print profiles, a nested model/group bed-placement tree, model manifest, one cached gcode slice) |
| `rbxslicer-postprocessor` | GCode post processor library: rewrites sliced Cura output into Robox-executable GCode (valved-nozzle open/close, time estimation, output verification). Port complete (M1-M5, golden rungs A/B/C all byte-diff green) — see `rbxslicer-postprocessor/GCODE_POSTPROCESSING.md` |
| `rbxslicer-macro` | GCode macro library: read-only bundled set of the legacy `.gcode` macro catalog (printer/head/nozzle/safety variant resolution via a deterministic ladder, recursive `Macro:` directive expansion), and the first production `IMacroSource` implementation for `rbxslicer-postprocessor`. Port complete — see `rbxslicer-macro/CLAUDE.md` and `rbxslicer-macro/PORTING_LEDGER.md` |
| `rbxslicer-mesh` | Mesh library: binary/ASCII STL, Wavefront OBJ and STEP (`StepMeshReader`, via `rbxslicer-occt`'s native helper) readers producing a flat triangle-soup `TriangleMesh` (OBJ can also be read split by object/group and material, `ObjMeshReader#readParts`), a binary `StlMeshWriter`, `MeshSeparator` (splits a mesh into its connected pieces — how a multi-part import becomes a group), a `ModelTransformData` bed-placement applier, `BedArranger` (`org.rbxslicer.mesh.arrange` — packs models onto the bed by their real rasterised shadow, behind Prepare's Arrange), and `ProjectMeshLoader` (loads geometry for an `rbxslicer-project` `IProject`'s leaf models via each model's own `IProjectModel#openContent()` — never opens a `.rbxproj` archive itself) — see `rbxslicer-mesh/CLAUDE.md` |
| `rbxslicer-curaengine` | Builds a redistributable CuraEngine: clones `Ultimaker/CuraEngine` at a pinned ref, builds via Conan 2, relocates the binary/shared libs to be machine-independent, packages as a `natives-<classifier>` jar / `dist-<classifier>` zip + a Java extraction API + an Arcus protocol client (`ArcusClient`/`SliceRequest`/`SliceResult`). Opt-in macOS universal (arm64+x86_64) build via `-Dcuraengine.universal=true` (classifier `osx-universal`); all macOS builds pin `os.version=13.0`, the minimum for CuraEngine 5. Not in `rbxslicer-build`'s `<modules>` — see `rbxslicer-curaengine/CLAUDE.md` |
| `rbxslicer-occt` | Builds `step2mesh`, the native STEP tessellator (statically linked OpenCASCADE, Conan 2 + CMake), packaged as a `natives-<classifier>` jar that `rbxslicer-mesh` finds on the classpath — no Java API and no compile-time dependency. Not in `rbxslicer-build`'s `<modules>`; built on macOS (aarch64, x86_64) and Windows x86_64 (VC++ runtime DLLs bundled beside the helper) — see `rbxslicer-occt/CLAUDE.md` |
| `rbxslicer-workflow` | Slice-pipeline orchestrator: wires `rbxslicer-mesh`/`rbxslicer-project`/`rbxslicer-printprofile`/`rbxslicer-material`/`rbxslicer-printhead`/`rbxslicer-macro`/`rbxslicer-postprocessor`/`rbxslicer-curaengine`/`rbxslicer-printer` together into `project + materials + profile -> CuraEngine (Arcus) -> post processor -> gcode written back into the .rbxproj`, replacing the legacy `GCodeGeneratorTask`/`SlicerTask`/`PostProcessorTask` chain. Port complete (M1-M5, including a real-CuraEngine integration test) — see `rbxslicer-workflow/CLAUDE.md`, `SLICE_WORKFLOW.md`, `PORTING_LEDGER.md` |
| `rbxslicer-jvm` | Bundled Java runtime: downloads standard JetBrains Runtime `jbr_jcef` builds (no JVM compilation). Default on every OS: the host's JBR repackaged as is. Opt-in macOS universal build via `-Djvm.universal=true` (classifier `osx-universal`): `lipo`-merges the aarch64 + x64 builds into one runtime with two `java.home` views (`lib/modules` is arch-specific). Also the one supported way to get the developer JDK: `mvn exec:exec@jbrsdk` installs the matching `jbrsdk_jcef` and sets up `rbxslicer-ui`'s toolchain. Not in `rbxslicer-build`'s `<modules>` — see `rbxslicer-jvm/CLAUDE.md` |
| `rbxslicer-ui` | Swing/AWT shell + embedded JCEF browser rendering the Lit.js web UI |
| `rbxslicer` | The distributable: aggregates `rbxslicer-build`, `rbxslicer-curaengine`, `rbxslicer-occt` and `rbxslicer-jvm` (one `mvn install` builds the whole product in order) and packages `rbxslicer-ui` + the CuraEngine natives + the bundled JBR into a host-OS installer with `jpackage` — `.app`/`.dmg`, `.msi`, `.deb` — associating `.rbxproj`/`.rbxmlib`/`.rbxmaterial`/`.rbxprinthead`/`.rbxprintprofile`/`.rbxprinter` with the design's icons. Tested on macOS aarch64/x86_64 and Windows x86_64; unsigned (ad hoc); no universal build yet — see `rbxslicer/CLAUDE.md` |

### Build Commands

```bash
# build all library modules at once (installs rbxslicer-build first)
cd rbxslicer-build
mvn clean install

# printer library + debug app
cd rbxslicer-printer
mvn clean install
mvn test
mvn exec:exec              # PrinterManagerTestApp debug UI

# material library + debug app
cd rbxslicer-material
mvn clean install
mvn test
mvn exec:exec              # MaterialLibraryTestApp debug UI

# print head library + debug app
cd rbxslicer-printhead
mvn clean install
mvn test
mvn exec:exec              # PrintHeadLibraryTestApp debug UI

# print profile library + debug app (depends on rbxslicer-printhead, rbxslicer-postprocessor)
cd rbxslicer-printprofile
mvn clean install
mvn test
mvn exec:exec              # PrintProfileLibraryTestApp debug UI

# model library + debug app
cd rbxslicer-model
mvn clean install
mvn test
mvn exec:exec              # ModelLibraryTestApp debug UI

# project library (no debug app)
cd rbxslicer-project
mvn clean install
mvn test

# postprocessor library (port complete, M1-M5)
cd rbxslicer-postprocessor
mvn clean install
mvn test

# macro library + debug app (port complete; depends on rbxslicer-postprocessor)
cd rbxslicer-macro
mvn clean install
mvn test
mvn exec:exec              # MacroLibraryTestApp debug UI

# mesh library (no debug app)
cd rbxslicer-mesh
mvn clean install
mvn test

# redistributable CuraEngine (not in rbxslicer-build's <modules> — always standalone;
# needs Conan 2.7+, CMake, Ninja, a C++20 toolchain — see rbxslicer-curaengine/CLAUDE.md;
# Windows: Conan 2.35+ for VS 2026, and CONAN_HOME set to a path without spaces)
cd rbxslicer-curaengine
mvn clean install
mvn verify -Pnative                         # + run the smoke IT against the packaged natives jar

# native STEP tessellator (not in rbxslicer-build's <modules> — standalone or from rbxslicer/;
# needs Conan 2, CMake, Ninja, a C++17 toolchain). Only needed to run or package STEP import.
cd rbxslicer-occt
mvn clean install
cd ../rbxslicer-mesh && mvn verify -Pnative   # StepMeshReaderIT against it

# bundled JBR runtime (not in rbxslicer-build's <modules> — always standalone;
# downloads the host tarball, ~250MB; see rbxslicer-jvm/CLAUDE.md)
cd rbxslicer-jvm
mvn clean install
mvn clean install -Djvm.universal=true      # macOS only: aarch64+x64 lipo-merged, classifier osx-universal
                                            # (downloads ~500MB, needs lipo/codesign)
mvn exec:exec@jbrsdk -Djbrsdk.writeToolchain=true   # developer JDK: installs jbrsdk_jcef under ~/.rbxslicer/jdks
                                            # and creates/updates ~/.m2/toolchains.xml for rbxslicer-ui

# slice-pipeline orchestrator + debug app (depends on rbxslicer-curaengine — build that
# standalone first; see rbxslicer-workflow/CLAUDE.md if `mvn test` fails at JVM boot)
cd rbxslicer-workflow
mvn clean install
mvn test
mvn exec:exec              # SliceWorkflowTestApp debug UI
mvn verify -Pnative        # + SliceWorkflowIT against a real CuraEngine binary

# the distributable: builds the whole product in dependency order (curaengine and jvm included)
# and produces target/package/image/ (the app) + target/package/installer/ for the host OS.
# Needs Node/npm, the JBR toolchain (rbxslicer-jvm's mvn exec:exec@jbrsdk, below), Conan etc. for CuraEngine.
cd rbxslicer
mvn install -Dcuraengine.skipBuild=true   # reuse an existing CuraEngine build (a plain `clean` here
                                          # cleans rbxslicer-curaengine too and forces a rebuild)
mvn -pl . clean install                   # package only, against what is already installed (~30 s)

# shell + web UI (requires Node/npm on PATH, and the JBR toolchain — see below)
cd rbxslicer-ui
mvn clean install         # runs npm install + vite build, then Java build
mvn exec:exec              # launches org.rbxslicer.App in a forked JVM
mvn -Pnative exec:exec      # same, with the locally-built CuraEngine + step2mesh natives jars so Slice and STEP import work
                           # (cd rbxslicer-curaengine && mvn install, cd ../rbxslicer-occt && mvn install, first)
# web dev loop:
cd ui && npm run dev      # vite dev server; run the app with -Ddev.ui.url=http://localhost:5173
```

`rbxslicer-ui` builds and runs on **JetBrains Runtime** (`jbr_jcef`), not stock OpenJDK — see the
"JCEF, not CEFFX" Stack Note below. A `maven-toolchains-plugin` execution in that module's
`pom.xml` enforces a `jetbrains`/`25` toolchain, resolved from `~/.m2/toolchains.xml`. Set it up
with one command — don't hand-install a JBR or hand-write the entry:

```bash
cd rbxslicer-jvm
mvn exec:exec@jbrsdk -Djbrsdk.writeToolchain=true
```

It downloads the `jbrsdk_jcef` matching `rbxslicer-jvm`'s pinned `jbr.version`/`jbr.build` for the
host, checks it against the sha512 in `jbr-checksums.properties`, installs it under
`~/.rbxslicer/jdks`, verifies it (`jcef` + `jdk.compiler`, JBR version), and creates or updates the
`jetbrains`/`25` entry (previous file kept as `.bak`). Without `-Djbrsdk.writeToolchain=true` it only
prints the entry. Re-run it after a JBR bump. See `rbxslicer-jvm/README.md`'s "Setting up the
development JDK". The build records the selected toolchain's home in `target/jbr.home`, and
`mvn exec:exec` launches that JDK through `src/build/java/JbrJava.java` — so build once first, and
rebuild after changing the toolchain.

### Architecture

Three layers, each owning a distinct responsibility:

```
Swing/AWT Shell (window, native menus, tray, settings)
  └─ JCEF browser panel (embedded Chromium, windowed/heavyweight)
      └─ Lit.js + Vite web UI (all visual components)
```

The bridge between Java and the web layer is narrow and explicit: `AppBridge` / `BridgeContract` serialize JSON over the CEF Java↔JS channel. `rbxslicer-ui` consumes printer data from `rbxslicer-printer` over this bridge. No layer reaches into another layer's domain.

**`rbxslicer-printer` internals:**
- `org.rbxslicer.printer.direct.*` — serial/USB path: jSerialComm, VID/PID enumeration, 115200 8N1 handshake
- `org.rbxslicer.printer.network.*` / `network.discovery.*` — Root-server HTTP discovery (`RootHttpClient`, `ServerDiscoveryService`)
- `org.rbxslicer.printer.protocol.packet.tx|rx.*` — Robox binary packet protocol + factories
- `org.rbxslicer.printer.manager.*` — `PrinterManager`, `PrinterConnectionFactory`, heartbeat services, and print jobs: `PrinterSubsystem#startPrintJob`/`#pausePrint`/`#resumePrint`/`#cancelPrint` (USB: `DataFileStreamer` over the packet protocol; a Root: `IRootPrintJobHost` — statistics, SFTP upload via `network.RootSftpUploader`, `remoteControl/printJob`). Ships legacy's shared Root SSH key (legacy-Root compatibility only, not the way forward), see `rbxslicer-printer/CLAUDE.md`'s "Print jobs"
- `org.rbxslicer.printer.definition.*` — `RbxPrinter` (`.rbxprinter` JSON printer hardware definition model), `LegacyRoboxPrinterReader` (legacy `.roboxprinter` parser), `RbxPrinterCodec`, `PrinterDefinitionLibrary` (loads the bundled default set; immutable, no user-override layer). `PrinterManager` attaches each `RegisteredPrinter`'s definition by resolving `DiscoveredPrinter.getModel()` against the library.
- Async via `java.util.concurrent` (`ScheduledExecutorService`-backed pollers, `CompletableFuture` chains); Jackson serializes discovery results → JSON for the bridge
- Tests: JUnit 5 + Mockito + AssertJ

**`rbxslicer-material` internals:**
- `org.rbxslicer.material` — `RbxMaterial` (`.rbxmaterial` JSON model), `MaterialType` (material family + density), `LegacyRoboxFilamentReader` (legacy `.roboxfilament` parser), `RbxMaterialCodec`, `MaterialLibraryManager` (loads bundled defaults + user materials, and tracks per-user favourited material ids — `MaterialFavouritesStore`, persisted via `java.util.prefs`; a bare id, not a qualified ref like `rbxslicer-model`'s `FavouriteRef`, because material ids are global)
- `org.rbxslicer.material.migrate.LegacyFilamentMigrator` — one-time tool that produced the committed bundled set under `src/main/resources/materials` from the legacy `.roboxfilament` catalog; not run at build time
- `org.rbxslicer.material.debug.MaterialLibraryTestApp` — Swing debug harness (`mvn exec:exec`)
- Tests: JUnit 5 + AssertJ

**`rbxslicer-printhead` internals:**
- `org.rbxslicer.printhead` — `RbxPrintHead` (`.rbxprinthead` JSON model; includes an optional `description` and a `hardened` flag, both hand-added to the bundled set — only `RBXDV-S1` is hardened — and surfaced by `rbxslicer-ui`'s Print heads screen), `Nozzle`, `NozzleHeater`, `HeadType`, `ValveType`, `LegacyRoboxHeadReader` (legacy `.roboxhead` parser), `RbxPrintHeadCodec`, `PrintHeadLibraryManager` (loads bundled defaults + user print heads)
- `org.rbxslicer.printhead.migrate.LegacyHeadMigrator` — one-time tool that produced the committed bundled set under `src/main/resources/printheads` from the legacy `.roboxhead` catalog; not run at build time
- `org.rbxslicer.printhead.debug.PrintHeadLibraryTestApp` — Swing debug harness (`mvn exec:exec`)
- Tests: JUnit 5 + AssertJ

**`rbxslicer-printprofile` internals:**
- `org.rbxslicer.printprofile` — `RbxPrintProfile` (the `.rbxprintprofile` JSON model, settings keyed under Cura's own setting ids), `RbxPrintProfileCodec`, `PrintProfileLibraryManager` (loads bundled defaults + user profiles, keyed by `(headType, id)` rather than a single id), `ProfileResolver` (merges a head's base profile with a quality delta), `CuraSettingDefinition`/`CuraSettingSchema` (the distilled Cura setting schema, 736 entries)
- `org.rbxslicer.printprofile.curaengine.CuraConfigEmitter` — resolved profile → flat Cura setting map
- `org.rbxslicer.printprofile.postprocessor.PostProcessorSettingsAdapter` — resolved profile → `rbxslicer-postprocessor`'s `PostProcessorSettings`/`NozzleSettings`, including the legacy percent→fraction `partialBMinimum` conversion
- `org.rbxslicer.printprofile.migrate.{LegacyProfileMigrator, RoboxKeyMapping, CuraSchemaDistiller}` — one-time tools that produced the committed bundled set under `src/main/resources/printprofiles` from the legacy `Cura5` catalog (Cura 4 confirmed a strict subset, not migrated) and the committed `cura-settings.json` schema from Cura's own `fdmprinter.def.json`/`fdmextruder.def.json`; not run at build time
- `org.rbxslicer.printprofile.debug.PrintProfileLibraryTestApp` — Swing debug harness (`mvn exec:exec`)
- Legacy settings were stored under Robox-invented key names translated to Cura's own ids at slice time via `slicermapping.dat`'s expression DSL; `.rbxprintprofile` stores Cura's ids directly instead, and that DSL is not carried forward — see `rbxslicer-printprofile/RBXPRINTPROFILE_FORMAT.md`. The migration surfaced real legacy defects (two typos, a dead duplicate key, one mapped Cura setting id that doesn't exist anywhere, ~15 silently-orphaned keys) — all fixed, each recorded in `rbxslicer-printprofile/PORTING_LEDGER.md`
- Tests: JUnit 5 + AssertJ

**`rbxslicer-model` internals:**
- `org.rbxslicer.model` — `RbxModel` (a model's catalog metadata: original file name, display name, description, categories, format, size, date added, reserved thumbnail path), `RbxmlibManifest` (the `manifest.json` entry: format version, minted `libraryId`, library name/description, models), `RbxmlibArchive` (reads/writes the `.rbxmlib` ZIP container via the NIO ZIP FileSystem provider), `ModelEntry`/`ModelOrigin` (`BUNDLED`/`USER`, no override layer), `ModelLibraryManager` (owns the open set of user libraries + the bundled one, active-library selection, and per-user favourites — `ModelFavouritesStore`/`FavouriteRef` — all persisted via `java.util.prefs`)
- One `.rbxmlib` archive holds the *whole* library (not one archive per model); mesh bytes are stored opaquely — no geometry parsing
- `ModelLibraryManager` auto-creates and opens a default writable "My Models" library at `<userDirectory>/My Models.rbxmlib` on first run (an existence check, not a one-time flag — deleting the file re-creates it next launch), so a fresh install has somewhere to import into rather than only the read-only bundled libraries. `ModelInjectFactory` resolves the directory from `rbxslicer.userdir.models`/`rbxslicer.userdir` (used verbatim, no subdirectory — unlike its siblings — so the archive sits as a direct sibling of `rbxslicer-material`'s `materials/`), defaulting to `~/.rbxslicer`; either property set to `"none"` disables the bootstrap. See `rbxslicer-model/CLAUDE.md`'s "The Default User Library" section
- `org.rbxslicer.model.seed.SeedArchiveBuilder` — one-time tool that produced the committed bundled sample set at `src/main/resources/models/models.rbxmlib`; not run at build time (no legacy catalog exists for this module, unlike material/printhead)
- `org.rbxslicer.model.debug.ModelLibraryTestApp` — Swing debug harness (`mvn exec:exec`)
- Tests: JUnit 5 + AssertJ

**`rbxslicer-project` internals:**
- `org.rbxslicer.project` — `RbxprojFile` (format constants, `profileEntry`, version guard), `RbxprojReader`/`RbxprojWriter` (ZIP-container `.rbxproj` read/write, incremental model add/remove with content-hash dedup, project-profile write-time validation), `GeometryHasher` (gcode-staleness digest over the placement tree), `ProjectProfileCatalog` (unified bundled/user/project profile listing + `selectedProfile` resolution), `RbxProject`/`RbxProjectModel`/`RbxProjectFactory` — this module's own concrete `IProject`/`IProjectModel`/`IProjectFactory` implementation (plain in-memory beans; `RbxProjectModel#openContent()` resolves a leaf's bytes from its source file or, for a model rebuilt from an archive, from the owning project's `.rbxproj` — the sanctioned way a consumer like `rbxslicer-mesh` reaches geometry without opening the ZIP itself)
- `org.rbxslicer.project.data` — Jackson data classes serialized into the archive (`ProjectMetadata`, `ProfileRef`, `PlacementsData`, `PlacementNode`/`ModelPlacementNode`/`GroupPlacementNode` (nested tree, not a flat `modelId` map), `ModelsManifest`, `GcodeSettingsData` (record), `GcodeMaterialRecord`, `EngineInfo`, …)
- `org.rbxslicer.project.api` — `IProject`/`IProjectModel`/`IProjectFactory` — interfaces decoupling the reader/writer from any concrete scene representation; `RbxProject`/`RbxProjectModel`/`RbxProjectFactory` (above) is this module's own implementation. `IModelLoader` was removed — `RbxprojReader` rebuilds model nodes directly via `IProjectFactory.createModel`, geometry-free
- `org.rbxslicer.project.manager` — `ProjectManager` scopes projects to a `RegisteredPrinter` (create/open/save/close); `PreferencesProjectRegistryStore` persists the per-printer registry across restarts
- Depends on `rbxslicer-printprofile` (a project's own print profiles are real `RbxPrintProfile` documents, resolved the same way as `draft`/`normal`/`fine`) and `rbxslicer-material` (`MaterialType` for `recommendedMaterials`), alongside `rbxslicer-printer`
- Format is on version 2 — settings moved out of a legacy flat `PrintSettingsData` block into real print profiles, placements became a nested tree, and a project holds one cached slice instead of one per printer type; no version 1 `.rbxproj` has ever existed, so this was a redesign, not a migration
- Tests: JUnit 5 + Mockito + AssertJ. See `rbxslicer-project/RBXPROJ_FORMAT.md` for the full wire-format spec

**`rbxslicer-postprocessor` internals:**
- **Port complete (M1-M5)** — node tree (`GCodeEventNode` + 24 concrete node classes, provider/iterator types, settings records, feature/mode enums), hand-written recursive-descent parser (`CuraGCodeParser`), node-management passes (rehab/orphan/spiral/camera-trigger), the valved-nozzle tool-assignment/close/open engineering core (`ToolAssignment`, `CloseLogic`, `CloseUtilities`, `OpenLogic`, `ToolchangeManager`), the firmware-motion-planner time/volume estimator + heater scheduler + output verifier (`TimeAndVolumeCalc`, `NozzleHeaterScheduler`, `OutputVerifier`), and the whole-file orchestrator + header/footer writer + statistics (`PostProcessor`, `HeaderWriter`/`FooterWriter`, `PrintJobStatistics`) — 131 tests green. **Golden rungs A/B/C all byte-diff green** (`_robox.gcode` and `.statistics`, against real captured legacy output, all 3 fixtures × all 3 rungs). See `rbxslicer-postprocessor/GCODE_POSTPROCESSING.md` for the full behavioural spec (ported from `openautomaker-base`'s `org.openautomaker.base.postprocessor.nouveau` pipeline) with keep/fix/drop verdicts per behaviour, `rbxslicer-postprocessor/PORTING_LEDGER.md` for the per-behaviour fidelity record (including two real bugs the golden pipeline caught that unit tests alone missed), and `rbxslicer-postprocessor/CLAUDE.md` for current module status
- Port decisions resolved (doc §17/§19): hand-written parser (no parboiled), small local 2D geometry types (no commons-math3) — no new `rbxslicer-build` `dependencyManagement` entries needed

**`rbxslicer-macro` internals:**
- `org.rbxslicer.macro` — `MacroLibrary` (loads the bundled set from classpath resources under `/macros`; read-only, no user-override layer, following `PrinterDefinitionLibrary`'s precedent not the material/print-head shadow pattern), `MacroVariant` (one bundled file parsed from its resource path — printer type, base name, head/nozzle/safety qualifiers), `MacroRequest` (ambient resolution context), `MacroResolver` (deterministic ladder — fixed axis weights head 4 > nozzle 2 > safety 1, replacing legacy's flat +2/+1/−2 scoring which ties live on the shipped file set), `MacroExpander` (recursive `Macro:` directive expansion, byte-compatible with legacy `getMacroContents`/`appendMacroContents`), `MacroId` (the logical-macro-to-base-name/job-number catalogue, ported from legacy `Macro` with three catalogue defects fixed/dropped)
- `org.rbxslicer.macro.postprocessor.MacroSourceAdapter` — implements `rbxslicer-postprocessor`'s `IMacroSource`, the first production implementation of that seam; bound to one printer type per instance since `IMacroSource.macroLines` has no printer-type parameter (mirrors `rbxslicer-printprofile`'s `PostProcessorSettingsAdapter`)
- `org.rbxslicer.macro.migrate.BundledMacroMigrator` — one-time tool that produced the committed bundled set under `src/main/resources/macros` from the legacy `.gcode` catalog in `openautomaker-test-environment/src/main/resources/common/openautomaker/macros`, canonicalising filenames (base name lowercase, qualifiers uppercase, brackets stripped) and rewriting `Macro:` directive lines to match; not run at build time
- `org.rbxslicer.macro.debug.MacroLibraryTestApp` — Swing debug harness (`mvn exec:exec`)
- `LadderMatchesLegacyScoringTest` proves the ladder agrees with a faithful legacy-scoring oracle across every `(printerType × baseName × head × nozzle × safety)` combination reachable from the real 125-file bundled set (3720 combinations, zero unexpected divergences) — see `rbxslicer-macro/PORTING_LEDGER.md` for the one deliberate category of divergence (no least-bad fallback: the ladder vetoes any axis mismatch outright rather than letting other axes compensate for it)
- Tests: JUnit 5 + AssertJ

**`rbxslicer-ui` internals:**
- `org.rbxslicer.App` — entry point; `CefAppBuilder.build()` drives the full JCEF init sequence (install/native-load/`CefApp.startup()`/`getInstance()`) internally, then a Swing `MainWindow` is created via `SwingUtilities.invokeLater`
- `org.rbxslicer.BuildInfo` — app version/build timestamp/pinned CuraEngine ref, read once from a Maven-filtered `build-info.properties` (`project.version`/`build.timestamp`/`rbxslicer-curaengine.version` — the last is `rbxslicer-build`'s property for `rbxslicer-curaengine`'s pinned artifact version, which equals the CuraEngine release it builds, so this module reports it without depending on that module). Backs `shell.AboutDialog`; falls back to a placeholder rather than throwing if the resource or a key is missing
- `browser.*` — `BrowserPanel` (windowed/heavyweight JCEF browser in a `JPanel`), `AppBridge`, `BridgeContract`, `ClasspathResourceHandler`
- `shell.*` — `MainWindow` (`JFrame`), `MenuBarFactory` (`JMenuBar`, keyed items for Rule M-3), `AppMenus`, `AboutDialog` (a native `JDialog` shell built to the `rbxslicer Design system`'s "About dialog.dc.html" — Rule M-1's second carve-out alongside Quit, since that design specifies a standalone window rather than in-app content — hosting a second small embedded JCEF browser for its content, loading a static Java-templated `about/about.html` resource; a plain-Swing content panel was tried first and abandoned after a real Swing HTML-view wrapping bug silently dropped a line of text), `TrayManager` (`java.awt.SystemTray`), `WindowStateStore`
- `settings.SettingsStore`, `i18n.Messages`
- Frontend: `ui/` — Lit 3 + Vite 6; tested with `@web/test-runner` (Playwright). Maven runs `npm install` + `npm run build` at `generate-resources`, emitting into `src/main/resources/ui/`. Unaffected by the Java-side shell/embedding choice — the bridge contract (`window.javaCall`) is the same shape under JCEF as it was under CEFFX. `ui/src/components/materials-mode.js` and `model-library-mode.js` are the two built-out modes (bridge version 6). `materials-mode.js` surfaces `rbxslicer-material`'s per-user favourites over `CMD_SET_FAVOURITE` — a trailing star cell per row and a "Favourites" sidebar facet, per the `rbxslicer Design system`'s `MaterialsScreen`. `model-library-mode.js` surfaces `rbxslicer-model`'s open libraries (favourites + display-name/description metadata edit only, over `CMD_GET_MODEL_LIBRARIES`/`CMD_SET_MODEL_FAVOURITE`/`CMD_SAVE_MODEL`) per the design's `LibraryScreen` — see `rbxslicer-ui/CLAUDE.md`'s component map for what it deliberately drops (real thumbnails, dimensions/volume, print history, library management).

### Stack Notes

**JCEF, not CEFFX — and JetBrains Runtime, not stock OpenJDK:** `rbxslicer-ui` embeds Chromium via JCEF (`org.cef.*`) with a Swing/AWT shell — the same shape IntelliJ uses. It previously used `com.techsenger.ceffx`, a JavaFX-native CEF binding, to avoid JCEF's AWT/AppKit main-thread contention under JavaFX; that combination was a dead end (locally-built SNAPSHOT, no upstream release cadence), so the shell moved off JavaFX entirely instead. It then moved off stock OpenJDK + `me.friwi:jcefmaven` (which downloaded/bundled JCEF natives per platform) onto **JetBrains Runtime** (`jbr_jcef`), whose `jcef` system module ships JBR's own JCEF fork built into the runtime image — no download, no natives dependency — and additionally unlocks `com.jetbrains:jbr-api` for JBR-only features unavailable on stock OpenJDK, currently a full-bleed custom title bar (`WindowDecorations.CustomTitleBar` — traffic lights painted over the client area) built via `JBR.getWindowDecorations()`, gated on `JBR.isWindowDecorationsSupported()` so a non-JBR runtime falls back to the system title bar rather than erroring. Windowed (heavyweight) rendering is used, not OSR; `JPopupMenu.setDefaultLightWeightPopupEnabled(false)` is required so lightweight Swing popups don't draw behind the heavyweight browser surface, and the browser is a heavyweight native NSView under JBR's own drag view, so native window-drag and double-click-to-maximize work across the title bar strip but the page never receives a click there — a clickable control in the strip relays its presses through Java (`CMD_SET_TITLE_BAR_HOTSPOTS`/`PUSH_TITLE_BAR_PRESS`, Rule J-10); the traffic lights stay live regardless. `CefResponse.setMimeType()` must be given a bare media type — a `"; charset=utf-8"` suffix causes JCEF to silently never issue subresource requests for the document (confirmed by running the app; the page renders as unparsed literal markup instead of executing its scripts). Two more things confirmed only by running the app on JBR: `CefSettings.cache_path` must be set explicitly (native code otherwise warns about `root_cache_path` and risks "unintended process singleton behavior"), and the CEF args need an explicit `--no-sandbox` — without it the browser process (bare `java`, not a signed `.app`) SIGTRAPs in `CrBrowserMain` on startup, matching [JBR-6668](https://youtrack.jetbrains.com/issue/JBR-6668). See `rbxslicer-ui/jcef-lit-architecture.md` Rules J-3/J-10 and Rule D-3 for the full detail, including the CEF-version trade-off (JBR trails `jcefmaven`'s pinned version) and the jlink implication (`jbr_jcef` ships no `jmods`; a future runtime image needs `jbrsdk_jcef`).

`rbxslicer-ui/jcef-lit-architecture.md` is the authoritative rules/binding document and reflects the current Swing/AWT + JCEF shell throughout (retitled from its original JavaFX framing; see its own `**History**` note for the CEFFX → JCEF migration story). The web UI is built against the `rbxslicer Design system` (a Claude artifact, moved from standalone Claude Design) as its prototype (component library, tokens, icons, and the full click-through `ui_kits/rbxslicer/` app) — see `rbxslicer-ui/CLAUDE.md` for how to reach and use it (Rule L-9 in the architecture doc is the pointer from that side).

### Reference Docs

- `rbxslicer/COORDINATES.md` — the reactor's single coordinate-system authority: right-handed `Z`-up frame, the turn/lean/twist rotation sign conventions, composition order, and why there is no engine-frame conversion anywhere in the pipeline
- `rbxslicer-ui/jcef-lit-architecture.md` — architecture rules and binding contracts
- `rbxslicer-ui/CLAUDE.md` — how the Lit UI is built against its design prototype: lookup ladder, component map, React→Lit conventions
- `rbxslicer-ui/BED_MODELS.md` — print-bed OBJ geometry + logo decals ported from the legacy JavaFX bed visualisation (`ThreeDViewManager`), rendered by `bed-viewport.js` on the Prepare screen; per-file role, brobox (Robox Pro vs classic) variant selection, frame (already Z-up, no remap), token colours
- `rbxslicer Design system` (a Migrated Design artifact, https://claude.ai/code/artifact/437730e2-058a-4c85-8776-6bbb5570100a — moved from standalone Claude Design, which closes by 2026-12-14) — the UI's prototype: component library, tokens, icons, and the full click-through app (`project/ui_kits/rbxslicer/`); domain model and 5-mode IA (Workspace / Library / Materials / History / Settings) live in its `project/uploads/mockup/CLAUDE.md`. Read-only via the `Artifact` tool (`action: "list"` with `scope: "files"`, `action: "read"` with a `path`); see `rbxslicer-ui/CLAUDE.md`
- `rbxslicer-printer/docs/robox-serial-protocol.md` — Robox wire protocol reference underpinning `rbxslicer-printer/.../protocol/*`
- `rbxslicer-model/RBXMLIB_FORMAT.md` — `.rbxmlib` format spec: field reference, library-level vs. per-model metadata, companion-file/thumbnail handling, the bundled sample set, known limits
- `rbxslicer-project/RBXPROJ_FORMAT.md` — `.rbxproj` wire-format spec (archive layout, JSON schemas, field tables)
- `rbxslicer-postprocessor/GCODE_POSTPROCESSING.md` — GCode post-processing behavioural spec, ported from the legacy `nouveau` pipeline with keep/fix/drop verdicts per behaviour
- `rbxslicer-postprocessor/PORTING_LEDGER.md` — per-behaviour fidelity record for the port (FIXED/KEPT/DEFERRED/DROPPED, legacy citation, golden-diff impact, pinning test)
- `rbxslicer-macro/PORTING_LEDGER.md` — per-behaviour fidelity record for the macro port (FIXED/KEPT/DROPPED/CHANGED/NON-ISSUE, legacy citation, pinning test)
- `rbxslicer-printprofile/RBXPRINTPROFILE_FORMAT.md` — `.rbxprintprofile` format spec: shape, base/quality-delta merge rule, why settings are keyed by Cura's own setting ids rather than the legacy Robox vocabulary
- `rbxslicer-printprofile/PORTING_LEDGER.md` — per-key fidelity record for the profile migration (FIXED/RENAMED/DROPPED/DEFERRED, legacy citation, pinning test)
- `rbxslicer-material/RBXMATERIAL_FORMAT.md` — `.rbxmaterial` format spec: field reference, the `filamentMultiplier`/`feedRateMultiplier` calibration-scalar semantics and firmware-neutralisation contract, legacy `.roboxfilament` key mapping
- `rbxslicer-printhead/RBXPRINTHEAD_FORMAT.md` — `.rbxprinthead` format spec: field reference, the nozzle/heater/extruder relationship, the `zReductionMm` Jackson getter-name-mangling trap, legacy `.roboxhead` key mapping
- `rbxslicer-printer/RBXPRINTER_FORMAT.md` — `.rbxprinter` printer hardware definition format spec: field reference, model resolution and the case-sensitivity inconsistency, legacy `.roboxprinter` key mapping

## Key Technology

- **Java 25**, **JavaFX 26** (openjfx)
- **Guice 7** — dependency injection
- **Jackson 2.21** — JSON/XML serialization
- **Log4j2 2.25** — logging
- **JSerialComm 2.4** — serial port (printer hardware)
- **ControlsFX**, **JMetro**, **JFXtras** — extended JavaFX controls/theme
- **Batik 1.16** — SVG rendering
- **JUnit 5 (Jupiter)**, **TestFX 4**, **Mockito 5**, **AssertJ** — testing
- **Lombok** — annotation processor (check for `@Data`, `@Builder`, etc.)

## Coding Style

**Indentation:** Tabs, not spaces.

**Braces:** Allman-style for multi-statement blocks. Single-statement `if`/`return` bodies may omit braces when the body is on its own line immediately after the condition.

**Guard clauses:** Prefer early return over nested conditionals. Check preconditions at the top and return/throw immediately.

**Naming conventions:**
- Standard Java: `camelCase` methods/fields, `PascalCase` classes
- `I` prefix for interfaces — `IProject`, `IProjectSettings`
- `A` prefix for abstract classes — `APreference`, `ASimpleBooleanPreference`
- `LOGGER` for the logger field

**Logging:** `private static final Logger LOGGER = LogManager.getLogger();`

**Utility classes:** Declare `final`, provide a private no-arg constructor, use static methods only.

**Jackson serialization:** `@JsonCreator` on the constructor, `@JsonProperty` on constructor parameters. Fields `final` where possible; no setters needed for deserialization.

**FXML controllers:** Declare the controller in FXML with `fx:controller`. Do not use `setController()` in Java — see Legacy Code Notes for why.

**JavaDoc:** On public API methods and interfaces: `@param`, `@return`, `{@code ...}` for inline code references.

**DI:** Constructor injection preferred. Avoid field injection.

## Legacy Code Notes

The `celtech.*` package namespace is legacy. New code goes under `org.openautomaker.*`. When editing files in `celtech.*`, be aware they may have implicit dependencies on static state or singletons that predate Guice integration. The `Savable` interface was recently deleted (visible in current git status) as part of this migration.

## graphify

This project has a knowledge graph at graphify-out/ with god nodes, community structure, and cross-file relationships.

Rules:
- For codebase questions, first run `graphify query "<question>"` when graphify-out/graph.json exists. Use `graphify path "<A>" "<B>"` for relationships and `graphify explain "<concept>"` for focused concepts. These return a scoped subgraph, usually much smaller than GRAPH_REPORT.md or raw grep output.
- If graphify-out/wiki/index.md exists, use it for broad navigation instead of raw source browsing.
- Read graphify-out/GRAPH_REPORT.md only for broad architecture review or when query/path/explain do not surface enough context.
- After modifying code, run `graphify update .` to keep the graph current (AST-only, no API cost).
- **Always run graphify from the repo root** (`cd "$(git rev-parse --show-toplevel)"` first — the working directory persists between Bash calls, so a prior `cd rbxslicer-ui` etc. would otherwise carry over). graphify writes `graphify-out/` into the current directory, so running from a module dir (e.g. `rbxslicer-ui`) creates a stray second graph. There is exactly one `graphify-out/`, at the root. If a nested one appears, delete it.
