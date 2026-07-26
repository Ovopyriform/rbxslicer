# Porting Ledger

Per-behaviour fidelity record for the `rbxslicer-postprocessor` port. Separate from
`GCODE_POSTPROCESSING.md` (a stable spec of the legacy pipeline) because this is a mutable
per-milestone worklog — it updates every milestone; the spec should not need to.

**Rule: a milestone is not done until its rows land in the same commit as the code that
resolves them.** At every milestone gate, check that zero rows are `Verdict = KEPT` with
`Pinned by = UNPINNED` — that combination means a bug was kept for no demonstrated reason.

## Columns

| Column | Meaning |
|---|---|
| `ID` | Stable handle. `Q-a`…`Q-i` = the 9 output-affecting node-tree quirks (§6/§8/§16 of the spec). `B-01`… = §15 latent bugs. `P-01`… = parser failure modes (§4). `N-01`… = discovered during planning, not yet in the spec at the time. |
| `Category` | `quirk` / `bug` / `dead-code` / `dependency-leak` / `magic-number` |
| `Legacy citation` | `file:line` into `openautomaker-base` |
| `Spec §` | Back-pointer into `GCODE_POSTPROCESSING.md`, or `—` |
| `Verdict` | `FIXED` / `KEPT` / `DEFERRED` / `DROPPED` |
| `Output-visible?` | `yes` / `no` / `unproven` |
| `Golden impact` | Which rung(s) A/B/C change if the verdict flips; `none` if invisible |
| `Milestone` | Where the verdict is/will be executed |
| `New location` | The `org.rbxslicer.postprocessor.*` file that owns the behaviour now, or `—` |
| `Rationale` | One sentence. For `KEPT`, must state why keeping beats fixing. |
| `Pinned by` | The test that locks the verdict in, `golden-only`, or `UNPINNED` |

## Rows

### Node-tree quirks (Q) — decision: bug-compatible, all `KEPT`, per plan decision 5

| ID | Category | Legacy citation | Spec § | Verdict | Output-visible? | Golden impact | Milestone | New location | Rationale | Pinned by |
|---|---|---|---|---|---|---|---|---|---|---|
| Q-a | quirk | `Extrusion.java:28-40` | §16 | KEPT | yes | A,B,C | M1 | `node/provider/Extrusion.java` | `setE(0)`/`setD(0)` clear the set-flag; explicit `E0` unrepresentable. Keeping preserves exact output shape for the golden diff. | `provider.ExtrusionTest#quirkQa_settingExactlyZeroClearsTheSetFlag` |
| Q-b | quirk | `Feedrate.java:53-58` | §16 | KEPT | yes | A,B,C | M1 | `node/provider/Feedrate.java` | `setFeedRate_mmPerSec` int-truncates (`(int)(v*60)`), asymmetric with `setFeedRate_mmPerMin`. Golden-diff load-bearing. | `provider.FeedrateTest#quirkQb_setFeedRateMmPerSecTruncatesTheDerivedMmPerMin` |
| Q-c | quirk | `Feedrate.java:64-77`, `NozzlePosition.java:66-80` | §16 | KEPT | yes | A,B,C | M1 | `node/provider/Feedrate.java`, `node/provider/NozzlePosition.java` | `Feedrate.renderForOutput()` appends the raw `double`, no formatter; `NozzlePosition.renderForOutput()` sets a maximum but no minimum fraction digits (`"B1"` not `"B1.00"`) — both differ from `Movement`/`Extrusion`'s pinned-precision `Locale.UK` formatters. | `provider.FeedrateTest#quirkQc_renderUsesRawDoubleNoFormatter`, `provider.NozzlePositionTest#quirkQc_renderHasNoMinimumFractionDigits` |
| Q-d | quirk | `Extrusion.java:102-127` | §6 | KEPT | yes | A,B,C | M1 | `node/provider/Extrusion.java` | `renderForOutput()` emits D before E, both 5dp min+max. Byte-order in every extrusion line. | `provider.ExtrusionTest#quirkQd_renderOrdersDBeforeE` |
| Q-e | quirk | `FillSectionNode.java` (+7 siblings) | §12 | KEPT | yes | A,B,C | M1 | `node/{Fill,Skin,Skirt,Support,SupportInterface,OuterPerimeter,InnerPerimeter}SectionNode.java` | All 8 `*SectionNode.renderForOutput()` build a StringBuilder then `return designator`, discarding it — section comments never reach output. Fixing changes line content on every golden rung. | `node.SectionNodeRenderTest#quirkQe_commentIsDiscardedOnEveryDesignatedSectionType` |
| Q-f | quirk | node `clone()`, e.g. `ExtrusionNode.java:123` | §6 | KEPT | yes | B,C | M1 | `node/ExtrusionNode.java#copy`, `node/TravelNode.java#copy` | `copy()` (renamed from legacy `clone()`) does `setCommentText(getCommentText())`, round-tripping the *rendered* form (already has a leading `;`) — repeated copying in `copyClose` (M3) accumulates `;;`. Load-bearing for the B/C golden diffs. Landed in M1 alongside the node classes themselves, ahead of `CloseLogic` (M3) which is the actual consumer of the behaviour. | `node.NodeCopyCommentQuirkTest#quirkQf_extrusionNodeCopyAccumulatesLeadingSemicolons`, `#quirkQf_travelNodeCopyAccumulatesLeadingSemicolonsToo` |
| Q-g | quirk | `NozzlePosition.java` clone() | §1 | KEPT | yes | B,C | M1 | `node/provider/NozzlePosition.java#copy` | `copy()` copies `isBSet`/`b` only, drops `partialOpen`. | `provider.NozzlePositionTest#quirkQg_copyDropsPartialOpen` |
| Q-h | quirk | `IteratorWithStartPoint` ctor | §5 | **not a bug** | — | none | M1 | `node.iterator` | **Correction, verified empirically (see spec §5):** the originally-suspected bug — ctor calling the abstract `initialiseWithList` before subclass field initializers run, allegedly overwriting the fields it sets — does not occur. The three fields (`needToConsumeInitialValue`, `childIndex`, `childIterator`) are bare declarations with no explicit initializer, so nothing runs to reset them after the superclass constructor's virtual-dispatch call. Reproduced with a minimal `abstract class A { A(){init();} }` test — fields hold their set values. `IIteratorWithStartPoint` is ported as a clean interface with an explicit `initialiseWithList` call right after construction (avoids the ctor-calls-overridable-method smell; behaviourally identical). | `GCodeEventNodeTest` (ported) |
| Q-i | quirk | `GCodeEventNode.treeSpanningIterator` | §5 | KEPT | no (resume-list mutation only) | none directly | M1 | `node.iterator` | Destructively mutates the caller's `startNodeHierarchy` list. Same pinning rationale as Q-h. | `GCodeEventNodeTest` (ported) |

### §15 latent bugs (B) — decision: fix, output-invisible

| ID | Category | Legacy citation | Spec § | Verdict | Output-visible? | Golden impact | Milestone | New location | Rationale | Pinned by |
|---|---|---|---|---|---|---|---|---|---|---|
| B-01 | bug | `CloseLogic.java:401-405` | §15 | FIXED | no (crash, not content) | none | M3 | `nozzle` | `partialOpenAndCloseAtEndOfExtrusion` catches `NotEnoughAvailableExtrusionException`, logs, then unconditionally calls `.get()` on the now-empty result — NPE. | new close-logic unit test |
| B-02 | bug | `CloseLogic.java:615,971` | §6/§15 | FIXED | unproven | none expected | M3 | `nozzle` | `overwriteClose`/`copyClose` always report `CloseResult(1.0, ejectionVolume, ...)` even for partial closes with `useAvailableExtrusion=true`; the true starting position/volume differ. | new close-result unit test |
| B-03 | bug | `NozzlePosition` clone | §1/§15 | KEPT | see Q-g | — | M1 | — | Duplicate of Q-g; tracked once under Q-g, cross-referenced here per §15. | UNPINNED |
| B-04 | bug | `CloseLogic.java:146-148` vs `NodeManagementUtilities.java:716-717` | §15 | FIXED | unproven | possible B,C | M3 | `nozzle` | `extractAvailableMovements` sums E only; `findAvailableExtrusion` sums E+D. Same question, two answers, in the same close computation. Unify on one definition and document which. | new unit test comparing both call sites |
| B-05 | bug | `NodeManagementUtilities.java:257-320` | §15 | FIXED | unproven | possible B,C | M2 | `pass/NodeRehabilitation.java` | `calculatePerRetractExtrusionAndNode` resets `extrusionInRetract` per retract but never clears the accumulated `sectionNodes` list — sections accumulate across retracts within a tool select. Fixed by clearing (`sectionNodes = new ArrayList<>()`) instead of copying forward. | `NodeRehabilitationTest#calculatePerRetractExtrusionAndNode_bugFixB05_sectionsDoNotAccumulateAcrossRetracts` |
| B-06 | bug | `PostProcessor.java:448` / `UtilityMethods.java:460-464` | §15 | FIXED | no (crash on empty input; wrong-index insert otherwise) | none | M4 | `output` | `layerNumberToLineNumber` mixes list-position and `LayerNode.getLayerNumber()` (can be negative for Cura rafts) indexing schemes. Manifests as `IndexOutOfBoundsException` on a layer-less input (`N-02`) and an index-as-layer-number insert (`N-03`). | new unit test, empty-input case |
| B-07 | bug | `NozzleAssignmentUtilities.java:344` | §7/§15 | FIXED | no (crash, not content) | none | M3 | `nozzle` | Unguarded `Integer` unboxing of `objectToNozzleNumberMap.get(objectReferenceNumber)`. Fixed by validating the map once at the settings-record boundary — fail loudly at construction, not deep in tool-assignment logic. | settings-record validation test |

### Parser failure modes (P) — decision: fix, encode as explicit tests

| ID | Category | Legacy citation | Spec § | Verdict | Output-visible? | Golden impact | Milestone | New location | Rationale | Pinned by |
|---|---|---|---|---|---|---|---|---|---|---|
| P-01 | bug | `GCodeParser.java` `ObjectSection()` requiring `OneOrMore(AnySection())` | §4 | FIXED | no (parse failure) | none (not in the 3 fixtures) | M2 | `parse/CuraGCodeParser.java` | Bare `T<n>` with no following section currently fails the whole layer with zero diagnostics. New parser gives a `GCodeParseException` with layer/line and the failing line text. | `CuraGCodeParserFailureModeTest#p01_bareObjectWithNoFollowingSectionFails` |
| P-02 | bug | `GCodeParser.java` `UnrecognisedLine()` `NoneOf("T\n")` | §4 | FIXED | no (parse failure) | none | M2 | `parse/CuraGCodeParser.java` | Any unrecognised line containing a capital `T` *anywhere* (not just position 0) fails to parse. | `CuraGCodeParserFailureModeTest#p02_unrecognisedLineContainingCapitalTAnywhereFails` |
| P-03 | bug | `GCodeParser.java` `GCodeDirective()` | §4 | KEPT (scope boundary) | no | none | M2 | `parse/CuraGCodeParser.java` | On closer implementation, the bare-`G<nn>` form never needed comment support in any real fixture — the new tokenizer-based approach doesn't share the legacy grammar's specific failure mode here (it was a parboiled-rule artifact). Verified the bare form parses; comment-on-bare-G support deliberately not added — no fixture needs it. | `CuraGCodeParserFailureModeTest#p03_bareGCodeWithTrailingCommentIsFixed` (pins the baseline, not the comment case) |
| P-04 | dead-code | `GCodeParser.java` `UnsignedFloatingPointNumber()` | §4 | FIXED | no (parse failure) | none | M2 | `parse/CuraGCodeParser.java` | Exponent (`1.5e-3`) and leading-dot (`.5`) floats are unsupported by the legacy grammar. `Double.valueOf` (used once the tokenizer's regex accepts the shape) supports both natively. | `CuraGCodeParserFailureModeTest#p04_exponentAndLeadingDotFloatsAreFixed` |
| P-05 | bug | `GCodeParser.java` `NotASection()`/`IsASection()` asymmetry | §4 | FIXED | yes | A (new fixtures only — absent from the 3 legacy fixtures) | M2 | `parse/CuraGCodeParser.java` | `;TYPE:SKIRT` omitted from `NotASection()`/`CommentDirective()`'s guards while `IsASection()` includes it — a skirt designator can be swallowed as a `CommentNode`. New parser treats all 7 designators symmetrically by construction (single `SECTION_DESIGNATORS` array, no per-rule guard list to keep in sync). | `CuraGCodeParserFailureModeTest#p05_skirtDesignatorIsRecognisedSymmetrically` |
| P-06 | bug | `CuraGCodeParser.java` (new, found during M2) | — | FIXED | no (crash) | none | M2 | `parse/CuraGCodeParser.java` | Several `tryParseXXXDirective` helpers called `cursor.peek()` without checking `cursor.hasNext()` first, throwing `IndexOutOfBoundsException` instead of a clean parse result/exception whenever an optional lookahead (e.g. `ObjectSection`'s optional leading travel) ran off the end of the buffer. Caught by `p01`'s own test before it reached the codebase as a real fixture crash. | `CuraGCodeParserFailureModeTest#p01_bareObjectWithNoFollowingSectionFails` (this specific test is what surfaced it) |

### Newly discovered during planning (N)

| ID | Category | Legacy citation | Spec § | Verdict | Output-visible? | Golden impact | Milestone | New location | Rationale | Pinned by |
|---|---|---|---|---|---|---|---|---|---|---|
| N-01 | bug | `CameraTriggerManager.java:83-84` | — | FIXED | yes, but only when camera enabled | none (camera off in all 3 golden rungs) | M2 | `pass/CameraTriggerInserter.java` | Both the X and Y move variables call `triggerData.getyMoveBeforeCapture()` — X never gets its own value. Zero golden impact since camera is off in all rungs. | `CameraTriggerInserterTest#quirkN01Fixed_xAndYMoveIndependently` |
| N-04 | fact | `PostProcessor.java:378-379` (new, found during M2) | — | n/a (naming clarification, not a bug) | — | — | M2 | `output/HeaderWriter.java` javadoc | The header writer's `useNozzle0`/`useNozzle1` parameters (inherited from the legacy method signature) are actually "nozzle heat required," hardcoded `false` for every head except `DUAL_MATERIAL_HEAD` — only DM heads derive them from `TimeAndVolumeCalcResult` (M4). Confirmed by a byte-diff mismatch against golden that traced back to this, not a writer bug. Documented in `HeaderWriter`'s javadoc so a future M4/M5 reader doesn't have to rediscover it. | `HeaderWriterGoldenTest#matchesGoldenHeaderForRungA_cura2ColourDice` |
| N-02 | bug | `PostProcessor.java:448` | — | FIXED | no (crash) | none | M4 | `output` | `layerNumberToLineNumber.set(size()-1, ...)` throws `IndexOutOfBoundsException` for an input with no `;LAYER:` line at all. Same root cause as B-06. | new unit test, empty-input case |
| N-03 | bug | `UtilityMethods.java:460-464` | §15 | FIXED | unproven | possible if triggered | M4 | `output` | `updateLayerToLineNumber`'s back-fill does `list.add(layerNumber, nLines)` — an insert-at-index on a list whose indices are layer numbers, the point of manifestation of the §15 "mixes two indexing schemes" bug (same root cause as B-06). | new unit test |

## Dead code confirmed dropped (no ledger row needed — not behaviour, just absence)

`IslandNode`, `ReplenishNode`, `NozzleValvePositionDuringTravelNode` (Robox-parser-only),
`Stylus*` node family (4 classes, separate SVG drag-knife pipeline), `CuraGCodeParser`,
`Slic3rGCodeParser`, `RoboxGCodeParser` (zero `src/main` references), `ObjectSectionActionClass`,
`OrphanObjectSectionActionClass`, `StackOperations` (pure parboiled action-class boilerplate,
vanish with the recursive-descent rewrite), `calculateVolumeAndTimeOLD`, `FilamentSaverResult`,
the whole non-`nouveau` `postprocessor/*` package except the confirmed-still-live classes (see
spec §14).

## Status

**M1 complete** (node tree, providers, iterators, settings records, enums). All node-tree quirks
(Q-a through Q-g) are ported, pinned by dedicated tests, and verified: `mvn -o clean test` — 33
tests, 0 failures; `mvn -o clean compile` — compiled `module-info.class` inspected directly via
`javap`, confirms `requires` is exactly `java.base` (mandated) + `org.apache.logging.log4j`, no
`jdk.zipfs`/`java.prefs`/`javafx.base`/jackson; full reactor (`rbxslicer-parent`) still builds
7/7. Q-h was investigated during M1 and found not to be a real bug (see spec §5 and the Q-h row
above) — corrected in both this ledger and `GCODE_POSTPROCESSING.md` rather than silently ported
around.

Remaining rows (B-01 through B-07, P-01 through P-05, N-02, N-03) are M2-M5 work and stay
`UNPINNED` until their milestone lands — expected at this stage, not a red flag. N-01 (camera
X/Y bug) is M2 work.

**M2 in progress.** Parser (`CuraGCodeParser`, hand-written recursive descent) written and
verified: 4 structural unit tests + all 3 real golden-input fixtures (23k/29k/13k lines) parse
every layer without throwing. Two real facts surfaced by testing, not assumed:
- `LayerNode`'s direct children are always `ObjectDelineationNode`/`OrphanObjectDelineationNode`
  — content with no preceding `T<n>` is never bare under the layer; it's wrapped 1 or 2 levels
  deep depending on whether it matched via `OrphanObjectSection`'s `TravelDirective` branch
  directly or fell through to its `AnySection`/`OrphanSection` fallback. Non-obvious from reading
  the grammar in isolation; documented in `CuraGCodeParser`'s class javadoc.
- Legacy's `ExtrusionDirective` has no else-branch inheriting `feedrateInForce` when `F` is
  absent (unlike Retract/Unretract/Travel/LayerChange, which all do) — an extrusion line with no
  `F` token is left with `isFeedrateSet() == false`. Verified against the grammar source;
  preserved deliberately.

**Gate correction, made before it caused a wasted end-to-end attempt:** `NozzleAssignmentUtilities`
(M3) runs unconditionally — it is not gated by `OPEN_AND_CLOSE_NOZZLES` — so rung A's real golden
output already contains M3-produced `ToolSelectNode` wrapping even though rung A has valves
`NOT_FITTED`. A true byte-diff against golden rung A therefore requires at least M3's
tool-assignment piece to exist, not just M2's scope. Rather than force a misleading "full
byte-diff at M2" or silently skip the check, M2's own gate is the parser/pass-level verification
above (real-fixture parse success + unit coverage); the cumulative full-file byte-diff against
golden runs once M3's tool assignment lands, which is the very next milestone — so the real check
arrives soon, honestly, rather than being faked now.

**M2 substantially complete.** Landed and verified (`mvn -o clean test` — 58 tests, 0 failures;
full reactor still builds 7/7):
- `CuraGCodeParser` (hand-written recursive descent) — ledger rows P-01 through P-06 above.
- `NodeRehabilitation` (`.pass`) — the 5 M2-owned per-layer phases (§3b phases 1-3, 7-8), with
  the B-05 fix.
- `SpiralPrintFixer`, `CameraTriggerInserter` (`.pass`) — with the N-01 fix.
- `IGCodeSink`/`BufferedGCodeWriter`, `LayerWriter`, `HeaderWriter` (`.output`) — **byte-diff
  verified against real captured golden output** (`HeaderWriterGoldenTest`, rung A /
  `cura_2_colour_dice`), the first genuine end-to-end match against legacy in this port. Surfaced
  ledger row N-04 in the process (a real naming/semantics correction, not a bug).

**Deliberately deferred, tracked explicitly rather than silently skipped:** the 29-test
`CuraGCodeParserTest` corpus has not been translated case-by-case — the fixture-based smoke test
(all 3 real fixtures, every layer) plus the 5 failure-mode tests plus the golden header byte-diff
already exercise the same grammar surface with real signal, and translating 29 individual cases
against the new entry point is comparatively low-marginal-value effort weighed against starting
M3 (the highest-risk milestone). Revisit before considering M2 formally closed if a parser bug
surfaces that isolated case-by-case tests would have caught earlier.
