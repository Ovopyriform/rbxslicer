# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-curaengine`.

## What This Is

Builds a redistributable CuraEngine for rbxslicer: clones `Ultimaker/CuraEngine` at a pinned ref,
builds it via Conan 2, relocates the resulting binary + shared libs so it carries no
machine-local paths, and packages the result as a `natives-<classifier>` jar (classpath
resources) / `dist-<classifier>` zip (installer consumption), plus a small Java extraction API
(`org.rbxslicer.curaengine.CuraEngineDistribution`). Part of the `rbxslicer-*` reimplementation
(see root `../CLAUDE.md`). Inherits version/plugin
management from `rbxslicer-build` but is **not listed in its `<modules>`** — a native/Conan build
must not sit in the default `mvn clean install` of the Java reactor. Build standalone.

## Prerequisites

Conan 2.7+, CMake, Ninja, a C++20 toolchain, git, JDK 25. macOS also needs `codesign` (Xcode
CLT); Linux needs `patchelf`. First run installs the Ultimaker Conan config (`cura.jinja` profile)
automatically if not already present — into `$CONAN_HOME` if set, else `~/.conan2`.

### Windows specifics

Confirmed by a real local build (Windows 10, Visual Studio Community 2026, x86_64), including
`mvn verify -Pnative`:

- **Conan 2.35+ for Visual Studio 2026.** VS 2026's compiler is `msvc` 195; Conan 2.7.1 does not
  know that version and fails `conan profile detect`/settings validation. 2.35.0 works.
- **`CONAN_HOME` must not contain a space.** With the default `~/.conan2` under a user folder like
  `C:\Users\First Last`, every meson-built dependency (pkgconf) fails: conancenter's meson recipe
  writes an unquoted `python %~dp0/meson.py` wrapper. Set a user-level `CONAN_HOME` (e.g.
  `C:\conan2`); `BuildCuraEngine.ensureConanConfig()` honours it. A shell without it silently
  falls back to `~/.conan2` — an empty cache, so a full cold rebuild (or the meson failure).
- **CMake need not be on `PATH`.** Conan's `conanvcvars.bat` activates the VS developer environment,
  which puts VS's bundled CMake (the "C++ CMake tools for Windows" component) on `PATH` for the
  build. The generator is Ninja (`tools.cmake.cmaketoolchain:generator=Ninja`), same as
  macOS/Linux; Conan builds its own `ninja` as a tool requirement.
- **Disk:** a cold build fills the Conan cache to ~2 GB, plus temporary build folders. A full
  drive fails mid-`conan` with `OSError: [WinError 112] There is not enough space on the disk`.
- **Time:** ~13 minutes cold on the confirming machine (far faster than the macOS estimate below).
- **Output:** `CuraEngine.exe` + `Arcus.dll`, `polyclipping.dll`, `tbb12.dll`, `tbbbind_2_5.dll`,
  `tbbmalloc.dll`, `tbbmalloc_proxy.dll` (see "Relocation" for how the DLLs are picked), plus the
  VC++ runtime they import: `msvcp140.dll`, `msvcp140_atomic_wait.dll`, `vcruntime140.dll`,
  `vcruntime140_1.dll`.
- **The VC++ runtime ships in the dist.** Every binary above links the VC++ runtime dynamically
  (`compiler.runtime=dynamic`). The runtime belongs to the VC++ Redistributable, not to Windows, so
  without it in the dist CuraEngine does not start on a machine lacking the redistributable.
  `relocate` copies every runtime DLL the dist's binaries import, transitively (`dumpbin
  /dependents`). The source is the redistributable of the Visual Studio that built them
  (`VC\Redist\MSVC\<default redist version>\x64\Microsoft.VC145.CRT`, found with `vswhere`). The
  executable's own directory is searched before System32, so an older runtime installed on a user's
  machine cannot shadow it. Same code as `rbxslicer-occt`'s `BuildOcct` ("Windows: VC++ runtime").
- **Extraction cache:** `CuraEngineDistribution` reuses `~/.rbxslicer/curaengine/<version>-<classifier>/`
  once its `.extracted` marker exists. An extraction made before the runtime was bundled never
  gains the DLLs; delete that directory once.
- **`mvn verify` reruns the build.** Like `install`, it runs clone/`conan build`/relocate; pass
  `-Dcuraengine.skipBuild=true` to only run the smoke IT against an existing `target/dist`.

## Build Commands

```bash
cd rbxslicer-curaengine
mvn clean install                          # full: clone -> conan build -> relocate -> package -> verify
mvn install -Dcuraengine.skipBuild=true     # repackage/re-verify an existing target/dist without rebuilding
mvn verify -Pnative                         # also run CuraEngineSmokeIT against the packaged natives jar
mvn install -Dcuraengine.universal=true     # macOS only: arm64+x86_64 lipo-merged build, classifier osx-universal
```

A clean build compiles CuraEngine's dependency tree from source where `conancenter` has no
binaries (boost, spdlog, fmt, libpng, onetbb) — ~30-60 minutes on a cold `~/.conan2` cache, fast
once warm. The module `<version>` *is* the CuraEngine ref (there is no separate `curaengine.ref`
property, so no `-D` override — to build another release, change the version, plus
`rbxslicer-build`'s `rbxslicer-curaengine.version`). It must resolve as a git tag/branch
(`git clone --depth 1 --branch`) — arbitrary SHAs aren't supported by the clone step as written.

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
  resolves DLLs from the executable's own directory first. The VC++ runtime DLLs, which are not in
  the deploy tree, are then added from Visual Studio's redistributable (see "Windows specifics").
  Confirmed by a local Windows build: the relocated `CuraEngine.exe` runs and passes
  `CuraEngineSmokeIT` (`mvn verify -Pnative`). On Windows `verify` also requires every DLL a binary
  in the dist imports to be bundled or part of Windows, with a VC++ runtime DLL always counted as
  missing unless bundled. The smoke test alone cannot show that: the build machine has the runtime
  in System32.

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
`Cura_SteamEngine version 5.14.1`.

## Universal macOS build (opt-in: `-Dcuraengine.universal=true`)

For the macOS universal app (see `rbxslicer-jvm`). **Off by default** — without the flag every OS,
macOS included, builds host-arch only (`osx-aarch_64` / `osx-x86_64`), with one macOS change: the
`os.version=13.0` pin below applies to the thin build too. The flag is ignored with a log line off macOS.

The flag does three things: the `universal` profile in `pom.xml` (needs the flag **and** macOS)
sets `curaengine.classifier=osx-universal`; `BuildCuraEngine` (new 8th arg) runs the conan
create/install **once per arch** (`-s:h arch=armv8|x86_64 -s:h os.version=13.0`, deploying into
`target/deploy-<arch>/`); and `relocate` relocates each into `target/dist-thin/<arch>/` (the
unchanged `relocateMac` — `otool`/`install_name_tool` don't care about arch) then `mergeUniversal`s
them. The orchestrator throws if the flag and the classifier disagree (e.g. an explicit
`-Dcuraengine.classifier=osx-aarch_64` alongside the flag).

Two thin builds plus `lipo` rather than Conan's single-pass multi-arch mode, which only
`CMakeToolchain` supports and every dependency recipe would have to cooperate with. Same shape as
`rbxslicer-jvm`'s `BuildJvm.merge`, and as strict: a Mach-O must be single-arch (`arm64` / `x86_64`
respectively — catches a cross-build that silently produced the host arch) and is `lipo -create`d;
every other file (definitions, LICENSE) must be byte-identical; a file on one side only fails the
build; all offenders are listed together. Merged files are re-signed ad hoc (`lipo` output has no
valid signature; arm64 refuses to run it). The manifest is written once, after the merge (it carries a
build date, so the thin copies could never match).

**`os.version=13.0` is pinned for every macOS build, thin and universal** (`-s:h os.version=13.0`;
Linux/Windows untouched). 13.0 is the minimum macOS for a CuraEngine 5 build — above the bundled
JBR's `minos 11.0`, so CuraEngine sets the floor for the app. Before the pin there was no
`os.version`, so Conan targeted the host SDK: the old `osx-aarch_64` binary and all its dylibs have
`minos 26.0` (confirmed with `otool -l`), i.e. they only run on macOS 26+. Changing `os.version`
changes every dependency's package_id, so the first build after the pin is a **cold rebuild of the
whole dependency tree** (~30-60 min thin, ~1-2h universal, as both arches build; fast once warm), and
the pre-pin `~/.conan2` packages are no longer reused.

**Every macOS Conan call also passes `-c tools.build:cxxflags=["-DMETA_NO_STD_FORWARD_DECLARATIONS"]`**
(`MAC_CXX_FLAGS`; thin and universal). Without it `curaengine` itself fails to compile against the
Xcode 27 SDK's libc++ (clang 21): range-v3 0.12.0's `meta.hpp` forward-declares `std::pair`/`std::hash`
on Apple clang → `error: redefinition of 'pair' as different kind of symbol`. The define is the
header's own opt-out. It is a compiler flag, not a `package_id` input, so it does not trigger extra
dependency rebuilds, and a Conan cache clear does not fix this error. Confirmed by recompiling a
failing TU (`GCodePathConfig.cpp`) with the define; the full Conan build with the conf was not run.
Drop it if a newer range-v3 (or an older SDK) makes it unnecessary.

`verify` enforces the pin on thin macOS dists too (`checkThinMinOs`: every Mach-O at `minos 13.0`), so
**a `target/dist` built before the pin now fails `verify`** — including under `-Dcuraengine.skipBuild=true`,
which skips building but not verifying. Rebuild once.

`verify` for `osx-universal` additionally checks: every Mach-O has exactly `{arm64, x86_64}`, both at
`minos 13.0`; and each slice actually runs `CuraEngine help` via `arch -arm64` / `arch -x86_64`
(the x86_64 one needs Rosetta on Apple silicon; if absent it prints a loud `WARNING: ... slice NOT
runtime-verified`, it does not fail). The `.conan2` load-command check needed no change: `otool`
prints every slice of a fat file.

`CuraEngineDistribution` picks `osx-universal` on macOS whenever its manifest is on the classpath,
whatever `os.arch` says — the universal app's x86_64 JVM view (`Home-x64`) reports `x86_64` even on
Apple silicon — else the per-arch classifier. To bundle it from `rbxslicer-ui`:
`mvn -Pnative exec:exec -Dcuraengine.classifier=osx-universal` (after
`cd rbxslicer-curaengine && mvn install -Dcuraengine.universal=true`).

**What was verified, and what was not.** Verified: the orchestrator compiles; conan accepts the host
profile (`conan profile show -pr:a cura.jinja -s:h arch=x86_64 -s:h os.version=13.0` → host
`x86_64`/`13.0`, build profile stays `armv8`); `relocateUniversal` + `verify` pass end to end on
tiny real per-arch Mach-O fixtures (exe + dylib, rpath into a `.conan2` dir) with both slices run
(x86_64 under Rosetta), and `verify` rejects a thin dist presented as universal; the pom profile
yields `osx-universal` only with the flag; the classifier-mismatch guard fires;
`CuraEngineDistributionTest` green; the thin-dist `minos` gate passes a 13.0 fixture and rejects the
real pre-pin `minos 26.0` dist. **Not verified: a real CuraEngine cross-build for x86_64** — the
Conan dependency tree (boost, onetbb, libArcus, protobuf, …) has never been compiled for
`x86_64` here, so a cross-compile failure in a dependency recipe is the main remaining risk. Also
not verified: the universal natives running in the app on a physical Intel Mac, or which slice runs
when spawned from the Rosetta-translated x64 JVM view.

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
a version change automatically with no extra pom property.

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

## Arcus protocol client (`org.rbxslicer.curaengine.arcus`)

CuraEngine's socket mode (`CuraEngine connect <host>[:<port>]`) speaks Arcus — a
protobuf-over-TCP protocol from Ultimaker's libArcus, schema in `Cura.proto`. This module talks
it instead of the CLI's `-j`/`-o` file invocation because CuraEngine only ever reports slicing
progress (`Progress` messages) over this protocol — never via the CLI, which just blocks until
exit. Wire protocol traced from two local sources, not just the `.proto` file: libArcus's own
`Socket_p.h` (frame codec, `MessageTypeStore.cpp`'s FNV-1a type-id hash) and CuraEngine's
`ArcusCommunication.cpp`/`Application.cpp` (the registered message set, `connect()`'s handshake,
`sliceNext()`'s response sequence) — both available locally post-build under
`~/.conan2/p/arcus*/s/` and `~/.conan2/p/curae*/s/` (source-build packages, not just binaries).

**Frame format**, all fields big-endian: `[u32 header][u32 size][u32 type][size bytes protobuf]`.
`header` is normally `0x2BAD0100` (signature `0x2BAD`, version `1.0`); an all-zero header is a
periodic keep-alive (skip, no size/type/data follow); `0xf0f0f0f0` requests/acknowledges a
graceful close. `type` is FNV-1a32 of the message's fully-qualified protobuf name (e.g.
`"cura.proto.Slice"`), **not** a registration-order index — `ArcusWireProtocol.typeId()` pins this
against independently-computed (Python, not copied from the Java) expected values.

**CuraEngine is the socket client, not the server** — it connects out to whatever `host:port`
`connect` was given. `ArcusClient` is therefore the server side: binds a loopback port, spawns
`CuraEngine connect 127.0.0.1:<port>`, and accepts the one incoming connection.

**Connect mode has no settings-default fallback** — unlike the CLI's `-j <defs>`, which this
module's own "Real-slice proof" note above already found doesn't fully resolve every setting
either, `Application::connect()`'s own argument parser only recognises `-v`/`-m<threads>`; the
`[-j <settings.def.json>]` in its usage text is stale and never wired up. Every setting the
engine will ever look up must be explicit in `SliceRequest.globalSettings()`/each extruder's
settings — building that fully-resolved map from a real print profile is a caller's job (e.g.
`rbxslicer-printprofile`'s `CuraConfigEmitter`), not this package's.

**Response sequence** for one slice (from `ArcusCommunication::sliceNext()`): zero or more
`Progress`, then `PrintTimeMaterialEstimates` and `InitialExtruder`, then the engine's whole gcode
output as an ordered run of `GCodeLayer` messages (buffered internally, not streamed during
slicing; the first one is the file header), then `SlicingFinished`. Up to CuraEngine 5.13 the
header came as a separate `GCodePrefix` message; 5.14 removed it. An empty object list makes CuraEngine skip
computation entirely and loop waiting for the next `Slice` — no response at all, not an error.
`Layer`/`LayerOptimized` (3D layer-preview polygon data) are registered and decoded but currently
dropped with a debug log — no consumer needs them yet.

**`SlicingFinished` does not make the process exit — the connection must be closed first.** After
sending `SlicingFinished`, `connect` mode keeps the process alive waiting for either another
`Slice` message or the client dropping the connection; it has no other way to learn a caller is
done. `ArcusClient.sliceOverAcceptedConnection` closes the Arcus connection (`try`-with-resources
around `ArcusConnection`) before calling `Process.waitFor` — closing first, not after — plus a
bounded `waitFor(timeout, unit)` + `destroyForcibly()` fallback as a second, independent safety
net. Getting the ordering backwards (waiting for the process to exit while the connection it's
waiting on is still open) hangs `slice()` forever; this was found and fixed via a real end-to-end
slice through `rbxslicer-workflow`'s `SliceWorkflowIT`, not by this module's own test suite —
`ArcusClientTest`'s `FakeCuraEngineMain` exits promptly on its own regardless of connection state,
so it can't reproduce the real binary's behaviour here. `ArcusClientTest` was re-verified green
after this fix; no new test was needed since the fix is entirely in call ordering, not protocol
behaviour.

**Testing**: `ArcusWireProtocolTest`/`ArcusMessageTypeRegistryTest` are pure unit tests.
`ArcusConnectionTest` drives the frame codec over a real loopback `Socket` pair (simpler and more
honest than mocking streams for something this small). `ArcusClientTest` drives `ArcusClient`
against `FakeCuraEngineMain` — a real child JVM process, launched exactly the way a real
CuraEngine binary would be, that speaks real Arcus frames back — proving the
spawn/listen/accept/send/receive plumbing end to end without needing the native binary or a full
~700-setting profile. `CuraEngineSmokeIT` (native profile) remains the complementary real-binary
check, `help` output only, no slice.

**Proto codegen**: `protobuf-maven-plugin` is bound to `process-resources`, not its default
`generate-sources` — Cura.proto only exists once the `curaengine-clone` execution
(`generate-resources`) has run, and Maven's lifecycle already orders `generate-sources` before
`generate-resources`, so codegen has to run later, not earlier. It reads
`target/curaengine-src/Cura.proto` (the same clone the native build uses) and fetches a matching
`protoc` binary via `os-maven-plugin`'s classifier — no local protoc install needed. Generated
Java lands in package `cura.proto` (from the `.proto` file's own `package` statement — it sets no
`java_package`, and this module doesn't patch the cloned file to add one), which is why it's
exported from `module-info.java` alongside this module's own packages rather than living under
`org.rbxslicer.*`. **Implication for `-Dcuraengine.skipBuild=true`**: that flag also skips
`curaengine-clone`, so it now requires `target/curaengine-src` to already exist (from an earlier
real clone) for codegen to have something to compile — same pre-existing assumption the flag
already made for `target/dist` for relocation/verify, just extended to the source tree too. A
bare `mvn clean` wipes both; re-populate with `mvn exec:exec@curaengine-clone
-Dcuraengine.skipBuild=false` before a `skipBuild=true` build if you've just cleaned.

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
confirms them (`patchelf` availability, Windows DLL-bundling approach). **Note:** that workflow
file does not currently exist in the repo — this section describes intent, not a live pipeline.
Windows has been built and verified locally only (see "Windows specifics" above).
