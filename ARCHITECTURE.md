# Architecture

rbxslicer is a Java 25 desktop application built as a set of Maven modules, each a JPMS module
under `org.rbxslicer`. The UI is a web page rendered by an embedded browser; everything behind it
is plain Java libraries.

## Layers

```
Swing/AWT shell (window, native menus, tray, settings)
  └─ JCEF browser panel (embedded Chromium)
      └─ Lit + Vite web UI (every visual component)
```

The shell runs on JetBrains Runtime, whose built-in JCEF provides the browser. Java and the web UI
talk over a narrow JSON bridge (`AppBridge` / `BridgeContract`); no layer reaches into another's
domain. The rules are in [rbxslicer-ui/jcef-lit-architecture.md](rbxslicer-ui/jcef-lit-architecture.md).

## Modules

| Module | Purpose |
|---|---|
| [`rbxslicer-printer`](rbxslicer-printer) | Printer discovery, USB serial and Root-server comms, Robox packet protocol, print jobs, `.rbxprinter` definitions |
| [`rbxslicer-material`](rbxslicer-material) | Material (filament) library, `.rbxmaterial` format, favourites |
| [`rbxslicer-printhead`](rbxslicer-printhead) | Print head library, `.rbxprinthead` format |
| [`rbxslicer-printprofile`](rbxslicer-printprofile) | Print profile library, `.rbxprintprofile` format keyed by Cura setting ids |
| [`rbxslicer-model`](rbxslicer-model) | Model library, `.rbxmlib` format, favourites |
| [`rbxslicer-project`](rbxslicer-project) | Project files, `.rbxproj` format, per-printer project registry |
| [`rbxslicer-mesh`](rbxslicer-mesh) | STL, OBJ and STEP readers, mesh separation, bed placement and arrangement |
| [`rbxslicer-macro`](rbxslicer-macro) | Bundled Robox GCode macros and their resolver |
| [`rbxslicer-postprocessor`](rbxslicer-postprocessor) | Rewrites CuraEngine GCode into Robox-executable GCode |
| [`rbxslicer-workflow`](rbxslicer-workflow) | The slice pipeline, joining the libraries above |
| [`rbxslicer-ui`](rbxslicer-ui) | Swing shell, JCEF browser, Lit web UI; the application entry point |
| [`rbxslicer-curaengine`](rbxslicer-curaengine) | Native: builds a redistributable CuraEngine, plus its Java client |
| [`rbxslicer-occt`](rbxslicer-occt) | Native: builds `step2mesh`, the STEP tessellator, on OpenCASCADE |
| [`rbxslicer-jvm`](rbxslicer-jvm) | Packages the JetBrains Runtime the app ships with |
| [`rbxslicer-build`](rbxslicer-build) | Shared versions and plugins; aggregator for the libraries and `rbxslicer-ui` |
| [`rbxslicer`](rbxslicer) | The distributable: builds everything and packages it with `jpackage` |

The three native modules (`rbxslicer-curaengine`, `rbxslicer-occt`, `rbxslicer-jvm`) are not in
`rbxslicer-build`'s aggregator, because they compile C++ or download large runtimes. The
`rbxslicer` reactor includes them.

Each module has its own `CLAUDE.md` with design notes and current status, and a format spec or
behavioural spec where it owns one.

## Slice pipeline

```
rbxslicer-project + rbxslicer-mesh (+ rbxslicer-occt for STEP)
  → rbxslicer-printprofile / -material / -printhead
  → rbxslicer-curaengine (Arcus protocol)
  → rbxslicer-postprocessor (+ rbxslicer-macro)
  → GCode, saved into the .rbxproj
  → rbxslicer-printer
```

`rbxslicer-workflow` runs it. See [SLICE_WORKFLOW.md](rbxslicer-workflow/SLICE_WORKFLOW.md) and
[GCODE_POSTPROCESSING.md](rbxslicer-postprocessor/GCODE_POSTPROCESSING.md).

All geometry uses one right-handed, Z-up frame, with no conversion anywhere in the pipeline: see
[rbxslicer/COORDINATES.md](rbxslicer/COORDINATES.md).

## Design choices

- **Dependency injection** uses avaje-inject: beans are wired at compile time, with no runtime
  reflection. `rbxslicer-ui`'s `App.main` is the composition root.
- **One thread per open project.** Every action on a project (edit, save, read) runs on that
  project's own thread, so projects never wait on one another. Slices run on a shared pool against
  a copy of the saved project; a project that is slicing rejects edits until it finishes.
- **No JavaFX.** Async work uses `java.util.concurrent`; debug harnesses are Swing.
- **Legacy formats are migrated once, not read at runtime.** Bundled materials, heads, profiles and
  macros were converted from the legacy catalogs by one-time tools and committed. Where a module
  ports legacy behaviour (`rbxslicer-postprocessor`, `-macro`, `-printprofile`, `-workflow`), its
  `PORTING_LEDGER.md` records what was kept, fixed or dropped.

## Technologies

| Concern | Library |
|---|---|
| Runtime | Java 25, JetBrains Runtime with JCEF |
| Shell | Swing/AWT |
| Web UI | Lit 3, Vite 6 |
| Dependency injection | avaje-inject |
| Serial comms | jSerialComm |
| JSON | Jackson |
| Slicing | CuraEngine 5 |
| STEP import | OpenCASCADE |
| Packaging | jpackage |
| Testing | JUnit 5, Mockito, AssertJ; `@web/test-runner` with Playwright for the web UI |
