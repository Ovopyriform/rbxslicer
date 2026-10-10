# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-printhead`.

## What This Is

Standalone print head library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Reads the legacy AutoMaker
`.roboxhead` format, defines a new JSON `.rbxprinthead` format, and ships a bundled default
set migrated from the legacy catalog. Not part of the `openautomaker-parent` reactor. Inherits
version/plugin management from `rbxslicer-parent` (a sibling module — see root CLAUDE.md) and
still builds standalone from this directory, Java 25.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.printhead`) is committed
and live — the real Maven build compiles under it, not just the classpath. Exports
`org.rbxslicer.printhead` only; `debug`/`migrate` stay unexported (no external caller needs them).
`opens org.rbxslicer.printhead to com.fasterxml.jackson.databind` for `@JsonCreator`-based
deserialization. `requires io.avaje.inject;` and `provides io.avaje.inject.spi.InjectExtension
with org.rbxslicer.printhead.PrintheadModule;` — `PrintHeadLibraryManager` is provided as a
container-managed singleton by `PrintHeadInjectFactory`'s `@Bean` method (its user-override
directory resolved from `rbxslicer.userdir.printheads`/`rbxslicer.userdir`, defaulting to
`~/.rbxslicer/printheads`; see root CLAUDE.md's "RBXSlicer" section for the reactor-wide DI
story). When adding a new package or a dependency on a JDK/third-party module, update this file
and verify with a real `mvn -o compile` — IDE diagnostics can disagree with the actual build.

## Build Commands

```bash
cd rbxslicer-printhead
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
mvn exec:exec                      # PrintHeadLibraryTestApp debug UI
```

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.printhead` | `RbxPrintHead` (the `.rbxprinthead` JSON model), `Nozzle`, `NozzleHeater`, `HeadType`, `ValveType`, `LegacyRoboxHeadReader` (legacy `.roboxhead` parser), `RbxPrintHeadCodec` (JSON read/write for `.rbxprinthead`), `PrintHeadLibraryManager` (loads bundled defaults + user print heads) |
| `org.rbxslicer.printhead.migrate` | `LegacyHeadMigrator` — one-time tool that converts a directory of `.roboxhead` files to `.rbxprinthead` + an `index.json`. Its *output*, not the tool itself, is what ships: see below |
| `org.rbxslicer.printhead.debug` | `PrintHeadLibraryTestApp` — Swing debug harness, `mvn exec:exec` |

## The `.rbxprinthead` Format

JSON, UTF-8. One print head per file. Field names are a stable on-disk/wire contract — renaming
one is a breaking change for every bundled file and any user print head saved by an older build.
See `RBXPRINTHEAD_FORMAT.md` for the full field reference, the legacy `.roboxhead` key mapping,
the `zReductionMm` Jackson getter-name-mangling trap, and known limits.

## Bundled Default Print Heads

`src/main/resources/printheads/*.rbxprinthead` + `index.json` are the default print head set,
migrated once from the legacy `.roboxhead` catalog in
`openautomaker-test-environment/env/app/openautomaker/heads/` via
`LegacyHeadMigrator.main(sourceDir, outputDir)`. **These files are committed to source
control** — they are not regenerated at build or run time. `index.json` exists because
classpath resources inside a jar can't be directory-listed; `PrintHeadLibraryManager` reads it
to know which `.rbxprinthead` files to load. If the legacy catalog changes, re-run the migrator
and commit the new output; don't hand-edit the generated files unless fixing a one-off data bug. **Exception:** `description` and `hardened` have no legacy source and were added to the committed files by hand — re-running the migrator drops them (see `RBXPRINTHEAD_FORMAT.md`), so re-apply after any re-migration.

## Testing

JUnit 5 + AssertJ. `LegacyRoboxHeadReaderTest` fixtures live in `src/test/resources` as real
`.roboxhead` files (a dual-nozzle/dual-heater head and a single-nozzle/no-valves head, to cover
both shapes). `PrintHeadLibraryManagerTest` exercises the bundled set directly — if the bundled
count changes (re-migration), update the expected count there.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).

## Reference Docs

- `RBXPRINTHEAD_FORMAT.md` — the `.rbxprinthead` format spec: field reference, the nozzle/heater/
  extruder relationship, the legacy `.roboxhead` key mapping, and known limits.
