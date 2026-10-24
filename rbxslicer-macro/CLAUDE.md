# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-macro`.

## What This Is

Standalone GCode macro library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Loads the legacy `.gcode` macro
catalog (`before_print`, `after_print`, `Short_Purge`, etc.), resolves printer/head/nozzle/safety
variants, recursively expands `Macro:` directives, and implements `rbxslicer-postprocessor`'s
`IMacroSource` seam — the first production implementation of that interface. Not part of the
`openautomaker-parent` reactor. Inherits version/plugin management from `rbxslicer-parent` (a
sibling module — see root CLAUDE.md) and still builds standalone from this directory, Java 25.

**Read-only — no user-override layer.** Unlike the material/print-head libraries, there is no
concept of a user macro shadowing a bundled one (matches `PrinterDefinitionLibrary`'s precedent,
not `PrintHeadLibraryManager`'s shadow-and-restore pattern).

**GCode bodies are unchanged, with two exceptions; filenames and `Macro:` targets are canonicalised.**
There is no new file format — bundled resources are the same plain `.gcode` text as the legacy catalog.
The exceptions are `before_print#RBX01-DM#N0`/`#N1` (and their `RBX10/` copies), whose reel-naming
`M140`/`M139`/`M170 D|E` lines were made bare like `#NB`'s so they don't overwrite the targets the
host sends — `PORTING_LEDGER.md` row G-1, pinned by `BeforePrintBedAndChamberTest`. And the four
`RBX10/finish-abort_print*` copies, which pull the bed back 10mm after `G37` so the door can close —
row G-2, pinned by `Rbx10DoorClearanceTest`.
The one normalisation applied: base names are lowercased, qualifier tokens (head/nozzle/safety)
stay uppercase, and brackets are stripped (`Level_Gantry_(2-points)` →
`level_gantry_2-points`) — legacy casing was arbitrary (`PurgeMaterial`, `before_Nozzle_Cal`,
`Short_Purge`, `abort_print` all coexisted). `Macro:` directive lines are rewritten to match.
`CanonicalMacroNamesTest` enforces this on every bundled file and every directive target — a
hand-added file with legacy casing will fail the build. See `BundledMacroMigrator`'s javadoc for
the exact renaming rules if you need to re-run the migration.

**Resolution is a ladder, not legacy scoring.** Legacy `GCodeMacros.scoreMacroFilename` weights
head/nozzle/safety equally (+2 exact / +1 generic / −2 mismatch per axis) and breaks ties by
`File.list()` filesystem order — live on the shipped set (`short_purge#N0` vs
`short_purge#RBXDV-S1` genuinely tie). `MacroResolver` instead vetoes any axis mismatch outright
and ranks survivors by fixed, strictly-decreasing weights (head 4 > nozzle 2 > safety 1), so no
two distinct exactness combinations can tie. See `PORTING_LEDGER.md` for the full fidelity record,
including the one broad category of intentional divergence from legacy
(`LadderMatchesLegacyScoringTest` proves everything else agrees, across the full real-corpus
matrix).

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.macro`) is committed and
live — the real Maven build compiles under it. `requires org.rbxslicer.postprocessor` for the
`IMacroSource` interface it implements; `requires java.desktop` is for the Swing debug app only;
`requires com.fasterxml.jackson.databind` reads `index.json` (a bare JSON string array — no
`opens` needed, there is no Jackson-bound domain type in this module). Exports
`org.rbxslicer.macro` (the library, resolver, expander, catalogue) and
`org.rbxslicer.macro.postprocessor` (the `IMacroSource` adapter); `migrate`/`debug` stay
unexported. **`requires io.avaje.inject;`** and `provides io.avaje.inject.spi.InjectExtension
with org.rbxslicer.macro.MacroModule;` — `MacroLibrary` and `MacroExpander` both carry
`@Singleton` directly (see root CLAUDE.md's "RBXSlicer" section for the reactor-wide DI story).
When adding a new package or a dependency on a JDK/third-party module, update this file and
verify with a real `mvn -o compile` — IDE diagnostics can disagree with the actual build.

## Build Commands

```bash
cd rbxslicer-macro
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
mvn exec:exec                      # MacroLibraryTestApp debug UI
```

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.macro` | `MacroLibrary` (loads the bundled set, read-only), `MacroVariant` (one bundled file, parsed from its resource path), `MacroRequest` (ambient printer/head/nozzle/safety context), `MacroResolver` (the ladder), `MacroExpander` (recursive `Macro:` directive expansion, byte-compatible with legacy `getMacroContents`), `MacroId` (the logical-macro-to-base-name-and-job-number catalogue, ported from legacy `Macro`), `NozzleUse`/`SafetyMode` (filename qualifier enums), `MacroNotFoundException`/`MacroLoadException` |
| `org.rbxslicer.macro.postprocessor` | `MacroSourceAdapter implements IMacroSource` — bound to one printer type per instance, since `IMacroSource.macroLines` has no printer-type parameter (mirrors `rbxslicer-printprofile`'s `PostProcessorSettingsAdapter`) |
| `org.rbxslicer.macro.migrate` | `BundledMacroMigrator` — one-time tool that converts the legacy catalog into this module's bundled resource set. Its *output*, not the tool itself, is what ships: see below |
| `org.rbxslicer.macro.debug` | `MacroLibraryTestApp` — Swing debug harness, `mvn exec:exec` |

## Filename Grammar

`<baseName>[#<headTypeCode>][#<nozzle>][#<safety>].gcode`, optionally under a
`<printerTypeCode>/` subdirectory (only `RBX10/` ships). Qualifier tokens are order-independent
and classified by value (a token matching `NozzleUse.forToken` is the nozzle, a token matching
`SafetyMode.forToken` is the safety mode, anything else is the head), mirroring legacy
`scoreMacroFilename`'s classification order. See `MacroVariant`'s javadoc for the full grammar and
`MacroResolver`'s javadoc for how a name and an ambient request resolve to one file.

## Bundled Macro Set

`src/main/resources/macros/*.gcode` (+ `RBX10/*.gcode`) and `index.json` are the default macro
set — 131 files, migrated once from the legacy catalog at
`openautomaker-test-environment/src/main/resources/common/openautomaker/macros` via
`BundledMacroMigrator.main(sourceDir, outputDir)`. **These files are committed to source control**
— they are not regenerated at build or run time. `index.json` exists because classpath resources
inside a jar can't be directory-listed; `MacroLibrary` reads it to know which `.gcode` files to
load. If the legacy catalog changes, re-run the migrator and commit the new output; don't
hand-edit the generated files unless fixing a one-off data bug.

Ten legacy files (all `eject_stuck_material` variants) carry a Windows-1252 curly-quote comment
and are not valid UTF-8 as-is; the migrator reads every source file as Windows-1252 (a superset of
ASCII, safe for the other 115 plain-ASCII files too) and re-encodes the output as UTF-8, matching
every other `.rbx*` format in this reactor.

macOS caveat when re-running the migrator: its default filesystem is case-insensitive, so a pure
case rename is invisible to a plain move. The migrator always writes to a fresh output directory,
never in place; after committing, verify the recorded names with
`git ls-files rbxslicer-macro/src/main/resources/macros`.

## Testing

JUnit 5 + AssertJ. `MacroLibraryTest` pins the bundled count (131) and that every `MacroId` base
name resolves. `CanonicalMacroNamesTest` enforces the naming convention on every bundled file and
directive target. `MacroResolverTest` covers each ladder behaviour, including the deliberate
all-or-nothing printer-subdirectory selection (`PORTING_LEDGER.md` lists the five files this makes
unreachable on RBX10) and the "no least-bad fallback" fix. `LadderMatchesLegacyScoringTest` is the
pinning test: a test-only `oracle.LegacyMacroScorer` reimplements legacy scoring independently of
`MacroResolver`, and the test asserts agreement across every
`(printerType × baseName × head × nozzle × safety)` combination reachable from the real bundled
set — 3720 combinations, zero unexpected divergences as of this writing. `MacroExpanderTest`
covers recursive expansion, repeated sub-macro invocation, cycle detection, and byte-diffs against
`before_print_macro_body_dice_canonical.txt` — a canonicalised twin of real captured legacy output
(`rbxslicer-postprocessor`'s golden fixture for `before_print` / RBXDV-S3 / printer RBX01), with a
second test asserting the twin differs from the legacy original only on `Macro Start`/`Macro End`
marker lines. `MacroSourceAdapterTest` exercises the `IMacroSource` contract directly. If the
bundled count changes (re-migration), update `MacroLibraryTest`'s expected count.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER` field,
no Lombok in this module). No `@JsonCreator`/`@JsonProperty` types here — `index.json` is read as
a bare `List<String>`, there is no Jackson-bound domain model.
