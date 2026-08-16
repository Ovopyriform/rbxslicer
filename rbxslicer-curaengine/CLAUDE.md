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
`Progress`, then the engine's whole gcode output flushed as a single `GCodeLayer` (buffered
internally, not streamed layer-by-layer — plus an optional `GCodePrefix` to prepend), then
`PrintTimeMaterialEstimates`, then `SlicingFinished`. An empty object list makes CuraEngine skip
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
confirms them (`patchelf` availability, Windows DLL-bundling approach).
