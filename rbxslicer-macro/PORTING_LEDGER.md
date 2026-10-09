# PORTING_LEDGER.md

Per-behaviour fidelity record for the `rbxslicer-macro` port from legacy
`openautomaker-base`'s `org.openautomaker.base.printerControl.comms.commands.GCodeMacros` +
`org.openautomaker.base.configuration.Macro`. Verdicts: **FIXED** (legacy defect corrected),
**KEPT** (legacy behaviour preserved deliberately), **DROPPED** (legacy behaviour not carried
forward), **CHANGED** (deliberate, non-defect divergence), **NON-ISSUE** (looked like a bug,
verified it isn't).

## Resolution algorithm

| # | Behaviour | Legacy citation | Verdict | Pinned by |
|---|---|---|---|---|
| R-1 | Deterministic ladder replaces flat +2/+1/−2 scoring. Legacy weights head/nozzle/safety equally and breaks ties by `File.list()` filesystem order — live on the shipped set: `short_purge#N0` (nozzle exact, head generic) and `short_purge#RBXDV-S1` (head exact, nozzle generic) both score 4 for a nozzle-0 request on an RBXDV-S1 head. The ladder uses fixed, strictly-decreasing axis weights (head 4 > nozzle 2 > safety 1) so no two distinct exactness combinations can tie. | `GCodeMacros.java:284-342`, `:370-453` | FIXED | `MacroResolverTest.headExactBeatsNozzleExact_fixesLegacyTie` |
| R-2 | No least-bad fallback, generalised: legacy has no score floor, and a candidate that mismatches on one axis can still win globally if its other two axes score well enough — at most `+2` (2 exact − 1 mismatch, e.g. head+nozzle exact, safety mismatched: `2+2-2=2`), which is always less than the minimum possible score of a fully axis-compatible candidate (`+1` per axis minimum → `≥3`), so this only ever surfaces when *every* candidate mismatches on some axis and legacy still returns the least-bad one rather than failing. The ladder vetoes any single-axis mismatch outright — `MacroNotFoundException` instead of silently resolving to (and running on the printer) a wrong-head/wrong-nozzle/wrong-safety file. | `GCodeMacros.java:316-322` (`indexOfHighestScoringFilename` can never end up `< 0` once any file matches the base name, since `highestScore` starts at `-999`) | FIXED | `MacroResolverTest.wrongConcreteHeadIsNeverSelectedAsALeastBadFallback`; the general case (every `MacroNotFoundException` in the ladder corresponds to legacy resolving *something*) is proved for the full real-corpus matrix by `LadderMatchesLegacyScoringTest` |
| R-3 | Case handling made consistently case-insensitive throughout (`String.CASE_INSENSITIVE_ORDER`-equivalent `equalsIgnoreCase` comparisons), matching `PrinterDefinitionLibrary`'s precedent. Legacy uppercases the filename for its prefix filter (`FilenameStartsWithFilter`) but compares head codes with case-sensitive `.equals()` in `scoreMacroFilename`. | `FilenameStartsWithFilter.java:22-30` vs `GCodeMacros.java:414-421` | FIXED | `MacroResolverTest` (all resolutions use mixed-case real head/printer codes) |
| R-4 | All-or-nothing printer-subdirectory selection: if the printer type has *any* file for a base name, the entire ladder runs inside that subdirectory — the base directory is not consulted for that macro at all, even per-variant. `RBX10/` has no unqualified variant for 5 base names' `#RBXDV-S1` files (`home_all_axis_in_sequence`, `level_gantry_2-points`, `speed_test`, `x_test`, `z_test`), making those 5 files unreachable on RBX10: `RBX10/x_test.gcode` is always chosen over `x_test#RBXDV-S1.gcode` for an RBX10 printer with an RBXDV-S1 head, since RBX10 has *a* `x_test` file (the bare one) and that alone locks resolution to `RBX10/`. Printer geometry outranks head tuning — `RBX10/before_print.gcode` differs from the base copy only in bed coordinates (`G0 X150 Y105 Z5` vs `G0 X105 Y75 Z5`), so crossing directories per-variant risks handing an RBX10 printer RBX01 bed coordinates. | `GCodeMacros.java:258-268` (`existsMacrosForPrinterType`, called with the qualifier-stripped base name) | KEPT | `MacroResolverTest.variantAbsentFromPrinterSubdirectoryDoesNotFallBackToBaseDirectory` (base-name-level fallback: `MacroResolverTest.baseNameAbsentFromPrinterSubdirectoryFallsBackToBaseDirectory`, also pins legacy `GCodeMacrosTest:82-90`) |
| R-5 | `#S` (safeties-on) is never selected. `getMacroContents` maps `requireSafetyFeatures == true` to "don't care" (`DONT_CARE`/`null`), not `SAFETIES_ON` — only `#U` is ever specifically requested, and only `#U` files ship (no `#S` file exists in the bundled set). `SafetyMode.SAFETIES_ON` is kept in the enum for filename-grammar completeness even though nothing production requests it. | `GCodeMacros.java:176` | KEPT | `MacroExpanderTest.bannerReflectsSafetyFeatureRequest` (banner text only — no test exercises `#S` selection since no such file exists to select) |
| R-6 | `checkNoSpecialisedMacrosFound` — the documented "no printer type ⇒ no specialisations may exist" invariant — has an empty body in legacy, so it was never actually enforced. Not resurrected: a request with no printer type simply uses the base directory, same as legacy's real (as opposed to documented) behaviour. | `GCodeMacros.java:254-256`, `:284-288` | DROPPED | N/A — absence of a check has no positive behaviour to pin |
| R-7 | Cycle-detection stack uses `addLast`/`removeLast` (chronological order) rather than a literal `push`/`pop` LIFO stack, so the reported chain reads outer-to-inner (`"a->b->a"`), matching legacy's `ArrayList.add()` + forward iteration. A first attempt using `Deque.push`/`pop` (prepend/remove-head) produced the reversed `"b->a->a"` — caught by the test itself. | `GCodeMacros.java:200-240` (`parentMacros` is a plain `ArrayList`, appended and iterated in insertion order) | FIXED | `MacroExpanderTest.circularReferenceThrowsWithTheChainInTheMessage` |
| R-8 | `parentMacros.add(cleanedMacroName)` / `.remove(macroName)` asymmetry in legacy looks like a stack-unwind bug (adding the cleaned name, removing the raw one) but isn't: `cleanMacroName` is idempotent and every sub-macro name arrives already stripped of the `Macro:` prefix by the caller, so the two strings are equal in every reachable call. The port's `addLast(cleaned)`/`removeLast()` sidesteps the question entirely (stack semantics, not remove-by-value), which is strictly more robust regardless. | `GCodeMacros.java:205`, `:228` | NON-ISSUE | N/A — no observable behaviour difference to pin |

## Filenames

| # | Behaviour | Legacy citation | Verdict | Pinned by |
|---|---|---|---|---|
| F-1 | Bundled filenames canonicalised: base name lowercase, qualifier tokens (head/nozzle/safety) uppercase, brackets stripped. Legacy casing was arbitrary and inconsistent across the 125-file set (`PurgeMaterial`, `before_Nozzle_Cal`, `Short_Purge`, `abort_print` all coexisted with no pattern). `Macro:` directive lines are rewritten to match by `BundledMacroMigrator`. Cosmetic to resolution (matching stays case-insensitive per R-3) but visible in `MacroExpander`'s marker-line output. | N/A — a new convention, not a legacy behaviour | CHANGED | `CanonicalMacroNamesTest`; `MacroExpanderTest.canonicalFixtureDiffersFromTheCapturedLegacyOriginalOnlyOnMacroMarkerLines` proves the rename touches *only* `; Macro Start -`/`; Macro End -` lines against real captured legacy output |
| F-2 | `Level_Gantry_(2-points)` is the only bracketed name in the corpus; brackets are stripped (not replaced), giving `level_gantry_2-points`. Chosen over the more legible `level_gantry_two_points` as the minimal reading of "remove brackets" — flag if the more legible form is preferred instead. | N/A | CHANGED | `MacroIdTest.levelGantryTwoPointsPointsAtTheBracketedFileNowResolved` |
| F-3 | Ten legacy files (all `eject_stuck_material` variants) carry a Windows-1252 curly-quote comment and are not valid UTF-8. `BundledMacroMigrator` reads every source file as Windows-1252 (ASCII-compatible, safe for the other 115 files too) and writes UTF-8 output. | N/A — a latent legacy encoding bug this port had to resolve to read the files at all | FIXED | Manually verified during migration (`file`/`xxd` on the migrated output); no automated test, since `MacroLibraryTest`'s classpath load would already fail loudly on a bad encoding |

## Macro catalogue (`MacroId`, ported from legacy `Macro`)

| # | Legacy entry | Points at | Verdict |
|---|---|---|---|
| C-1 | `LEVEL_Y` | `"level_Y"` — no such file anywhere in the bundled set | DROPPED |
| C-2 | `MOTE_INITIATED_PURGE` | `"Mote_PurgeMaterial"` — no such file in the bundled set (exists only in the stale legacy `InstallDir/Common/Macros` test fixtures, which use an older `_`-separated naming convention and are not the migration source) | DROPPED |
| C-3 | `LEVEL_GANTRY_TWO_POINTS` | same base name as `LEVEL_GANTRY` (`"level_gantry"`) in legacy, leaving `Level_Gantry_(2-points).gcode` unreferenced by the catalogue entirely | FIXED → now points at `"level_gantry_2-points"` |
| C-4 | i18n key field | dropped — `rbxslicer-ui` owns its own `i18n.Messages`; no library module carries UI strings | DROPPED |
| C-5 | (none — new entry) `HOME_ALL_AXIS_IN_SEQUENCE` | `"home_all_axis_in_sequence"`, job number `M24`. Lets the Monitor page's home button run just the homing sequence, without `home_all`'s trailing `M84` (motors off). `M24` because job numbers are never reused and `M23` was the highest legacy number issued | ADDED |

Pinned by `MacroIdTest`, `MacroLibraryTest.everyMacroIdBaseNameResolvesToABundledVariant`.

## Module status: complete

Storage, resolution, expansion, the `IMacroSource` seam, and the macro catalogue are all ported.
30 tests green (`mvn -o clean test`), including a full-matrix equivalence proof against legacy
scoring (`LadderMatchesLegacyScoringTest`, 3720 combinations, zero unexpected divergences) and a
byte-diff against real captured legacy output (`MacroExpanderTest`'s golden test). Nothing left
deferred.
