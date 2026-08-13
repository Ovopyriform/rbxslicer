# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-curaengine`.

## What This Is

Builds a redistributable CuraEngine for rbxslicer: clones `Ultimaker/CuraEngine` at a pinned ref,
builds it via Conan 2, relocates the resulting binary + shared libs so it carries no
machine-local paths, and packages the result as a `natives-<classifier>` jar (classpath
resources) / `dist-<classifier>` zip (installer consumption), plus a small Java extraction API
(`org.rbxslicer.curaengine.CuraEngineDistribution`). Part of the `rbxslicer-*` reimplementation
(see root `/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Inherits version/plugin
management from `rbxslicer-parent` but is **not listed in its `<modules>`** — a native/Conan build
must not sit in the default `mvn clean install` of the Java reactor. Build standalone.

## Prerequisites

Conan 2.7+, CMake, Ninja (macOS/Linux — Windows uses the VS generator), a C++20 toolchain, git,
JDK 25. macOS also needs `codesign` (Xcode CLT); Linux needs `patchelf`. First run installs the
Ultimaker Conan config (`cura.jinja` profile) automatically if not already present.

## Build Commands

```bash
cd rbxslicer-curaengine
mvn clean install                          # full: clone -> conan build -> relocate -> package -> verify
mvn install -Dcuraengine.ref=5.12.1         # build a different pinned ref
mvn install -Dcuraengine.skipBuild=true     # repackage/re-verify an existing target/dist without rebuilding
mvn verify -Pnative                         # also run CuraEngineSmokeIT against the packaged natives jar
```

A clean build compiles CuraEngine's dependency tree from source where `conancenter` has no
binaries (boost, spdlog, fmt, libpng, onetbb) — ~30-60 minutes on a cold `~/.conan2` cache, fast
once warm. `curaengine.ref` must resolve as a git tag/branch (`git clone --depth 1 --branch`) —
arbitrary SHAs aren't supported by the clone step as written.

## Why `enable_plugins=False`

Built with `enable_arcus=True, enable_plugins=False`. `enable_plugins` pulls in
`curaengine_grpc_definitions` → `grpc/1.54.3`, which fails to compile against modern Clang
(confirmed failure: Xcode 16+/apple-clang 21, `basic_seq.h:474` — Clang's newer
"missing template arg list after template kw" diagnostic, promoted to a hard error, that
grpc/1.54.3's code predates). No compiler-flag workaround exists; it needs either an older
compiler or an upstream grpc bump this pin doesn't have. Arcus alone (protobuf, no grpc) builds
cleanly. Robox only ever drives the `slice` CLI (see `openautomaker/packaging/*/openautomaker-native.properties`
for the actual invocation shape) — plugin/socket-mode support was never functionally required.

If a future CuraEngine ref fixes this upstream, re-enable in both `pom.xml`'s module comment and
`BuildCuraEngine.build()`'s two `enable_plugins` flags together — they're intentionally kept in
sync, not derived from one shared constant, since this is a one-line, rarely-touched build option.

## No prebuilt Conan binaries — why this module compiles from source

`cura-conan2` (the public Ultimaker remote) publishes ~2000 `curaengine/*` recipe *references* but
essentially **no binary packages** for desktop platforms — verified by listing several stable and
`@ultimaker/testing` refs across 5.10.0–5.14.0-alpha: every native os/arch slot is empty; the only
binaries published anonymously are `Emscripten/wasm`. Desktop binaries live in
`cura-private-conan2` (credentialed, not usable here). This is why the module builds from source
rather than `conan install`-ing a prebuilt package.

## Path layout

`target/dist/curaengine/<classifier>/` — the `curaengine/` segment matters: it's what lets the
`natives-<classifier>` jar's classpath resources live at `curaengine/<classifier>/...` instead of
bare `<classifier>/...`, avoiding a collision with any other module that might also use a raw
`<os>-<arch>/` resource prefix. `<classifier>` is `${os.detected.name}-${os.detected.arch}` from
`os-maven-plugin` (`osx`/`windows`/`linux` × `aarch_64`/`x86_64`), matching the naming already used
under `openautomaker-test-environment/src/main/resources/os-specific/`.

## Relocation

The actual point of this module: conan-built binaries carry `LC_RPATH`/`RPATH` entries pointing
into `~/.conan2/...`, unusable off the build machine. `src/build/java/BuildCuraEngine.java` (a
Java 25 single-file-source orchestrator, launched directly by `exec-maven-plugin` — one
implementation for all three OSes, no separate compile step) fixes this per OS:

- **macOS**: recursively resolves the `@rpath` dependency closure by reading each binary's own
  `LC_RPATH` entries (not just the executable's) — necessary because a bundled lib can need a
  *different* rpath dir than the executable for its own transitive deps. Copies every resolved
  dylib alongside the executable, strips the conan-cache rpaths, adds `@executable_path/lib` /
  `@loader_path`, then ad-hoc re-signs everything it touched (`codesign -s -`) — mandatory on
  arm64, or the kernel kills the process after the header edit invalidates the original signature.
- **Linux**: same closure algorithm via `patchelf --print-needed`/`--print-rpath`, then
  `patchelf --set-rpath '$ORIGIN/lib'` (exe) / `'$ORIGIN'` (libs).
- **Windows**: no dependency-walking tool available without extra tooling — bundles every `.dll`
  found anywhere in the Conan deploy tree next to the executable. Over-inclusive but safe: Windows
  resolves DLLs from the executable's own directory first. Not yet run for real (no Windows CI run
  yet — see `.github/workflows/curaengine.yml`); the macOS/Linux paths have.

**What `verify` actually checks, and what it deliberately does not.** The `verify` phase asserts
no `.conan2` string appears in any *load-command* path (`LC_RPATH`/`LC_LOAD_DYLIB` on macOS,
`RPATH`/`DT_NEEDED` resolution on Linux) — that's the real portability property. It does **not**
byte-scan the whole file for `.conan2`: statically-linked protobuf inside `libArcus` bakes in
`__FILE__` source paths from the Conan build tree as inert diagnostic string literals (confirmed
via `strings`), which `strip` does not remove and which are harmless — they're not a runtime
search path, just data. A blanket byte-scan was tried first and produces false positives on every
real Release C++ build that doesn't use `-ffile-prefix-map`; don't reintroduce it.

Empirically confirmed (macOS arm64, this repo): the relocated binary, copied to an unrelated
directory and run with a fully scrubbed environment, executes correctly and reports
`Cura_SteamEngine version 5.13.0`.

## FDM definitions (`fdmprinter.def.json` / `fdmextruder.def.json`)

CuraEngine's `-j`/`-d` flags need a settings schema — the root machine/extruder definitions
declaring every setting CuraEngine understands, with defaults. Bundled alongside the binary at
`definitions/fdmprinter.def.json` (580KB) / `definitions/fdmextruder.def.json` (14KB), sourced
from the `cura_resources/<version>` Conan package on the same `cura-conan2` remote CuraEngine
itself uses — **not** from the legacy `openautomaker` app's `Cura4`/`Cura5` print-profiles trees,
which turned out to be hand-modified forks of upstream anyway (`setting_version` edited, `author`
changed to `"Unknown"`) and aren't a source for this distro.

`cura_resources/<version>` is a single universal Conan package (no os/arch variance — confirmed by
its `package_id` being the empty-settings hash) containing Cura's *entire* desktop-app resource
tree: `res/definitions` (~700 files: the two base schemas plus one `.def.json` per third-party
printer vendor), plus `res/quality`, `res/variants`, `res/meshes`, `res/images`, `res/intent`
(~9958 files, 109MB total when pulled standalone). Only `fdmprinter.def.json` and
`fdmextruder.def.json` are bundled — confirmed self-contained roots (no `"inherits"` key, no
dependency on the other ~700 files), everything else in that tree is Cura's desktop-app UI data,
irrelevant to a bare CuraEngine CLI redistribution.

CuraEngine's own `conanfile.py` declares a `with_cura_resources` option
(`self.requires("cura_resources/" + <version pinned in that clone's conandata.yml>)`), enabled via
`-o "&:with_cura_resources=True"` / `-o "curaengine/*:with_cura_resources=True"` in
`BuildCuraEngine.build()`'s two conan calls, alongside `enable_arcus`/`enable_plugins`. Confirmed
by reading `package()`/`deploy()`/`CMakeLists.txt`: enabling the option only adds
`cura_resources` to the Conan dependency *graph* (landing it in the `full_deploy` tree at
`.../cura_resources/<version>/res/definitions/...`) — nothing in CuraEngine's own build copies it
anywhere, so `BuildCuraEngine.relocate()`'s `copyDefinitions()` does that itself, the same
`findFile`+copy pattern already used for the executable and `LICENSE`. The resolved
`cura_resources` version — read back from that deploy path, not re-parsed from `conandata.yml` —
is recorded as `manifest.properties`' `curaResourcesVersion` field, so it tracks
`-Dcuraengine.ref` overrides automatically with no extra pom property.

**No LICENSE ships inside the `cura_resources` Conan package** (confirmed — only `res/`,
`conaninfo.txt`, `conanmanifest.txt`). Flag alongside the existing CuraEngine-AGPL note: these
definition files are part of Ultimaker's `Cura` repo, not `CuraEngine`'s — worth confirming
attribution/licensing terms before wider redistribution, since they aren't covered by the
`LICENSE` file already bundled from the CuraEngine package.

Real-slice proof (manual, not part of the automated tests — see Verification in the plan): run
against `tests/integration/resources/cube.stl` from the CuraEngine source clone with only
`-s extruder_nr=0` supplied. The bundled `fdmprinter.def.json` schema loaded, default values
registered, and the engine processed walls/skins/infill across all 98 layers before erroring on
`roofing_layer_count` having no value — expected given how few settings were explicitly supplied,
not a defect in the bundled file. Real production use needs a caller to build a fully resolved
`-j` file (all engine settings given explicit values), same as the legacy `SlicerTask.java` did
via `fdmprinter_robox.def.json` — that resolved-settings pipeline is a future consumer's job, not
this module's (see Out of scope).

## Java API (`org.rbxslicer.curaengine`)

- `CuraEngineDistribution.isAvailable()` / `.resolve()` / `.manifest()` / `.resolveDefinitionsDir()`
  — the public surface. `resolve()` extracts the bundled `curaengine/<classifier>/` classpath
  resource tree to `~/.rbxslicer/curaengine/<version>-<classifier>/` on first use (skipped on
  subsequent calls via a `.extracted` marker file), or honours the `curaengine.home` system
  property as a direct override (bypasses extraction entirely — points straight at an existing
  relocated dist dir). `resolveDefinitionsDir()` is just `resolve().getParent().resolve("definitions")`
  — a named accessor instead of every consumer hardcoding `"definitions"` as a magic string.
- `CuraEngineManifest` — parsed `manifest.properties` (version, commit, classifier, arcus/plugins
  flags, `curaResourcesVersion`, build date), written by `BuildCuraEngine`'s relocate phase.
- Package-visible 2-/3-arg overloads (`resolve(classifier, loader, cacheRoot)`, etc.) are the test
  seam — same convention `rbxslicer-printer` uses for its package-visible test constructor. Needed
  because this module's own tests run before its own `natives-<classifier>` jar exists in the same
  build (it's produced later, in `package`), so `CuraEngineDistributionTest` drives these directly
  against a synthetic `curaengine/<classifier>/...` tree on a throwaway `URLClassLoader`.
  `CuraEngineSmokeIT` (native profile only) is the one test that *does* use the real thing — it
  points a `URLClassLoader` straight at this build's own just-packaged natives jar (path/classifier
  passed in via failsafe `systemPropertyVariables`, see `pom.xml`) and runs the extracted binary.

## CI

`.github/workflows/curaengine.yml` — matrix over `macos-14`/`macos-13`/`windows-latest`/`ubuntu-latest`,
manual dispatch (`curaengine_ref` input) or `curaengine-v*` tag push. Not run on every push (build
cost). Conan cache keyed on classifier + ref. Only the macOS leg has actually been run/verified as
of module creation — treat the Linux/Windows legs as implemented-but-unverified until a real CI run
confirms them (`patchelf` availability, Windows DLL-bundling approach).
