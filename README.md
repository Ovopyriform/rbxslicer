# rbxslicer

Desktop slicer and printer host for Robox 3D printers. Load models onto a print bed, slice them with CuraEngine, post-process the output into Robox-executable GCode, and send it to a printer over USB or through a Root server.

rbxslicer is a Swing/AWT shell hosting an embedded Chromium browser (JCEF on JetBrains Runtime) that renders a Lit.js web UI. Everything behind the UI is a set of small Java libraries, each with its own file format and JPMS module.

## Features

- Printer discovery and communication: USB serial and Root-server (network) paths, including print jobs
- Libraries for materials, print heads, print profiles, printers, and 3D models, each with a bundled default set and per-user additions
- Project files (`.rbxproj`): printer and profile references, model placement tree, one cached slice
- STL and OBJ import, multi-part separation, and bed arrangement by real model shadow
- Slice pipeline: project → CuraEngine → post processor → GCode written back into the project
- Redistributable CuraEngine build, bundled JetBrains Runtime, and a native installer per OS

## Prerequisites

- Apache Maven 3.9.0+
- JDK 25
- Node.js and npm (builds the web UI)
- A `jbr_jcef` build of JetBrains Runtime for JDK 25, registered in `~/.m2/toolchains.xml` with vendor `jetbrains` and version `25`. `rbxslicer-ui/pom.xml`'s `jbr.home` property must point at the same path.
- To build CuraEngine: Conan 2.7+, CMake, Ninja, a C++20 toolchain, and git

Only macOS aarch64 has been built and run so far. The macOS installer is unsigned (ad hoc).

## Building

Build the whole product from `rbxslicer/`. The reactor orders every module, including CuraEngine and the bundled JVM:

```bash
cd rbxslicer
mvn install -Dcuraengine.skipBuild=true   # reuse an existing CuraEngine build
mvn clean install                         # from scratch; recompiles CuraEngine (30-60 min cold)
mvn -pl . clean install                   # package only, against what is already in ~/.m2
```

Output lands in `rbxslicer/target/package/`: the app in `image/`, the installer (`.dmg`, `.msi`, or `.deb` for the host OS) in `installer/`.

To build only the Java libraries and UI:

```bash
cd rbxslicer-build
mvn clean install
```

`rbxslicer-curaengine` and `rbxslicer-jvm` are not part of that aggregator because they are native and download-heavy. Build them standalone, or use the `rbxslicer/` reactor.

## Running

```bash
cd rbxslicer-ui
mvn exec:exec          # launch the app
mvn -Pnative exec:exec # same, with the locally built CuraEngine so Slice works
```

Run the web UI against a Vite dev server:

```bash
cd rbxslicer-ui/ui && npm run dev
# then launch the app with -Ddev.ui.url=http://localhost:5173
```

Most library modules also ship a Swing debug harness (`mvn exec:exec` in the module directory).

## Modules

| Module | Purpose |
|---|---|
| `rbxslicer-build` | Shared version and plugin management, plus the build aggregator for the library modules |
| `rbxslicer-printer` | Printer discovery, serial and Root comms, Robox packet protocol, print jobs, `.rbxprinter` definitions |
| `rbxslicer-material` | Material (filament) library, `.rbxmaterial` format, favourites |
| `rbxslicer-printhead` | Print head library, `.rbxprinthead` format |
| `rbxslicer-printprofile` | Print profile library, `.rbxprintprofile` format keyed by Cura setting ids, CuraEngine and post-processor adapters |
| `rbxslicer-model` | 3D model library, `.rbxmlib` format, favourites |
| `rbxslicer-project` | Project files, `.rbxproj` format, per-printer project registry |
| `rbxslicer-mesh` | STL and OBJ readers, mesh separation, bed placement, bed arrangement |
| `rbxslicer-postprocessor` | Rewrites sliced Cura GCode into Robox-executable GCode |
| `rbxslicer-macro` | Bundled GCode macro catalog and resolver |
| `rbxslicer-curaengine` | Builds a redistributable CuraEngine and provides the Java client for it |
| `rbxslicer-workflow` | Slice-pipeline orchestrator |
| `rbxslicer-jvm` | Bundled JetBrains Runtime for the installer |
| `rbxslicer-ui` | Swing/AWT shell, JCEF browser, Lit.js web UI |
| `rbxslicer` | The distributable: aggregates everything and packages it with `jpackage` |

## Architecture

```
Swing/AWT shell (window, native menus, tray, settings)
  └─ JCEF browser panel (embedded Chromium)
      └─ Lit.js + Vite web UI
```

Java and the web layer talk over a narrow JSON bridge (`AppBridge` / `BridgeContract`). The slice pipeline flows through the libraries in order:

```
rbxslicer-project + rbxslicer-mesh
  → rbxslicer-printprofile / -material / -printhead
  → rbxslicer-curaengine (Arcus)
  → rbxslicer-postprocessor (+ rbxslicer-macro)
  → gcode → rbxslicer-printer
```

Dependency injection uses avaje-inject (compile-time wiring). Each open project runs on its own thread.

## File formats

| Extension | Holds |
|---|---|
| `.rbxproj` | Project |
| `.rbxmlib` | Model library |
| `.rbxmaterial` | Material |
| `.rbxprinthead` | Print head |
| `.rbxprintprofile` | Print profile |
| `.rbxprinter` | Printer definition |

Format specs live beside each module, for example `rbxslicer-project/RBXPROJ_FORMAT.md`.

## Key technologies

| Concern | Library |
|---|---|
| Runtime | Java 25, JetBrains Runtime (JCEF) |
| Shell | Swing/AWT |
| Web UI | Lit 3, Vite 6 |
| DI | avaje-inject |
| Serial comms | jSerialComm |
| JSON | Jackson |
| Slicing | CuraEngine 5 |
| Testing | JUnit 5, Mockito, AssertJ |

## Documentation

- `CLAUDE.md`: detailed build, module, and design notes
- `rbxslicer-ui/jcef-lit-architecture.md`: UI architecture rules and bridge contracts
- `rbxslicer/COORDINATES.md`: coordinate system and rotation conventions
- Each module's own `CLAUDE.md` and format spec

## License

GPL-3.0. See [LICENSE](LICENSE).
