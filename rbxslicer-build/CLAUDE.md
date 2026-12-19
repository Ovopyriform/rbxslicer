# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-build`.

## What This Is

The shared build configuration for every `rbxslicer-*` module: a `packaging=pom` parent with no
source code. It holds `<properties>`, `<dependencyManagement>` and `<pluginManagement>` (see
below), plus a `<modules>` aggregator for the eleven library/UI modules. Independent of
`openautomaker-parent` — the two reactors share no versions on purpose (see root `CLAUDE.md`).

Renamed from `rbxslicer-parent`. The old name implied it was the root of the product, but the
product's entry point is `rbxslicer` (the distributable), which aggregates this module. This module
is now *only* build config.

Every other rbxslicer module (including `rbxslicer-curaengine`, `rbxslicer-jvm` and `rbxslicer`)
inherits from it via `<relativePath>../rbxslicer-build/pom.xml</relativePath>`.

## Build Commands

```bash
cd rbxslicer-build
mvn clean install          # builds + installs all eleven modules in <modules>
mvn -N install             # install only this POM (no child modules) — what consumers resolve
```

`mvn -N install` is the one to run after editing this POM's properties or management sections and
before building a single module standalone: a module built on its own resolves this parent from
`~/.m2`, not from the sibling directory's current state.

## What It Manages

**`<modules>`** — `material`, `printhead`, `printprofile`, `printer`, `model`, `project`,
`postprocessor`, `macro`, `mesh`, `workflow`, `ui`. **Not** `rbxslicer-curaengine` (Conan/C++
build, ~minutes, must not sit in a default `mvn clean install`), `rbxslicer-jvm` (~500 MB
download) or `rbxslicer` (it is this module's aggregator, not its child). Build those standalone
or via `rbxslicer/`, whose reactor includes everything in order.

**`<properties>`** — Java release `25`, `maven.build.timestamp.format`, and every pinned version
(`jackson`, `log4j`, `junit`, `mockito`, `assertj`, `commons-lang3`, `jserialcomm`, `jsch`,
`java-does-usb`, `protobuf`, `avaje-inject`, plugin versions), plus `rbxslicer-curaengine.version` and
`rbxslicer-jvm.version` (see Traps). There is no `curaengine.ref`: `rbxslicer-curaengine`'s own
`<version>` is the CuraEngine git tag it builds. `rbxslicer-ui`'s About dialog (`BuildInfo`) reads
`rbxslicer-curaengine.version`.

**`<dependencyManagement>`** — `${project.version}` entries for all eleven rbxslicer library
modules (including `rbxslicer-curaengine`, though it isn't in `<modules>`), plus third-party
versions for the dependencies above. Adding a new module means adding it here as well as to
`<modules>`.

**`<pluginManagement>`** — `maven-compiler-plugin` (release 25, with the `avaje-inject-generator`
annotation processor applied to every inheriting module — it generates nothing where there are no
beans), `maven-surefire-plugin`, `exec-maven-plugin`, `avaje-inject-maven-plugin` (the `provides`
goal at `process-sources`; declared here, but each DI-enabled module opts in with its own
`<plugin>`), and an `m2e` lifecycle mapping so VS Code / Eclipse tooling runs that goal instead of
erroring.

## Traps

- **Pin `avaje-inject.version` to `12.7-RC2` or later, never `12.6`.** 12.6's Maven plugin crashes
  (avaje/avaje-inject#1057) on any module consuming an upstream avaje bean. Revisit when 12.7 ships
  stable. The m2e mapping's `versionRange` (`[12.7-RC2,)`) must move with it.
- **A stale installed copy of this POM breaks tests, not compiles.** `rbxslicer-workflow` can
  `mvn compile` fine but fail `mvn test` at JVM boot with `Module com.google.protobuf not found` if
  `~/.m2` holds an old `rbxslicer-build` lacking the `protobuf-java` / mesh / workflow
  `dependencyManagement` entries. Fix: `mvn -N install` here (and reinstall `rbxslicer-curaengine`).
  Full story in `rbxslicer-workflow/CLAUDE.md`.
- **`rbxslicer-ui` overrides `release`.** It blanks the inherited `maven.compiler.release=25` and
  replaces the compiler plugin configuration with `source`/`target`, because `--release` compiles
  against `ct.sym`, which has no JetBrains Runtime `jcef` module (`requires jcef;` would not
  compile). Changing the Java version here means updating that override too.
- **`rbxslicer-curaengine` and `rbxslicer-jvm` don't follow the reactor version.** Each is pinned to
  the upstream it packages: curaengine = the CuraEngine release (`5.13.0`), jvm = JBR
  `<jbr.version>-<jbr.build>` (`25.0.5.1-b635.117`). The version is a literal in the module's own POM
  (Maven won't take a `${property}` there) *and* a property here (`rbxslicer-curaengine.version`,
  `rbxslicer-jvm.version`) that consumers (`rbxslicer`, `rbxslicer-ui`, `rbxslicer-workflow`) use —
  so a CuraEngine or JBR bump means changing **both** places (for the JBR also
  `jbr.version`+`jbr.build` in `rbxslicer-jvm`). The curaengine version doubles as the git tag
  `rbxslicer-curaengine` clones and builds — there is no separate ref property and no
  `-Dcuraengine.ref` override. Nothing checks the two places agree; a mismatch shows up as an
  unresolved artifact.
- **Pre-rename leftovers:** `~/.m2/repository/org/rbxslicer/rbxslicer-parent` is dead — nothing
  resolves it any more. Safe to delete.

## Reference Docs

- Root `CLAUDE.md` — reactor overview and module table
- `rbxslicer/CLAUDE.md` — the distributable and whole-product build entry point
- `rbxslicer/COORDINATES.md` — the reactor's single coordinate-system authority (lives with the
  distributable, not here, so this module stays pure build config)
