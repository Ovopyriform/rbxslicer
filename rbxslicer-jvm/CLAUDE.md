# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-jvm`.

## What This Is

Produces the Java runtime the rbxslicer application bundle ships: **JetBrains Runtime `jbr_jcef`
25.0.5.1 (JBR-25.0.5.1+1-635.117-jcef)**, downloaded as JetBrains' standard builds — no JVM source is
compiled. JCEF is built into this runtime, which is why it is JBR and not Temurin.

- **Default, every OS**: downloads the host's own tarball and repackages it unchanged
  (`jbr-osx-aarch64`, `jbr-osx-x64`, `jbr-linux-x64`, `jbr-linux-aarch64`, `jbr-windows-x64`,
  `jbr-windows-aarch64`). JetBrains' own signature and layout are untouched. Tested on macOS
  aarch64 and x86_64 and on Windows x86_64.
- **macOS, opt-in `-Djvm.universal=true`**: downloads the `osx-aarch64` and `osx-x64` tarballs and
  `lipo`-merges them into one **universal** runtime (classifier `jbr-osx-universal`), re-signed ad
  hoc. The reason this module exists. Same opt-in shape as `rbxslicer-curaengine`'s
  `-Dcuraengine.universal=true`; ignored with a log line off macOS.

Only the host platform is built; each OS's runtime is produced on that OS.

Bundling the app (jpackage, the launcher, Developer ID signing, notarization) is **not** here —
the `rbxslicer` module consumes the attached artifact (thin host runtime only for now; it does not
handle `osx-universal` yet — see `rbxslicer/CLAUDE.md`). Inherits from `rbxslicer-build` but is **not in
its `<modules>`** (it downloads ~500MB; same reason as `rbxslicer-curaengine`). Build standalone.

## Build Commands

```bash
cd rbxslicer-jvm
mvn clean install                       # host-only: download -> assemble -> package -> verify -> install
mvn clean install -Djvm.universal=true  # macOS only: aarch64+x64 lipo-merged, classifier osx-universal
mvn exec:exec@jvm-assemble              # rerun one phase (jvm-download | jvm-assemble | jvm-verify | jvm-package)
                                        # (pass the same -Djvm.universal as the original build)
mvn exec:exec@jbrsdk                    # developer JDK: install jbrsdk_jcef, print rbxslicer-ui's toolchain entry
mvn exec:exec@jbrsdk -Djbrsdk.writeToolchain=true   # ...and create/update it in ~/.m2/toolchains.xml
```

**The development JDK (`exec:exec@jbrsdk`)** is the one supported way to get `rbxslicer-ui`'s
`jetbrains`/`25` toolchain; every doc that mentions the toolchain points at it (README.md's
"Setting up the development JDK"). It is the `sdk` phase of `BuildJvm`, bound to `<phase>none</phase>`
so `mvn install` never runs it. It reuses the build's own download/sha512 path with flavour
`jbrsdk_jcef` (the SDK: `jcef` + `jdk.compiler` + `jmods`; the shipped `jbr_jcef` runtime has no
compiler), extracts via a sibling `.tmp` + atomic move to `~/.rbxslicer/jdks/<tarball name>`
(`-Djbrsdk.installDir`), never overwrites an existing install (re-verifies it; a broken one fails
with "delete it and re-run"), and checks `--list-modules` (`jcef` is listed bare, without
`@<version>`) and the JBR version string. `toolchains.xml` is only written with
`-Djbrsdk.writeToolchain=true`: DOM-edited (namespace-unaware, comments and whitespace kept) — the
first `jdk` toolchain providing `jetbrains`/`25` (the one Maven picks) gets its `jdkHome` replaced,
else an entry is appended, else the file is created; the old file goes to `.bak`; unparseable XML
fails and is never touched. `rbxslicer-ui` still requires only `jetbrains`/`25`, not the exact build,
so a stale SDK after a bump is not caught by the build — re-running the command is the fix.

The flag is a user property: the `universal` profile in `pom.xml` (needs the flag **and** macOS) sets
`jvm.classifier=osx-universal`, and `BuildJvm` gets it as its 10th arg. `package` throws if the two
disagree (e.g. an explicit `-Djvm.classifier=osx-aarch64` alongside the flag).

Prerequisites on macOS: `tar`, `codesign` (Xcode CLT / system); `lipo` too for the universal build.
For universal, Rosetta is optional but without it the Intel slice is **not run** — `verify` prints a
loud `WARNING: x86_64 slice NOT runtime-verified`. Install with
`softwareupdate --install-rosetta --agree-to-license`. Rosetta is installed on the dev machine, so a
normal universal `mvn verify` runs the x64 view for real.

Output: `target/jvm/dist/jbr/` and an attached `rbxslicer-jvm-<ver>-jbr-<classifier>.tar.gz`
(~430MB universal, ~226MB macOS aarch64) in `~/.m2`. Downloads are cached in `~/.cache/rbxslicer/jbr` (outside `target/`,
so `mvn clean` doesn't re-download) and re-verified against pinned sha512 on every use. Maven runs
`package` before `verify`; a failed verify still blocks `install`.

`src/build/java/BuildJvm.java` is a Java 25 single-file-source orchestrator (same shape as
`rbxslicer-curaengine`'s `BuildCuraEngine`). The pom's `classifier-*` profiles duplicate its
OS/arch mapping because Maven needs the classifier as a property; `package` fails if they disagree.
The macOS thin profiles (`classifier-osx-aarch64` / `classifier-osx-x64`) key on `os.arch`.

## Bumping the JBR version

`jbr.version`/`jbr.build` in this `pom.xml` and the new tarballs' sha512 in
`src/build/resources/jbr-checksums.properties` must agree — for **both** flavours (`jbr_jcef` and
`jbrsdk_jcef`, six platforms each), taken from the `.checksum` files JetBrains publishes next to each
download. A missing checksum fails the build (or `exec:exec@jbrsdk`); there is no fallback to the
remote `.checksum` (it comes from the same host as the tarball, so it can't vouch for it). Then each
developer re-runs `mvn exec:exec@jbrsdk -Djbrsdk.writeToolchain=true` and rebuilds `rbxslicer-ui`;
their `~/.m2/toolchains.xml` does not follow this module by itself.

## The universal macOS layout (opt-in: `-Djvm.universal=true`) [Experimental]

Everything from here through "Signing" applies only to the universal build. The default build copies
the host tarball as is (`Contents/Home` only, one `java.home`, JetBrains' signature intact).

```
jbr/Contents/
  Home/            aarch64 java.home: universal Mach-O, aarch64 lib/modules, *.jsa, release
  Home-x64/        x86_64 java.home: see below
  Frameworks/cef_server.app/...   JCEF (Chromium Embedded Framework + helper apps), universal
  MacOS/libjli.dylib, Info.plist  JDK-bundle shell
```

**JCEF lives outside `Home`**, in `Contents/Frameworks`. Recipes that keep only `Home` (such as the
incenp.org note this started from) would drop it. Keep the whole `Contents`.

### Why two java.home views (the non-obvious part)

`lib/modules` — the class image — is **arch-specific**, not just the native code: `java.base`
bakes in `jdk.internal.util.PlatformProps`/`Architecture` constants (`CURRENT_ARCH_STRING`,
`TARGET_ARCH_IS_X64`/`AARCH64`) and every `module-info.class` carries a
`macos-aarch64`/`macos-amd64` target. The JVM only reads `<java.home>/lib/modules`, so one file
can't serve both CPUs: taking the aarch64 copy for both (what the incenp.org recipe effectively
does — it was tested on JDK 11, before `PlatformProps` existed) makes Java code on Intel see
`Architecture.current() == AARCH64`. Same for the CDS archives (`classes*.jsa`, validated against
`modules`) and `release`.

So `Home` is the aarch64 view and `Home-x64` the x64 view. `Home-x64` shares everything it can with
`Home`: **relative symlinks** for all but these real files — its own `lib/modules`, `*.jsa`,
`release`, plus copies of `bin/java`, `lib/libjli.dylib`, `lib/server/libjvm.dylib`.

Those three must be real because **the JVM derives `java.home` from the realpath of the
launcher/libjli/libjvm**. A fully-symlinked view collapses back into `Home` — proven by probe: a
view of symlinks plus its own `modules` still reported the shared Home as `java.home` and
`AARCH64`; with the three made real it reported the view and `X64` (reading the view's `modules`).
Everything else is read by path, where a symlink is fine. The bundling launcher must pick the
view by CPU (`Home` on arm64, `Home-x64` on x86_64) and start the JVM from it.

Verified (2026-10-24, macOS arm64 with Rosetta): `mvn verify` runs the x64 view under
`arch -x86_64` — JBR version string correct, `java.home` = `Home-x64`, no CDS warnings; a probe
under Rosetta reported `os.arch=x86_64` and `Architecture.current()=X64`. A native-slice (arm64) run
of the x64 view, by contrast, warns that the x64 CDS archive doesn't match the arm slice; `verify`
deliberately doesn't treat that one as a failure.

Not verified: that the set of three real files is minimal (only the combination was tested), and
the x64 view has never run on a physical Intel CPU — Rosetta translates the instructions but is not
identical hardware.

## Merge rules (`BuildJvm.merge`)

Walks the union of both trees. Everything is deliberate — a difference not covered below **fails
the build** listing every offender, so a future JBR change can't slip in silently:

| Case | Handling |
|---|---|
| Symlink | recreated; must have the same target in both builds |
| Mach-O, disjoint archs | `lipo -create` (detected by magic; a Java class's `CAFEBABE` is told apart from a fat header by the next word, which is ≥ 45 for a class) |
| Mach-O, same arch both sides | only the six JOGL/gluegen libs (`IDENTICAL_THIN_X86`; thin x86_64 in *both* builds, JetBrains doesn't build them for arm64) — must be byte-identical **after stripping signatures** (the two builds are signed separately, so timestamps differ) |
| Non-Mach-O, identical | copied |
| `ARCH_SPECIFIC` (`lib/modules`, `release`, `lib/server/classes*.jsa`) | emitted to both views |
| `ONE_SIDED_OK` (`v8_context_snapshot.{arm64,x86_64}.bin`, `legal/java.base/zlib.md`) | copied from whichever build has it. CEF picks the snapshot matching its process arch |
| `_CodeSignature/*`, `Contents/CodeResources` | dropped (stale seals; re-signing regenerates them) |
| anything else | build fails |

## Signing

JetBrains' signatures (Developer ID, hardened runtime) are invalidated by the merge. The module
re-signs **ad hoc**, inside-out: every Mach-O (original entitlements carried over from the
aarch64 source file), then `*.framework`/`*.app` bundles deepest-first
(`--preserve-metadata=entitlements`), then the outer bundle. Ad hoc because arm64 refuses to run
code with an invalid signature. **No hardened runtime, no Developer ID, no notarization** — the
`rbxslicer` module re-signs the whole app, ad hoc or with the identity it is given. `verify` runs
`codesign --verify --deep --strict` and, after the tar round-trip, so should any consumer.

## Verify

Host-only (default): `codesign --verify --deep --strict` on macOS (JetBrains' own signature), then
`java -XshowSettings:properties -version` — JBR version/build/jcef string, no CDS warnings, and on
macOS `java.home` ending in `Contents/Home`.

Universal (`-Djvm.universal=true`):

- every Mach-O is `arm64 x86_64` (the six JOGL libs `x86_64` only);
- `codesign --verify --deep --strict` passes;
- each view reports its **own** `java.home` (a collapsed view fails), JBR version/build string, and
  — for the view matching the CPU being run — no CDS warnings;
- the x64 view re-run under Rosetta (`arch -x86_64`) when available.

Not covered by `verify` (done by hand, once, 2026-10-24, macOS arm64): `rbxslicer-ui` launched via
`mvn exec:exec -Djbr.home=<extracted tarball>/Contents/Home` against the tarball extracted from
`~/.m2`. JCEF initialised from the merged runtime's `Contents/Frameworks` (GPU, network, storage
and renderer helpers started), `app://ui/index.html` loaded (200) and the bridge handshake
succeeded. Chromium logged `process_requirement.cc ... Signature validation of current process
failed` — the ad hoc signature; expected to go away with Developer ID signing, unverified. The
same launch was then done for the **x64 view under Rosetta** (`arch -x86_64
.../Contents/Home-x64/bin/java ... org.rbxslicer.App`, classpath from `mvn dependency:build-classpath`
since `exec:exec` can't prefix `arch`): page loaded (200), bridge handshake OK, and `vmmap` showed
the java process and all four CEF helpers (GPU, two utility, renderer) as `X86-64 (translated)` —
so the helpers do run as the x86_64 slice, not arm64. Startup was slow (~24s from browser creation
to page load, vs. seconds natively) and Chromium logs `The use of Rosetta to run the x64 version of
Chromium on Arm is neither tested nor maintained` — expected under translation, not a defect here.
Still not run on a physical Intel Mac.
