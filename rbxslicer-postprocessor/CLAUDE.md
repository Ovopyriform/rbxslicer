# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-postprocessor`.

## What This Is

Standalone GCode post-processing library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Rewrites sliced Cura output into
Robox-executable GCode — the stage that turns generic slicer retract/unretract into valved-nozzle
open/close manoeuvres (the `B` parameter), estimates print time and filament volume, manages
nozzle-heater timeouts, and verifies invariants on the output. Not part of the
`openautomaker-parent` reactor. Inherits version/plugin management from `rbxslicer-parent` (a
sibling module — see root CLAUDE.md) and builds standalone from this directory, Java 25.

**Status: M1-M5 complete — the port is done.** (node tree through the final orchestrator,
output writer, and statistics — see `GCODE_POSTPROCESSING.md` Milestones and `PORTING_LEDGER.md`
for exactly what landed and every quirk/bug verdict, and its M5 section specifically for two real
bugs the golden pipeline caught that unit tests and source-reading both missed). `mvn -o clean
test` — 131 tests, 0 failures. **Golden rungs A, B, and C all byte-diff green** — both the
`_robox.gcode` and `.statistics` output, against real captured legacy output, for all 3 fixtures
on all 3 rungs (`GoldenPipelineTest`, 9 cases). `src/main/java/module-info.java` declares module
`org.rbxslicer.postprocessor`. Remaining items are deliberately out of scope, not gaps — see
`PORTING_LEDGER.md`'s "Module status: complete" closing note (the 29-case `CuraGCodeParserTest`
corpus, the §11 verifier-dedup product decision, and fresh Cura 5 `SKIN`/`SKIRT`/`SUPPORT`
fixtures no legacy fixture exercises).

**JPMS status:** `requires` is `org.apache.logging.log4j` + `com.fasterxml.jackson.databind` —
confirmed by inspecting the compiled `module-info.class` directly with `javap -verbose`, not just
reading the source (source and compiled output can disagree in ways IDE diagnostics won't catch).
**`opens` is empty (0 entries)** — the plan anticipated `opens org.rbxslicer.postprocessor.stats
to com.fasterxml.jackson.databind;` alongside Jackson, but `PrintJobStatistics`'s reflection is
*self*-reflection (a class reading/writing its own declared fields, which needs no module-system
grant) and Jackson itself only ever (de)serializes already-extracted `String`/numeric/`List`/
`Map` values, never `PrintJobStatistics` itself — confirmed by removing the `opens` line and
re-running the full suite green. **Deliberately absent, unlike some siblings** — `jdk.zipfs`
(nothing here uses the NIO ZIP FileSystem provider), `java.prefs` (all preference coupling from
the legacy `RoboxProfile`/`HeadFile`/`PrinterSettingsOverrides` chain is replaced by
caller-constructed plain records — see `GCODE_POSTPROCESSING.md` §19 decision 4), and
`javafx.base` (the legacy `DoubleProperty`/`javafx.concurrent.Task`/`PrinterSettingsOverrides`/
`Printer` coupling is replaced by `DoubleConsumer`/`BooleanSupplier`/plain values — decision 6;
the module's last JavaFX import, `javafx.scene.paint.Color` in the legacy camera-trigger manager,
was dropped along with the printer-runtime half of that class in M2). `PostProcessor.processInput`
is also filesystem-agnostic unlike legacy, by design — it takes a `BufferedReader`/`IGCodeSink`
pair rather than opening `Path`s itself, so golden-diff tests (and any future embedder) can hand
it an in-memory reader/writer directly. When adding a package or a dependency on a JDK/third-party
module, verify with a real `mvn -o compile` (and re-check the compiled module descriptor, as
above) — IDE diagnostics can disagree with the actual build, and every sibling module's CLAUDE.md
flags this same gap.

**No new `rbxslicer-parent` dependency-management entries were needed.** The legacy pipeline
leaned on `org.parboiled:parboiled-java` (grammars) and `org.apache.commons:commons-math3` (2D
geometry) — both were live open decisions in an earlier pass of this doc. Both are now resolved:
hand-written recursive descent for the parser, ~70 lines of local 2D types for the geometry (see
`GCODE_POSTPROCESSING.md` §17). Neither dependency is added anywhere in `rbxslicer-*`.

## Build Commands

```bash
cd rbxslicer-postprocessor
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class, once tests exist
```

No debug app planned yet.

## Package Structure

Packages marked "M1" below exist now; the rest land in later milestones (see
`GCODE_POSTPROCESSING.md`'s Milestones section and `PORTING_LEDGER.md`'s milestone column for
what has actually landed at any point). Deliberate naming divergences from the legacy `nouveau`
package this was ported from: `nodes` →
`node` (singular, matches `org.rbxslicer.printer.protocol.packet` convention),
`nodes/providers` → `node.provider`, `nodes/nodeFunctions` → `node.iterator` (3 of its 4 files
are iterator contracts), `filamentSaver` → `heater` with the class renamed
`NozzleHeaterScheduler` (the legacy name `FilamentSaver` is actively misleading — it manages
nozzle heaters, not filament). Provider/iterator interfaces get the root CLAUDE.md's `I`-prefix,
which the legacy classes lack (`MovementProvider`, not `IMovementProvider`).

| Package | Exported | Status | Purpose |
|---|---|---|---|
| `org.rbxslicer.postprocessor` | yes | **M1-M5: done** | `PostProcessorFeature`/`PostProcessorFeatureSet`, `PostProcessingMode`, `LayerPostProcessResult`, `IGCodeSink`, `IMacroSource`, `PostProcessor` (the whole-file orchestrator, M5), `RoboxiserResult` (M5) — no `PostProcessorException` was ever needed, so none exists |
| `org.rbxslicer.postprocessor.settings` | yes | **M1-M5: done** — `PostProcessorSettings` (14 named values + 2 nozzle), `NozzleSettings`, `PrinterInfo`, `CameraTriggerInfo`, `HeadType` (M4, local 3-constant duplicate of legacy's `Head.HeadType`) | The plain immutable records that are this module's entire settings-input contract, see `GCODE_POSTPROCESSING.md` §19 decision 4. `PrintHeadInfo` from the original package-layout sketch was never needed either — dropped, not deferred |
| `org.rbxslicer.postprocessor.node` | yes | **M1: done** | The GCode event-node tree — `GCodeEventNode` + 24 concrete node classes + `SectionNode`/`IMergeableWithToolchange`/`NodeProcessingException` |
| `org.rbxslicer.postprocessor.node.provider` | yes | **M1: done** | `Movement`, `Extrusion`, `Feedrate`, `NozzlePosition`, `Comment`, `IRenderable`, provider interfaces |
| `org.rbxslicer.postprocessor.node.iterator` | yes | **M1: done** | `IIteratorWithOrigin`, `IIteratorWithStartPoint`, `ISupportsPrintTimeCalculation`, `DurationCalculationException` |
| `org.rbxslicer.postprocessor.parse` | yes | **M2: done** | `CuraGCodeParser` (hand-written recursive descent), `GCodeParseException`, `LayerParseState`, `LayerParseResult` |
| `org.rbxslicer.postprocessor.geometry` | no | **M1+M3: done** — `Vec2`/`Vec3` (M1), `Segment2`/`Geometry2D` (M3, with `CloseUtilities`) | Local 2D geometry, replaces commons-math3 |
| `org.rbxslicer.postprocessor.pass` | no | **M2: done** | `NodeRehabilitation` (§3b phases 1-3,7-8), `SpiralPrintFixer`, `CameraTriggerInserter` |
| `org.rbxslicer.postprocessor.nozzle` | no | **M2+M3: done** — `NozzleProxy` (M2, early — `NodeRehabilitation` needs it); `NozzleTreeSearch`, `CloseUtilities`, `CloseLogic`, `NozzleTaskAssignment`, `ToolAssignment`, `OpenLogic`, `ToolchangeManager` (M3) | `CloseLogic`, `CloseUtilities`, `OpenLogic`, tool assignment — the engineering core |
| `org.rbxslicer.postprocessor.time` | yes (for `OutputTimeReplay`) | **M4: done**, `OutputTimeReplay` added after | `TimeAndVolumeCalc` (firmware motion-planner port; the planner arithmetic now lives in package-private `MotionPlanner`, extracted verbatim) + `TimeCalcComponent`/`ExtruderTimeAndVolumeCalcComponent`/`TimeAndVolumeCalcResult`. `OutputTimeReplay` replays the same estimate over the written *output* gcode line by line (what a line costs: a move, a tool change, a dwell, or an untimed `M109`/`M190` heat wait) — for consumers that only have the file, e.g. `rbxslicer-ui`'s Preview playback. Exact on valve-less output; on valved output `B` is rounded to 2 dp in the file, so it lands within ~2.6% of a layer (`OutputTimeReplayGoldenTest`) |
| `org.rbxslicer.postprocessor.heater` | no | **M4: done** | `NozzleHeaterScheduler` (renamed from legacy `FilamentSaver`) |
| `org.rbxslicer.postprocessor.verify` | yes | **M4: done** | `OutputVerifier`, `VerifierResult` |
| `org.rbxslicer.postprocessor.output` | no | **M2+M5: done** — `IGCodeSink`/`BufferedGCodeWriter`, `LayerWriter`, `HeaderWriter` (M2); `FooterWriter` (M5, needs M4's `TimeAndVolumeCalcResult`; inlines `TimeUtils.convertToHoursMinutesSeconds`) | GCode writer, header/footer/layer writers — both header and footer are byte-diff verified against real golden output |
| `org.rbxslicer.postprocessor.stats` | yes, **not** opened to jackson | **M5: done** | `PrintJobStatistics` — reflection-based, field-order-sensitive `.statistics` (de)serializer. See the module-level JPMS note above for why `opens` turned out to be unnecessary |

**Never add `equals()`/`hashCode()` to `GCodeEventNode` or any node class.** Sibling lookup is
`children.indexOf(this)` — reference equality is load-bearing; adding value equality silently
breaks every sibling/index lookup in the tree.

## Reference Docs

`GCODE_POSTPROCESSING.md` in this directory is the authority for this module's behaviour. It
documents the legacy pipeline (`openautomaker-base`'s
`org.openautomaker.base.postprocessor.nouveau` package, and the reasons the sibling
non-`nouveau` `org.openautomaker.base.postprocessor` package is superseded) with `file:line`
citations, and gives an explicit **keep / keep-and-fix / drop** verdict for every behaviour so
the port doesn't inherit dead code or latent bugs blind. Read it before writing any code here.

`PORTING_LEDGER.md` in this directory is the per-behaviour fidelity record — every node-tree
quirk, legacy bug, and parser failure mode as FIXED / KEPT / DEFERRED / DROPPED, with legacy
citation, golden-diff impact, and the test that pins each verdict. Update it in the same commit
as the code that resolves each row — never as a follow-up. A milestone is not done until its
ledger rows are committed with the code, and zero rows should sit at `KEPT` with
`Pinned by = UNPINNED`.

## Testing

JUnit 5 + AssertJ. **M1 landed 33 tests, all green** (verify: `mvn -o clean test`):
`GCodeEventNodeTest` (16, ported from the legacy suite verbatim — before `GCodeEventNode` itself
was written), `ExtrusionNodeTest` (2), quirk-pinning tests for Q-a through Q-g
(`node.provider.ExtrusionTest`, `FeedrateTest`, `NozzlePositionTest`, `node.SectionNodeRenderTest`,
`node.NodeCopyCommentQuirkTest`), `helpers.TestDataGeneratorTest` (2, smoke-testing the ported
`TestDataGenerator`/`LayerDefinition`/`ToolDefinition` fixture engine), and
`settings.PostProcessorSettingsTest` (2).

**M2 added a byte-diff golden harness** (`GCODE_POSTPROCESSING.md` §20) against captured legacy
output — the strongest correctness oracle available, since every legacy end-to-end test
(`PostProcessorTest`, `CloseLogicTest`) is commented out. Golden fixtures live under
`src/test/resources/golden/{input,expected}/`, captured via the `@Disabled`-by-default
`GoldenCaptureTest` in `openautomaker-base` — never hand-edited. Rungs A (valve-less) and B (SM
valved) are captured for all 3 legacy fixtures; `HeaderWriterGoldenTest` byte-diffs the header
writer against real captured output. M2 also added `CuraGCodeParserFailureModeTest` (5, pinning
P-01/P-02/P-04/P-05/P-06) and `CuraGCodeParserFixtureSmokeTest` (3, parses all 3 real fixtures
end-to-end without throwing).

**M3 added 33 more tests** (89 total, all green): `CloseUtilitiesTest` (3, hand-computed
orthogonal/collinear intersection geometry), `CloseLogicTest` (8, all three close-decision-tree
branches, both close strategies, the B-01/B-02 fixes), `NozzleTaskAssignmentTest` (5),
`ToolAssignmentTest` (5, 4 of which revive `NozzleAssignmentUtilitiesTestIgnore`'s live tests
under a real name, plus a new B-07 pin), `NozzleTreeSearchTest` (1, revives the one live
`NodeManagementUtilitiesTestIgnore` test whose method still has a real caller),
`OpenLogicTest` (3), `ToolchangeManagerTest` (5), and `InterleavedAssignAndOpenLoopTest` (1,
pins the plan's Hazard-1 requirement that tool-assignment and open-insertion run as a single
per-layer loop). See `PORTING_LEDGER.md`'s M3 status section for exactly which of the two
`*TestIgnore` suites' tests were ported vs. found to test already-dead legacy methods (and
dropped with citations) vs. found to already be covered by M2's `NodeRehabilitationTest`.

**M4 added 23 more tests** (112 total, all green): `TimeAndVolumeCalcTest` (4, the firmware
motion-planner's node-stamping behaviour), `NozzleHeaterSchedulerTest` (12, renamed from the
legacy `FilamentSaverTest` — all 12 live legacy cases ported mechanically, zero behavioural
surprises), `OutputVerifierTest` (7 — the 5 ported legacy cases, which only ever pin the "no
false positive" path, plus 2 fresh cases that actually trigger `EXTRUDE_NO_HEAT`/
`EXTRUDE_NOT_FULLY_OPEN`, a real coverage gap the legacy suite itself never closed). Fixed ledger
row B-08 (volume double-count); kept N-07/N-08 (feedrate-in-force quirks, confirmed real against
actual golden fixture text, not theoretical) and N-09 (verifier dedup, an open product decision)
bug-compatible — see `PORTING_LEDGER.md`.

**M5 added the final 19 tests (131 total, all green) and closed the port.** `GoldenPipelineTest`
(9 dynamic tests — all 3 fixtures × all 3 rungs) runs `PostProcessor` end-to-end and byte-diffs
both the `_robox.gcode` and `.statistics` output against real captured legacy output, reading
settings from each fixture's `.manifest.json`. `PrintJobStatisticsTest` (3), `MCodeNodeTest` (6,
fresh — closes the S/T-semantics gap the dead `RoboxGCodeParserTest` used to cover),
`FooterWriterGoldenTest` (1, byte-diff against the real captured footer). Building the golden
pipeline caught two real defects unit tests and careful source-reading had both missed —
`ExtrusionDirective` not inheriting `feedrateInForce` (ledger N-10, an M2-era misreading of the
legacy grammar) and an M2-era B-05 "fix" that crashes `CloseLogic` on real input (reverted) — see
`PORTING_LEDGER.md`'s M5 section for the full story, including a false-positive-matching bug
found and fixed in the golden-*capture* harness itself while adding rung C.

**Deliberately out of scope, not gaps — nothing left deferred:** the 29-case
`CuraGCodeParserTest` corpus was never translated case-by-case (the fixture-based smoke test plus
5 failure-mode tests plus the golden byte-diffs already exercise the same grammar surface with
stronger real-world signal); the §11 verifier-dedup question (ledger N-09) is an open *product*
decision, not an implementation gap; fresh Cura 5 fixtures covering `SKIN`/`SKIRT`/`SUPPORT`/
`SUPPORT-INTERFACE` were never authored (no legacy fixture exercises those section types, and
none of the 9 golden cases needed them to pass).

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).
