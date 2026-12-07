# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-occt`.

## What This Is

Builds `step2mesh`, the native helper `rbxslicer-mesh`'s `StepMeshReader` runs to tessellate STEP
files, statically linked against OpenCASCADE (OCCT, LGPL-2.1 with exception), and packages it as a
`natives-<classifier>` jar (`occt/<classifier>/{step2mesh,manifest.properties,licenses/}`). No Java
sources or API: the consumer finds the helper on the classpath itself, so nothing depends on this
module at compile or unit-test time. Not in `rbxslicer-build`'s `<modules>` (native build); it is in
the `rbxslicer/` aggregator.

## Prerequisites

Conan 2, CMake, Ninja (macOS/Linux), a C++17 toolchain, JDK 25; macOS also `codesign`/`strip`.
The `python3` first on `PATH` must be 3.10 or newer: building freetype from source runs Meson with
it. Windows: Visual Studio with the "C++ CMake tools for Windows" component, and a `CONAN_HOME`
without spaces — see "Windows specifics".

## Build Commands

```bash
cd rbxslicer-occt
mvn clean install                    # conan + cmake -> stage -> natives jar -> verify
mvn install -Docct.skipBuild=true    # repackage/re-verify an existing target/dist
```

The first build compiles OCCT and its dependencies from source (conancenter has no binaries); a few
minutes on a fast machine (~43 minutes cold on Windows), then cached in `~/.conan2`
(or `CONAN_HOME`).

The module `<version>` is the OCCT release (`opencascade/<version>`), passed to `conanfile.py` as the
`user.rbxslicer:occt_version` conf. Bumping it also means `rbxslicer-build`'s
`rbxslicer-occt.version`.

## Windows specifics

Confirmed by a real local build (Windows 10, Visual Studio Community 2026, x86_64): `verify` passes
(`cube -> 1 part, 12 triangles`), and `rbxslicer-mesh`'s `StepMeshReaderIT` (`mvn verify -Pnative`) is
green against it. That module's `readsAFileWhoseNameNoCommandLineCouldCarryAsIs` cannot run on Windows:
its file name contains `"`, which Windows forbids.

- **`CONAN_HOME` must not contain a space.** Same trap as `rbxslicer-curaengine` (see its "Windows
  specifics"): with the default `~/.conan2` under `C:\Users\First Last`, the meson-built
  dependencies (pkgconf, freetype) fail. Set a user-level `CONAN_HOME` (e.g. `C:\conan2`); a shell
  opened before it was set still falls back to `~/.conan2`.
- **CMake need not be on `PATH`.** `BuildOcct` passes `tools.cmake.cmaketoolchain:generator=Ninja`
  to `conan install`: only with a non-VS generator does conan activate the VS developer environment
  (`conanvcvars.bat`) for each dependency build. Under the VS generator nothing puts VS's bundled
  CMake on `PATH`, and the brotli build fails with `'cmake' is not recognized`. The helper's own
  configure/build then runs from a generated `target/occt-build/build-step2mesh.bat`, which
  `call`s `conanbuild.bat` first for the same reason.
- **`NoDefaultCurrentDirectoryInExePath` must be unset.** tcl's nmake build runs the `nmakehlp.exe`
  it just built from the current directory; with that variable set (Claude Code sets it in its own
  shells) it fails with `'nmakehlp' is not recognized` then `rules.vc(1054) : fatal error U1023`.
  An ordinary shell does not set it.
- **Time:** ~43 minutes cold on the confirming machine (OCCT alone is ~5900 compile steps), then
  cached in `CONAN_HOME`.
- **The VC++ runtime DLLs ship beside the helper.** `step2mesh.exe` imports the OS DLLs
  (`KERNEL32`, `ADVAPI32`, `USER32`, `WSOCK32`), the Windows 10+ UCRT (`api-ms-win-crt-*`), and the
  Visual C++ runtime (`MSVCP140.dll`, `VCRUNTIME140.dll`, `VCRUNTIME140_1.dll`). The `default`
  profile has `compiler.runtime=dynamic`, and the runtime belongs to the VC++ Redistributable, not
  to Windows. So `stage` copies every runtime DLL the helper imports, transitively, from the
  redistributable of the Visual Studio that built it. The source is
  `VC\Redist\MSVC\<default redist version>\x64\Microsoft.VC145.CRT`, found with `vswhere`; the
  imports come from `dumpbin /dependents`. The copied names go into `manifest.properties`'
  `libraries`. `rbxslicer-mesh`'s `StepHelper` extracts those DLLs beside the helper. Windows
  loads a DLL from the executable's own directory before System32, so an older runtime installed on
  a user's machine cannot shadow the bundled one. That matters because the runtime must be at
  least the build toolset's version (14.52 here). Same approach as `rbxslicer-curaengine`. The
  code (`BuildOcct`'s "Windows: VC++ runtime" section) is repeated in `BuildCuraEngine`.
  Static linking (`compiler.runtime=static`) was the alternative; it means a cold rebuild of every
  dependency.

## Layout

- `src/main/cpp/step2mesh.cpp` — the helper. `step2mesh <linear mm> <angular rad>` (STEP on stdin,
  mesh on stdout) or `--version`. No path is passed in, so file names meet no platform's argument
  encoding or quoting. OCCT prints to stdout, so the helper points fd 1 at stderr and writes the mesh
  to a duplicate of the original. Output format is documented at the top of the file and decoded by
  `rbxslicer-mesh`'s `StepMeshStream`; change the invocation or format together with `StepHelper` /
  `StepMeshStream`, `BuildOcct#verify` and the two test fakes. One part per solid, then per shell outside a solid, then the loose
  faces; assembly placements applied; names from the product, else the instance. Unnamed products
  written by OCCT-based CAD may carry its generic "Open CASCADE STEP translator ..." name.
- `src/build/java/BuildOcct.java` — `build | package | verify`, single-file Java like
  `BuildCuraEngine` (whose `run`/minos helpers it repeats — duplication to clean up if a third
  native module appears).
- `src/test/resources/cube.step` — `verify`'s input.

`manifest.properties` carries the helper's `sha256`, which names `rbxslicer-mesh`'s extraction
directory: a rebuild under the same version is picked up. It also carries `libraries`, the
comma-separated DLLs shipped beside the helper (Windows only; empty elsewhere).

`verify`: only system libraries linked (macOS, Linux), `minos 13.0` on macOS, `--version` from a
scrubbed environment, and a cube tessellates to 12 triangles. On Windows: every DLL the helper and
its bundled DLLs import is either bundled or part of Windows. A VC++ runtime DLL counts as missing
even if the build machine has one in System32. `libraries` must list exactly the DLLs shipped.
Behaviour is tested in `rbxslicer-mesh` (`mvn verify -Pnative`).

## Limits

- Built and run: macOS (aarch64, x86_64) and Windows x86_64 (local build only, `verify` only).
  The Linux path is written, unverified.
- No universal macOS build.
- A STEP assembly split across several files (external references) is not followed: the helper sees
  one stream, with no directory to look in.
