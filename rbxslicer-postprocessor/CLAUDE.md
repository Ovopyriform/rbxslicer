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

**Status: M1 + M2 + M3 complete** (node tree through tool-assignment/nozzle close-open logic —
see `GCODE_POSTPROCESSING.md` Milestones and `PORTING_LEDGER.md` for exactly what landed and
every quirk/bug verdict). M4 (time/volume estimation, heater scheduling, verification) is next.
`src/main/java/module-info.java` declares module `org.rbxslicer.postprocessor`. Two items
deliberately deferred rather than silently skipped, both tracked in `PORTING_LEDGER.md`'s Status
section: the 29-case `CuraGCodeParserTest` corpus translation (M2), and the golden rung B
byte-diff (M3's plan-stated gate — needs the M4/M5 orchestrator to exist first; M3 is instead
gated on full per-branch `CloseLogic` unit coverage, a revived-suite audit, and a dedicated test
pinning the interleaved-loop requirement).

**JPMS status:** `requires` is currently exactly `org.apache.logging.log4j` — confirmed by
inspecting the compiled `module-info.class` directly with `javap -verbose`, not just reading the
source (source and compiled output can disagree in ways IDE diagnostics won't catch). Jackson
(`requires com.fasterxml.jackson.databind` + a matching `opens org.rbxslicer.postprocessor.stats`)
arrives only with the final milestone's `PrintJobStatistics`. **Deliberately absent, unlike some
siblings** — `jdk.zipfs` (nothing here uses the NIO ZIP FileSystem provider), `java.prefs` (all
preference coupling from the legacy `RoboxProfile`/`HeadFile`/`PrinterSettingsOverrides` chain is
replaced by caller-constructed plain records — see `GCODE_POSTPROCESSING.md` §19 decision 4), and
`javafx.base` (the legacy `DoubleProperty`/`javafx.concurrent.Task`/`PrinterSettingsOverrides`/
`Printer` coupling is replaced by `DoubleConsumer`/`BooleanSupplier`/plain values — decision 6;
the module's last JavaFX import, `javafx.scene.paint.Color` in the legacy camera-trigger manager,
is dropped along with the printer-runtime half of that class in M2). When adding a package or a
dependency on a JDK/third-party module, verify with a real `mvn -o compile` (and re-check the
compiled module descriptor, as above) — IDE diagnostics can disagree with the actual build, and
every sibling module's CLAUDE.md flags this same gap.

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
| `org.rbxslicer.postprocessor` | yes | **M1+M2: partial** — enums, `LayerPostProcessResult`, `IGCodeSink`, `IMacroSource` landed; `PostProcessor`, `PostProcessorResult`, `PostProcessorException` land in M5 | `PostProcessorFeature`/`PostProcessorFeatureSet`, `PostProcessingMode`, `LayerPostProcessResult`, `IGCodeSink`, `IMacroSource` now; `PostProcessor`, `PostProcessorResult`, `PostProcessorException` later |
| `org.rbxslicer.postprocessor.settings` | yes | **M1+M2: partial** — `PostProcessorSettings` (now 13 named values + 2 nozzle, corrected from an initial undercount), `NozzleSettings`, `PrinterInfo`, `CameraTriggerInfo` landed; `PrintHeadInfo` lands in M5 as its consumer needs it | The plain immutable records that are this module's entire settings-input contract, see `GCODE_POSTPROCESSING.md` §19 decision 4 |
| `org.rbxslicer.postprocessor.node` | yes | **M1: done** | The GCode event-node tree — `GCodeEventNode` + 24 concrete node classes + `SectionNode`/`IMergeableWithToolchange`/`NodeProcessingException` |
| `org.rbxslicer.postprocessor.node.provider` | yes | **M1: done** | `Movement`, `Extrusion`, `Feedrate`, `NozzlePosition`, `Comment`, `IRenderable`, provider interfaces |
| `org.rbxslicer.postprocessor.node.iterator` | yes | **M1: done** | `IIteratorWithOrigin`, `IIteratorWithStartPoint`, `ISupportsPrintTimeCalculation`, `DurationCalculationException` |
| `org.rbxslicer.postprocessor.parse` | yes | **M2: done** | `CuraGCodeParser` (hand-written recursive descent), `GCodeParseException`, `LayerParseState`, `LayerParseResult` |
| `org.rbxslicer.postprocessor.geometry` | no | **M1+M3: done** — `Vec2`/`Vec3` (M1), `Segment2`/`Geometry2D` (M3, with `CloseUtilities`) | Local 2D geometry, replaces commons-math3 |
| `org.rbxslicer.postprocessor.pass` | no | **M2: done** | `NodeRehabilitation` (§3b phases 1-3,7-8), `SpiralPrintFixer`, `CameraTriggerInserter` |
| `org.rbxslicer.postprocessor.nozzle` | no | **M2+M3: done** — `NozzleProxy` (M2, early — `NodeRehabilitation` needs it); `NozzleTreeSearch`, `CloseUtilities`, `CloseLogic`, `NozzleTaskAssignment`, `ToolAssignment`, `OpenLogic`, `ToolchangeManager` (M3) | `CloseLogic`, `CloseUtilities`, `OpenLogic`, tool assignment — the engineering core |
| `org.rbxslicer.postprocessor.time` | no | M4 | Print-time/volume estimation (firmware motion-planner port) |
| `org.rbxslicer.postprocessor.heater` | no | M4 | `NozzleHeaterScheduler` |
| `org.rbxslicer.postprocessor.verify` | yes | M4 | `OutputVerifier`, `VerifierResult` |
| `org.rbxslicer.postprocessor.output` | no | **M2: partial** — `IGCodeSink`/`BufferedGCodeWriter`, `LayerWriter`, `HeaderWriter` landed (header byte-diff verified against real golden output); `FooterWriter` lands in M5 (needs M4's `TimeAndVolumeCalcResult`) | GCode writer, header/footer/layer writers |
| `org.rbxslicer.postprocessor.stats` | yes + opens to jackson | M5 | `PrintJobStatistics` |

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

**Deliberately deferred, not silently skipped:** the 29-case `CuraGCodeParserTest` corpus has not
been translated case-by-case — see `PORTING_LEDGER.md`'s Status section for why, and revisit
before considering M2 formally closed if a parser bug surfaces that isolated cases would have
caught earlier. The golden rung B byte-diff (M3's plan-stated gate) needs the M4/M5 orchestrator
to exist and is deferred to M5 — see `PORTING_LEDGER.md`. `FilamentSaverTest`/
`OutputVerifierTest`/`TimeAndVolumeCalcTest` (M4, built on the `TestDataGenerator` that landed in
M1) remain outstanding on schedule. Legacy fixtures are pre-Cura-4 dialect while the live parser
is `Cura4PlusGCodeParser` — there are no Cura 4/5 fixtures in the legacy repo, and no
`SKIN`/`SKIRT`/`SUPPORT`/`SUPPORT-INTERFACE` section anywhere in the three large fixtures; fresh
Cura 5 fixtures covering those gaps still need authoring.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, `@JsonCreator`/`@JsonProperty` for Jackson types, no Lombok in this module).
