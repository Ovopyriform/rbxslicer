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
it.

## Build Commands

```bash
cd rbxslicer-occt
mvn clean install                    # conan + cmake -> stage -> natives jar -> verify
mvn install -Docct.skipBuild=true    # repackage/re-verify an existing target/dist
```

The first build compiles OCCT and its dependencies from source (conancenter has no binaries); a few
minutes on a fast machine, then cached in `~/.conan2`.

The module `<version>` is the OCCT release (`opencascade/<version>`), passed to `conanfile.py` as the
`user.rbxslicer:occt_version` conf. Bumping it also means `rbxslicer-build`'s
`rbxslicer-occt.version`.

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
directory: a rebuild under the same version is picked up.

`verify`: only system libraries linked (macOS, Linux; not checked on Windows), `minos 13.0` on macOS,
`--version` from a scrubbed environment, and a cube tessellates to 12 triangles. Behaviour is tested
in `rbxslicer-mesh` (`mvn verify -Pnative`).

## Limits

- Only macOS (aarch64, x86_64) has been built and run. Linux/Windows paths are written, unverified.
- No universal macOS build.
- A STEP assembly split across several files (external references) is not followed: the helper sees
  one stream, with no directory to look in.
