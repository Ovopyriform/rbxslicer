# rbxslicer

Desktop slicer and printer host for Robox 3D printers.

Put models on the print bed, slice them with CuraEngine, and send the result to a printer over USB or
through a Root server. rbxslicer rewrites CuraEngine's output into GCode the Robox firmware can run,
including valve control for Robox's valved nozzles, and keeps the slice with the project, so a
project can be reopened and printed without slicing again.

## What it does

**Workspace.** Each printer has its own workspace with three views:

- **Prepare**: import STL, OBJ and STEP models, move, rotate and scale them on a model of the
  printer's own bed, group them, and arrange them automatically by their real footprint. A file
  holding several separate parts is imported as a group of parts.
- **Preview**: inspect the sliced toolpath layer by layer before printing.
- **Monitor**: printer status, head and bed temperatures, installed head and reels, the live GCode
  log, the camera, and the current print job (pause, resume, cancel).

**Printers.** Robox printers are found automatically, connected by USB or on the network through
a Root server. Each printer keeps its own list of projects.

**Slicing.** Projects are sliced with CuraEngine 5 using the selected print profile, material and
print head. Slicing a project leaves every other project free to edit.

**Libraries.** Models, materials, print heads and print profiles each come with a bundled set,
can be extended with your own, and can be marked as favourites.

## Platforms

Tested on macOS (Apple silicon and Intel) and Windows (Intel). Installers: `.dmg` on macOS, `.msi`
on Windows, `.deb` on Linux (Linux not yet tested). The macOS installer is unsigned (ad hoc).

## File formats

The installer registers these file types with the application.

| Extension | Holds | Spec |
|---|---|---|
| `.rbxproj` | A project: printer and profile choice, placed models, cached slice | [RBXPROJ_FORMAT.md](rbxslicer-project/RBXPROJ_FORMAT.md) |
| `.rbxmlib` | A model library | [RBXMLIB_FORMAT.md](rbxslicer-model/RBXMLIB_FORMAT.md) |
| `.rbxmaterial` | A material (filament) | [RBXMATERIAL_FORMAT.md](rbxslicer-material/RBXMATERIAL_FORMAT.md) |
| `.rbxprinthead` | A print head | [RBXPRINTHEAD_FORMAT.md](rbxslicer-printhead/RBXPRINTHEAD_FORMAT.md) |
| `.rbxprintprofile` | A print profile | [RBXPRINTPROFILE_FORMAT.md](rbxslicer-printprofile/RBXPRINTPROFILE_FORMAT.md) |
| `.rbxprinter` | A printer hardware definition | [RBXPRINTER_FORMAT.md](rbxslicer-printer/RBXPRINTER_FORMAT.md) |

Opening a `.rbxproj` or `.rbxmlib` opens it in the app. The other four are not importable yet.

## How it works

rbxslicer is a Java desktop application: a Swing window hosting an embedded Chromium browser (JCEF,
on JetBrains Runtime) that renders a Lit web UI. Behind the UI sit small Java libraries, one per
concern: printers, materials, print heads, print profiles, models, projects, meshes, GCode macros,
post-processing, and the slice pipeline that joins them. See [ARCHITECTURE.md](ARCHITECTURE.md).

## Building

| To | Read |
|---|---|
| Build the whole product and its installer | [rbxslicer/README.md](rbxslicer/README.md) |
| Set up a development machine, build and run the app | [rbxslicer-ui/README.md](rbxslicer-ui/README.md) |
| Build CuraEngine | [rbxslicer-curaengine/README.md](rbxslicer-curaengine/README.md) |
| Build the STEP import helper | [rbxslicer-occt/README.md](rbxslicer-occt/README.md) |
| Build the bundled Java runtime | [rbxslicer-jvm/README.md](rbxslicer-jvm/README.md) |
| Work on the code | [CONTRIBUTING.md](CONTRIBUTING.md) |

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md): modules, layers, slice pipeline, technologies
- [rbxslicer-ui/jcef-lit-architecture.md](rbxslicer-ui/jcef-lit-architecture.md): UI architecture rules and the Java/web bridge
- [rbxslicer/COORDINATES.md](rbxslicer/COORDINATES.md): coordinate system and rotation conventions
- [rbxslicer-workflow/SLICE_WORKFLOW.md](rbxslicer-workflow/SLICE_WORKFLOW.md): the slice pipeline
- [rbxslicer-postprocessor/GCODE_POSTPROCESSING.md](rbxslicer-postprocessor/GCODE_POSTPROCESSING.md): Robox GCode post-processing
- [rbxslicer-printprofile/PRINT_PROFILES.md](rbxslicer-printprofile/PRINT_PROFILES.md): what the bundled print profiles set
- [rbxslicer-printer/docs/robox-serial-protocol.md](rbxslicer-printer/docs/robox-serial-protocol.md): Robox wire protocol
- [rbxslicer-ui/BED_MODELS.md](rbxslicer-ui/BED_MODELS.md): print bed models in the Prepare view

## License

GPL-3.0. See [LICENSE](LICENSE).
