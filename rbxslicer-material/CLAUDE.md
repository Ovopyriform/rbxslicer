# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-material`.

## What This Is

Standalone material (filament) library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Reads the legacy AutoMaker
`.roboxfilament` format, defines a new JSON `.rbxmaterial` format, and ships a bundled default
set migrated from the legacy catalog. Not part of the `openautomaker-parent` reactor. Inherits
version/plugin management from `rbxslicer-parent` (a sibling module — see root CLAUDE.md) and
still builds standalone from this directory, Java 25.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.material`) is committed
and live — the real Maven build compiles under it, not just the classpath. Exports
`org.rbxslicer.material` only; `debug`/`migrate` stay unexported (no external caller needs them).
`opens org.rbxslicer.material to com.fasterxml.jackson.databind` for `@JsonCreator`-based
deserialization. `requires io.avaje.inject;` and `provides io.avaje.inject.spi.InjectExtension
with org.rbxslicer.material.MaterialModule;` — `MaterialLibraryManager` is provided as a
container-managed singleton by `MaterialInjectFactory`'s `@Bean` method (its user-override
directory resolved from `rbxslicer.userdir.materials`/`rbxslicer.userdir`, defaulting to
`~/.rbxslicer/materials`; see root CLAUDE.md's "RBXSlicer" section for the reactor-wide DI story,
including the pinned `avaje-inject.version`). When adding a new package or a dependency on a
JDK/third-party module, update this file and verify with a real `mvn -o compile` — IDE
diagnostics can disagree with the actual build.

## Build Commands

```bash
cd rbxslicer-material
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
mvn exec:exec                      # MaterialLibraryTestApp debug UI
```

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.material` | `RbxMaterial` (the `.rbxmaterial` JSON model), `MaterialType` (material family enum with wire code + density), `LegacyRoboxFilamentReader` (legacy `.roboxfilament` parser), `RbxMaterialCodec` (JSON read/write for `.rbxmaterial`), `MaterialLibraryManager` (loads bundled defaults + user materials) |
| `org.rbxslicer.material.migrate` | `LegacyFilamentMigrator` — one-time tool that converts a directory of `.roboxfilament` files to `.rbxmaterial` + an `index.json`. Its *output*, not the tool itself, is what ships: see below |
| `org.rbxslicer.material.debug` | `MaterialLibraryTestApp` — Swing debug harness, `mvn exec:exec` |

## The `.rbxmaterial` Format

JSON, UTF-8. One material per file. Field names are a stable on-disk/wire contract — renaming one
is a breaking change for every bundled file and any user material saved by an older build. See
`RBXMATERIAL_FORMAT.md` for the full field reference (unit, who reads each field, the legacy
`.roboxfilament` key mapping), and in particular for `filamentMultiplier`/`feedRateMultiplier` —
the two calibration scalars `rbxslicer-workflow` now bakes into gcode, with a hard firmware
neutralisation contract that document explains.

## Reference Docs

- `RBXMATERIAL_FORMAT.md` — the `.rbxmaterial` format spec: field reference, the calibration-scalar
  semantics, the legacy `.roboxfilament` key mapping, and known limits.

## Bundled Default Materials

`src/main/resources/materials/*.rbxmaterial` + `index.json` are the default material set,
migrated once from the legacy `.roboxfilament` catalog in
`openautomaker-test-environment/env/app/openautomaker/filaments/` via
`LegacyFilamentMigrator.main(sourceDir, outputDir)`. **These files are committed to source
control** — they are not regenerated at build or run time. `index.json` exists because
classpath resources inside a jar can't be directory-listed; `MaterialLibraryManager` reads it
to know which `.rbxmaterial` files to load. If the legacy catalog changes, re-run the migrator
and commit the new output; don't hand-edit the generated files unless fixing a one-off data bug.

## Legacy Format Notes

`.roboxfilament` is a Java `Properties` file (ISO-8859-1, `\uXXXX` escapes). Three keys —
`cost_gbp_per_kg`, `default_length_m`, `filled` — were introduced in later legacy app versions
and are optional; `LegacyRoboxFilamentReader` applies the same defaults the legacy loader used
(40, 240, "no") but does so via `Properties.getProperty(key, default)`, not try/catch — the
legacy `FilamentContainer` loader relied on a `NullPointerException` from a missing key being
caught by an outer `catch (Exception)`, which silently failed the *entire file* rather than
applying the default. Don't reintroduce that pattern.

An unrecognized `material` code falls back to `MaterialType.SPC`, matching legacy behaviour.

## Testing

JUnit 5 + AssertJ. `LegacyRoboxFilamentReaderTest` fixtures live in `src/test/resources` as
real `.roboxfilament` files (including one with the optional keys omitted, to guard the
back-compat default path). `MaterialLibraryManagerTest` exercises the bundled set directly —
if the bundled count changes (re-migration), update the expected count there.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).
