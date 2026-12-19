# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-printprofile`.

## What This Is

Standalone print profile library. Part of the `rbxslicer-*` reimplementation (see root
`../CLAUDE.md`). Reads the legacy AutoMaker
`.roboxprofile` catalog, defines a new JSON `.rbxprintprofile` format storing settings under
Cura's own setting ids (not the legacy Robox key vocabulary), and ships a bundled default set —
one profile per (head type, quality) — migrated once from the legacy Cura 5 catalog. Depends on
`rbxslicer-printhead` for head-type ids and `rbxslicer-postprocessor` for the settings-adapter
target type. Not part of the `openautomaker-parent` reactor. Inherits version/plugin management
from `rbxslicer-build` (a sibling module — see root CLAUDE.md) and still builds standalone from
this directory, Java 25.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.printprofile`) is
committed and live. Exports `org.rbxslicer.printprofile`, `.curaengine`, and `.postprocessor`;
`debug`/`migrate` stay unexported. `opens org.rbxslicer.printprofile to
com.fasterxml.jackson.databind` for `@JsonCreator`-based deserialization. `requires
io.avaje.inject;` and `provides io.avaje.inject.spi.InjectExtension with
org.rbxslicer.printprofile.PrintprofileModule;` — `PrintProfileLibraryManager` is provided as a
container-managed singleton by `PrintProfileInjectFactory`'s `@Bean` method (its user-override
directory resolved from `rbxslicer.userdir.printprofiles`/`rbxslicer.userdir`, defaulting to
`~/.rbxslicer/printprofiles`; see root CLAUDE.md's "RBXSlicer" section for the reactor-wide DI
story). When adding a new package or a dependency on a JDK/third-party module, update this file
and verify with a real `mvn -o compile` — IDE diagnostics can disagree with the actual build.

## Build Commands

```bash
cd rbxslicer-printprofile
mvn clean install
mvn test
mvn -Dtest=SomeTest test           # single test class
mvn exec:exec                       # PrintProfileLibraryTestApp debug UI
```

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.printprofile` | `RbxPrintProfile` (the `.rbxprintprofile` JSON model; `equals`/`hashCode` over all six wire fields, used by `rbxslicer-project` for gcode staleness comparison), `RbxPrintProfileCodec` (`Path` and `OutputStream` write overloads — the latter is what a caller writing into a zipfs archive must use, since `write(Path)` calls `path.toFile()`), `PrintProfileLibraryManager` (loads bundled defaults + user profiles, keyed by `(headType, id)`), `PrintProfileEntry`/`PrintProfileOrigin` (`DEFAULT`/`OVERRIDDEN`/`USER`, plus `PROJECT` for profiles a consumer overlays from an open project — never produced by this manager itself), `ProfileResolver` (base + delta → effective profile), `ProfileValidator` (required-key/unknown-key checks against a *resolved* profile — deliberately does not depend on `rbxslicer-postprocessor`; its required-key list is a hand-kept mirror of `PostProcessorSettingsAdapter`'s), `CuraSettingDefinition`/`CuraSettingSchema` (the distilled Cura setting schema) |
| `org.rbxslicer.printprofile.curaengine` | `CuraConfigEmitter`/`CuraConfig` — resolved profile → flat Cura setting map, ready for whatever eventually injects it into a Cura definition file before invoking CuraEngine |
| `org.rbxslicer.printprofile.postprocessor` | `PostProcessorSettingsAdapter` — resolved profile → `rbxslicer-postprocessor`'s `PostProcessorSettings`/`NozzleSettings` |
| `org.rbxslicer.printprofile.migrate` | `LegacyProfileMigrator` (legacy `.roboxprofile` → `.rbxprintprofile`, one-time), `RoboxKeyMapping` (the curated legacy-key → Cura-key translation table it uses), `RoboxProfileTextFormat` (strict `.roboxprofile` reader), `CuraSchemaDistiller` (Cura's own `fdmprinter.def.json`/`fdmextruder.def.json` → the committed `cura-settings.json`). Its *output*, not the tools themselves, is what ships — see below |
| `org.rbxslicer.printprofile.debug` | `PrintProfileLibraryTestApp` — Swing debug harness, `mvn exec:exec` |

## The `.rbxprintprofile` Format

See `RBXPRINTPROFILE_FORMAT.md` for the full spec: shape, the base/quality-delta merge rule, why
the key is `(headType, id)` rather than a single id, and — the most consequential decision in
this module — why settings are stored under Cura's own setting ids rather than the legacy Robox
key vocabulary `slicermapping.dat`'s DSL used to translate at slice time.

## Bundled Default Print Profiles

`src/main/resources/printprofiles/<HEAD>/{base,draft,normal,fine}.rbxprintprofile` +
`index.json`, one set per bundled `rbxslicer-printhead` default, migrated once from the legacy
`Cura5` catalog in `openautomaker-test-environment/src/main/resources/common/openautomaker/print-profiles/Cura5`
via `LegacyProfileMigrator.main(sourceDir, outputDir)`. **These files are committed to source
control** — not regenerated at build or run time. `index.json` lists `"<headType>/<id>.rbxprintprofile"`
relative paths (not bare filenames, since classpath resources inside a jar can't be
directory-listed and the key has two parts).

`src/main/resources/printprofiles/schema/cura-settings.json` is committed the same way, produced
by `CuraSchemaDistiller.main(fdmprinterDefJson, fdmextruderDefJson, outputFile)` — see
`RBXPRINTPROFILE_FORMAT.md`'s "Distilled Cura schema" section for where to source the two input
files from (a built `rbxslicer-curaengine` natives distribution, not the legacy app's own
hand-modified `Cura5/fdmprinter.def.json` fork).

**Behaviour that deviates from Cura's:** when a bundled profile's value is what makes behaviour differ
from Cura (or would need a workaround in code), the preferred fix is to remove that value from the
profiles so Cura's default applies, not to deviate in code.

If the pinned CuraEngine ref changes, re-run `CuraSchemaDistiller` and commit the new schema. Both
migrators need to be run with the module's own compiled classes plus its runtime dependencies on
the classpath (`CuraSchemaDistiller` writes the schema `LegacyProfileMigrator` then reads to
type-coerce values) — `mvn -o compile` first, then invoke each `main` directly via `java -cp
target/classes:<dependency jars> <FQCN> <args>` (the module's `exec-maven-plugin` execution is
pinned to the debug app, not these tools — `mvn dependency:build-classpath` produces the
dependency jar list).

**Every defect the migration found and fixed** — two live typos, a dead duplicate key, one
legacy-mapped Cura setting id that turned out not to exist anywhere, and roughly fifteen keys the
legacy Cura 5 mapping had silently stopped reading — is recorded in `PORTING_LEDGER.md` with its
legacy citation and the test that pins the fix.

## Testing

JUnit 5 + AssertJ (+ Mockito available, unused so far). `LegacyProfileMigratorTest` fixtures live
in `src/test/resources/legacy/RBX01-DM` as the real legacy `.roboxprofile` files for that head
(chosen because its base profile carries both live typos) — a targeted regression test against
real legacy input, not a byte-diff against the legacy Java pipeline's own output; see
`PORTING_LEDGER.md`'s "Verification scope note" for why. `CuraSettingSchemaTest.everyBundledProfileSettingKeyIsKnownToTheSchema`
walks every bundled `.rbxprintprofile` and fails if any setting key it uses isn't in the real
distilled schema — the check that would have caught every orphaned legacy key before it shipped.
`PrintProfileLibraryManagerTest` exercises the bundled set directly — if the bundled profile count
changes (re-migration), update the expected count there.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).
