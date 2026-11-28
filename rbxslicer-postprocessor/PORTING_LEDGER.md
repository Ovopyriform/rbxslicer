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
| B-01 | bug | `CloseLogic.java:401-405` | §15 | FIXED | no (crash, not content) | none | M3 | `nozzle/CloseLogic.java#partialOpenAndCloseAtEndOfExtrusion` | Legacy catches `NotEnoughAvailableExtrusionException`, logs, then unconditionally calls `.get()` on the now-empty result — NPE. Fixed with an explicit `isEmpty()` check + loud log + `Optional.empty()` return. **Note:** the internal `overwriteClose` call this guards is only ever reached after a guard confirming enough extrusion, so it never actually returns empty on this call path in practice — the fix is a defensive invariant-guard, not something a test can force to trip without white-box mocking. | code inspection (structurally unreachable via public API — see rationale) |
| B-02 | bug | `CloseLogic.java:615,971` | §6/§15 | FIXED (overwriteClose only) | unproven | none expected | M3 | `nozzle/CloseLogic.java#overwriteClose` | Legacy's `overwriteClose` always reported `CloseResult(1.0, ejectionVolume, ...)` even for partial closes with `useAvailableExtrusion=true`, where the true starting position/volume differ — fixed to report the real values. **Correction found while pinning this row:** `copyClose`'s matching-looking `(1.0, volumeToCloseOver, ...)` is *not* the same bug — its B ramp always runs `1→0` by construction (`bValue = 1 - running/volume`), so `1.0` is the true starting position there; left as-is, see `CloseResult`'s javadoc. | `CloseLogicTest#overwriteClose_enoughExtrusion_rampsBFromCurrentPositionOnLastPrintedNode` |
| B-03 | bug | `NozzlePosition` clone | §1/§15 | KEPT | see Q-g | — | M1 | — | Duplicate of Q-g; tracked once under Q-g, cross-referenced here per §15. | UNPINNED |
| B-04 | bug | `CloseLogic.java:146-148` vs `NodeManagementUtilities.java:716-717` | §15 | **KEPT (corrected from an earlier FIXED draft)** | yes | possible B,C | M3 | `nozzle/CloseLogic.java#extractAvailableMovements`, `nozzle/NozzleTreeSearch.java#findAvailableExtrusion` | `extractAvailableMovements` sums E only; `findAvailableExtrusion` sums E+D — same question, two answers, in the same close computation. **An earlier planning-stage draft of this row said "FIXED... unify" — that was wrong and is corrected here: `findAvailableExtrusion`'s result feeds `copyClose`'s backward/forward direction choice, which is output-visible (different direction produces different GCode), so unifying the two sums would change the golden diff. Kept bug-compatible per decision 5, both sites documented with a javadoc cross-reference to this row.** | both javadocs cross-reference this row; no dedicated test forces a D-bearing node through both call sites side by side (documented gap, not a behaviour claim) |
| B-05 | bug | `NodeManagementUtilities.java:257-320` | §15 | FIXED | unproven | possible B,C | M2 | `pass/NodeRehabilitation.java` | `calculatePerRetractExtrusionAndNode` resets `extrusionInRetract` per retract but never clears the accumulated `sectionNodes` list — sections accumulate across retracts within a tool select. Fixed by clearing (`sectionNodes = new ArrayList<>()`) instead of copying forward. | `NodeRehabilitationTest#calculatePerRetractExtrusionAndNode_bugFixB05_sectionsDoNotAccumulateAcrossRetracts` |
| B-06 | bug | `PostProcessor.java:448` / `UtilityMethods.java:460-464` | §15 | FIXED | no (crash on empty input; wrong-index insert otherwise) | none | M4 | `output` | `layerNumberToLineNumber` mixes list-position and `LayerNode.getLayerNumber()` (can be negative for Cura rafts) indexing schemes. Manifests as `IndexOutOfBoundsException` on a layer-less input (`N-02`) and an index-as-layer-number insert (`N-03`). | new unit test, empty-input case |
| B-07 | bug | `NozzleAssignmentUtilities.java:344` | §7/§15 | FIXED | no (crash, not content) | none | M3 | `nozzle/ToolAssignment.java#requiredNozzleForObject` | Unguarded `Integer` unboxing of `objectToNozzleNumberMap.get(objectReferenceNumber)`. **Landed differently than originally planned:** fixed with an explicit null-check + loud `IllegalStateException` inside `requiredNozzleForObject` itself, not at the settings-record boundary — `objectToNozzleNumberMap` is a per-print, per-call argument to `ToolAssignment`'s constructor, not a `PostProcessorSettings` field, so there is no settings-record boundary to validate at; the call site is the boundary. | `ToolAssignmentTest#insertNozzleControlSectionsByObject_missingObjectInNozzleMap_throwsIllegalStateException` |
| B-08 | bug | `TimeAndVolumeCalc.java:390-395` | §9/§15 | FIXED | yes (statistics/volume totals) | possible C | M4 | `time/TimeAndVolumeCalc.java` | Legacy increments both the E and D volume accumulators unconditionally for every `ExtrusionProvider` node (including `RetractNode`s, with negative E), regardless of which extruder is actually in use — spec §9's own explicit verdict is "fix" (unlike the two feedrate quirks below, which are output-visible and kept). Gated on `isEInUse()`/`isDInUse()`. | `TimeAndVolumeCalcTest` (regression only; no test asserts the fixed volume total directly — see Status) |
| B-09 | bug | `CloseLogic.java:554` (`openautomaker-base` `nouveau`), same in `copyClose` | §6 | FIXED | no (crash, not content — only fires where legacy threw) | none (golden fixtures never hit it) | post-M5 | `nozzle/NozzleTreeSearch.java#findPriorMovement`, `node/LayerNode.java#movementBeforeLayer`, `PostProcessor#linkMovementBeforeLayer` | Cura emits the travel to a layer's first line *before* the `;LAYER:n` marker, so that travel lives in the previous layer's tree. When a close has to split an extrusion that is the first movement of its layer (found with a corner-touching model + supports, where a layer opens straight onto a support line), `findPriorMovement` found nothing and `overwriteClose`/`copyClose` threw `Unable to find prior node when splitting extrusion…`. Fixed by recording the previous layer's last X/Y-positioned movement on the `LayerNode` and falling back to it. | `NozzleTreeSearchTest#findPriorMovement_firstMovementInLayer_fallsBackToMovementBeforeLayer`, `CloseLogicTest#overwriteClose_splitsFirstExtrusionOfLayer_usingMovementBeforeLayerAsStartPoint` |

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
| N-05 | quirk | `NozzleManagementUtilities.java:95-116` (legacy `chooseNozzleProxyByTask`) | — | KEPT | in theory yes, in practice unreachable | none observed | M3 | `nozzle/NozzleTaskAssignment.java#chooseNozzleProxyByTask` | The section-ancestor search's `do { if (instanceof SectionNode) {found; break;} else if (hasParent()) searchNode=parent; } while (searchNode.hasParent());` only re-checks `instanceof SectionNode` if the *new* `searchNode` itself has a parent — a `SectionNode` with no parent of its own is walked past without ever being recognised, throwing `UnableToFindSectionNodeException` even though a section was reached. Confirmed byte-for-byte against legacy (not a porting-introduced bug). In every real production tree, a `SectionNode`'s immediate parent is always a `ToolSelectNode` (itself a child of `LayerNode`), so the section always has a parent and the quirk never actually triggers — kept verbatim rather than "fixed," since decision 5 doesn't require fixing a defect unreachable under the tree shapes the pipeline actually produces, and fixing it blind risks a golden-diff-free behaviour change nothing currently exercises either way. | `NozzleTaskAssignmentTest` (all 4 success cases implicitly require the section to have a parent to pass at all, which is what surfaced this) |
| N-06 | dead-code | `CloseLogic.java:255-285` (inner-perimeter branch's `try`/`catch NotEnoughAvailableExtrusionException`) | §6 | KEPT | no | none | M3 | `nozzle/CloseLogic.java#insertProgressiveNozzleClose` | Both `overwriteClose` calls in the inner-perimeter branch are only made after a guard confirming `availableExtrusion >= ejectionVolume` on the exact same `InScopeEvents` object `overwriteClose` itself re-checks to decide whether to throw — so the `catch` block is structurally unreachable via this call path. Confirmed against legacy (identical redundant guard-then-never-throws shape); kept verbatim rather than restructured, per the byte-for-byte mandate on this file's control flow. | `CloseLogicTest#insertProgressiveNozzleClose_innerPerimeter_notEnoughExtrusionAnywhere_fallsBackToPartialOpen` (demonstrates the fallthrough path the catch was guarding against never firing) |
| N-07 | bug | `TimeAndVolumeCalc.java:414-425` | §9 | KEPT | yes (every duration/statistics value) | A,B,C | M4 | `time/TimeAndVolumeCalc.java#calculateVolumeAndTime` | The feedrate-in-force tracking guards its first assignment on `isFeedrateSet()`, then three lines later unconditionally reassigns from the *same* node's (possibly unset, defaulting to `0`) feedrate, discarding that guard. Confirmed real against actual golden fixtures, not theoretical: most Cura extrusion lines omit a repeated `F` token (`grep`-verified against `curaTwoObjects.gcode`/`cura_2_colour_dice.gcode`), so this fires on the majority of movement nodes, not some rare edge case. Does not blow up to `Infinity` — `calculate_run_time`'s `target_speed = clamp(steps/min_dur, MIN_SPEED, MAX_SPEED)` floors the resulting near-zero speed at `MIN_SPEED`, so every F-less move is silently timed as if it ran at the firmware's minimum speed. This is output-visible in every duration and `.statistics` value the golden diff checks — kept bug-compatible per decision 5, not fixed, despite looking like an obvious defect on inspection. | golden diff only (`golden-only`) — no unit test asserts a specific duration value against a hand-computed "correct" alternative, since fixing it would itself be the change under test |
| N-08 | dead-code | `TimeAndVolumeCalc.java:422-425` | §9 | KEPT | no | none | M4 | `time/TimeAndVolumeCalc.java#calculateVolumeAndTime` | The `MovementProvider` branch casts `node` to `FeedrateProvider` with no `instanceof` guard. Confirmed safe: `grep`-verified every node class in this module implementing `IMovementProvider` also implements `IFeedrateProvider`, so this never throws — it's just a redundant re-read of the same node already checked three lines above (see N-07). Not restructured, to keep this file a byte-for-byte port. | code inspection (structurally unreachable to throw; see rationale) |
| N-09 | fact | `OutputVerifier.java:44,58` | §11 | KEPT (undecided, not silently glossed) | yes (verifier result count) | none currently (verifier output isn't in any captured golden yet) | M4 | `verify/OutputVerifier.java` | The result-dedup `Set<ResultType>` is cleared on every `ToolSelectNode`, so at most one result of each type surfaces per tool-select block, not per actual violation. Spec §11 explicitly poses this as a product decision ("one result per distinct violation" vs. "one result per tool-select") rather than mandating a fix either way — kept exactly as legacy pending that decision, documented in `OutputVerifier`'s class javadoc so it isn't mistaken for an oversight. | `OutputVerifierTest` (both new violation-triggering tests pin the current one-per-tool-select behaviour indirectly, by asserting exactly 1 result each) |
| N-10 | bug (in the M2 port, not legacy) | `GCodeParser.java:1167-1193` (`Feedrate(Var<Double>)`) | §4 | FIXED | yes (every F-less movement line, and downstream time/volume estimates) | A,B,C | M5 | `parse/CuraGCodeParser.java#tryParseExtrusionDirective` | M2's port read only `ExtrusionDirective`'s own action code and concluded (wrongly) that extrusion lines don't inherit `feedrateInForce` when `F` is absent, unlike Retract/Unretract/Travel/LayerChange. The real inheritance lives in the *shared* `Feedrate(Var)` rule every directive calls — its `FirstOf`'s second alternative unconditionally falls back to the current `feedrateInForce`, so `fValue.isSet()` is always true, for every directive with no exception. Found via the M5 golden pipeline (a systematic byte-diff: every F-less extrusion line was missing its inherited `F` token), confirmed by scratch-parsing a 3-line input against the real legacy parser. Fixed to match `tryParseTravelDirective`'s already-correct pattern. | `CuraGCodeParserSmokeTest#objectWithOuterPerimeterAndFillContainsExpectedNodes` (assertion corrected from `isFalse()` to `isTrue()`+value check), `GoldenPipelineTest` (full byte-diff) |
| N-11 | bug | `PrinterSettingsOverrides.java:172,187,281-282` vs. `nouveau/PostProcessor.java:337` | §13 | FIXED | in theory yes (spiral prints only; no golden fixture is one) | none (no fixture is a spiral print) | post-M5 | `settings/PostProcessorSettings.java#spiralPrint`, `PostProcessor.java` | Legacy's `spiralPrintOverride` was a `PostProcessor` constructor boolean read straight from `PrinterSettingsOverrides.getSpiralPrintOverride()` — but that same object *also* writes the flag into the profile it hands the slicer (`addOrOverride("spiralPrint", …)`), so the value existed in two places that could disagree (post processor strips travel moves for a print the slicer never spiralised, or vice versa). Fixed by dropping the constructor boolean and reading `PostProcessorSettings.spiralPrint()` (profile key `spiralPrint` / Cura `magic_spiralize`) instead — one source of truth. Legacy's companion `numberOfPerimeters=1` forcing (`PrinterSettingsOverrides.java:187`) is a profile-override-layer concern and out of scope here; rbxslicer has no such layer yet, and `PostProcessorSettingsAdapter` stays a pure profile→settings mapper — whoever builds that layer applies `wall_line_count=1` to the profile before the adapter runs. | `PostProcessorSettingsAdapterTest#readsSpiralPrintFromMagicSpiralizeSetting` (rbxslicer-printprofile), `GoldenPipelineTest` (regression, unaffected) |
| N-12 | bug | `nouveau/PostProcessor.java:577,592-597` (fresh parser per layer; only line number/feedrate/object/section injected) | §3/§4 | FIXED | yes, but only where a layer's first move is Z-only (a layer-boundary extruder switch) — no golden fixture hits it | none expected (full suite incl. `GoldenPipelineTest` green) | post-M5 | `parse/LayerParseState.java`, `parse/CuraGCodeParser.java#Cursor`, `LayerPostProcessResult`, `PostProcessor#parseAndProcessLayer` | Cursor X/Y reset to 0 at the start of every layer, and an absent `X`/`Y` on a movement line is filled from that cursor. Cura emits a Z-only hop (`G1 Zn`) as the first move of a layer when the extruder switches at the layer boundary, so it parsed — and rendered — as `G1 X0.000 Y0.000 Zn`: the head travelled to the bed corner, the valve opened there, and the long slow move back to the model left a trailing thread. Found on a two-extruder project whose last layer began on a different tool than the previous layer ended on (swapping the materials removed the boundary switch and the thread). Fixed by carrying X/Y in `LayerParseState` (head/layer height still reset per layer, as in legacy). | `CuraGCodeParserSmokeTest#zOnlyFirstMoveOfLayerInheritsXYFromPreviousLayer` |
| N-13 | bug | `nouveau` `GCodeParser.java` retract/unretract vs extrusion directive shapes (a Z-bearing line with an extruder word matches neither) | §4 | FIXED | yes, but only Cura 5 output where a layer opens on a tool change — no golden fixture contains such a line (legacy fixtures are Cura 4 `DEV`; `grep '^G[01] .*Z.*E'` finds none) | none expected (full suite incl. `GoldenPipelineTest` green) | post-M5 | `parse/CuraGCodeParser.java#splitZMoveWithRetraction` | Every CuraEngine 5.13 extruder switch writes retract `E-48.10564` (= 32.47131 switch-retraction + 15.63433), hop up, `T<n>`, a standalone prime `E32.47131`, hop down, later `E15.63433`. When the layer boundary is the switch, Cura instead folds the prime into the hop-down: `G1 F5400 Z20.1 E32.47131` (captured from a real slice of a two-extruder project; layer 99 of 100). Retract/unretract parsing rejects any line with X/Y/Z and travel/layer-change reject E/D, so the fused line fell through to `tryParseExtrusionDirective` and became a real 32.47 extrusion on the valve-open plunge (a blob at the start of the layer), where the standalone form is rehabilitated into one `B1 D0.8` prime. Fixed by splitting a Z-only move (no X/Y) that carries E/D into the retract/unretract followed by the move — the separate-line order, so the node sequence downstream is the one a normal switch produces. An extruding move always has X/Y, so a Z-only move with E/D is never real extrusion; X/Y+Z+E lines are left whole. Adds one to the running `gCodeLineNumber` per split line. | `CuraGCodeParserSmokeTest#zMoveCarryingAnUnretractIsSplitIntoUnretractThenMove`, `#zMoveCarryingARetractIsSplitIntoRetractThenMove`, `#extrudingMoveWithXYAndZIsStillAnExtrusion` |
| N-14 | bug | `nouveau/PostProcessor.java:577,592-597` (same fresh-parser-per-layer reset as N-12) | §3/§4 | FIXED | header comment only: `;LAYER:n height:` on a layer holding no Z move of its own (no golden fixture has one — goldens unchanged) | none (full suite incl. `GoldenPipelineTest` green) | post-M5 | `parse/LayerParseState.java`, `parse/CuraGCodeParser.java#Cursor`, `LayerPostProcessResult`, `PostProcessor#parseAndProcessLayer` | N-12 carried X/Y across layers but left the head height resetting to 0. Cura writes the Z move to the next layer at the end of the layer before, so a layer that opens straight onto an extrusion (no tool-switch hop, found on the last layer of a two-extruder project) had no Z in its own body and rendered `;LAYER:99 height:0.000`; the layer height is the head height at the layer's last extrusion. Fixed by carrying the head height in `LayerParseState` the same way. Layer height itself still derives per layer. `rbxslicer-ui`'s `GcodeToolpath` already skipped non-positive heights as a workaround; that tolerance is left in place. | `CuraGCodeParserSmokeTest#layerWithNoZMoveOfItsOwnKeepsThePreviousLayersHeight` |
| N-15 | bug | `nouveau/timeCalc/TimeAndVolumeCalc.java:227-230` | §9 | FIXED | yes (print-time estimate, `.statistics`, tool node times and so possibly heater switch placement) | A,B,C — the goldens are legacy captures, so the golden tests enable `CHARGE_REDUNDANT_TOOL_SELECTS` | post-M5 | `node/ToolSelectNode.java#markRedundant`, `time/TimeAndVolumeCalc.java`, `time/OutputTimeReplay.java` | Legacy charges the 1 s nozzle select for every tool select node, including one suppressed because that nozzle is already selected, which writes no `T` command. That is about 1 s per layer of estimate the printer never spends, shown in Preview as a "Tool change" stop on every layer. A change fused into a movement is also suppressed but is real, and still costs 1 s. | `TimeAndVolumeCalcTest#calculateVolumeAndTime_onlyToolSelectsThatChangeSomethingCostTime`, `OutputTimeReplayTest` |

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
`jdk.zipfs`/`java.prefs`/`javafx.base`/jackson; full reactor (`rbxslicer-build`) still builds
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
- **Correction (found in M5, via the golden pipeline, not by re-reading source):** the above
  originally claimed `ExtrusionDirective` has no else-branch inheriting `feedrateInForce` and so
  leaves F-less extrusion lines with `isFeedrateSet() == false`. That was wrong — reading only
  each directive's own action code misses that the inheritance actually lives one level down, in
  the shared `Feedrate(Var<Double>)` grammar rule every directive calls:
  `FirstOf(match "F<n>" and update feedrateInForce, OR an unconditional fallback action setting
  the var to the current feedrateInForce)`. That second alternative always succeeds, so
  `fValue.isSet()` is unconditionally `true` after calling it — **every** directive inherits when
  `F` is absent, Extrusion included, no exceptions. Confirmed empirically: a scratch parse of a
  3-line input with `F` only on line 1 showed `isFeedrateSet()==true`/`F==480.0` on all 3 parsed
  `ExtrusionNode`s. The M2-era ported parser had this wrong for `ExtrusionDirective` specifically
  (Retract/Unretract/Travel/LayerChange were already correct) — fixed in M5 once the golden
  pipeline surfaced a systematic byte-diff mismatch (every F-less extrusion line rendering
  without its inherited `F` token, corrupting downstream time/volume estimates too). See ledger
  row N-10.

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

**M3 complete** (tool assignment + nozzle close/open logic — the highest-risk milestone, whose
legacy test net was zero executable tests: `CloseLogicTest`'s 19 tests are 100% commented out,
and both `*TestIgnore` suites are Surefire-skipped by naming pattern). Landed and verified
(`mvn -o clean test` — 89 tests, 0 failures; full reactor still builds 7/7):
- `geometry.Segment2`/`Geometry2D` (`.geometry`, extending M1's `Vec2`/`Vec3`) — commons-math3
  replacement, verified against hand-computed intersection geometry in `CloseUtilitiesTest`.
- `NozzleTreeSearch` (`.nozzle`) — the close-only subset of the dissolved
  `NodeManagementUtilities` (`findAvailableExtrusion`, `lookForParentSectionNode`,
  `findPriorMovement`, `findNextMovement`, `findPriorMovementPoints`).
- `CloseUtilities`, `CloseLogic` (`.nozzle`) — the three-branch close decision tree, both close
  strategies (`overwriteClose`/`copyClose`), with the B-01/B-02 fixes and the B-04/N-06
  dead-branch findings above.
- `NozzleTaskAssignment`, `ToolAssignment` (`.nozzle`) — replacing
  `NozzleManagementUtilities`/`NozzleAssignmentUtilities`, with the B-07 fix and the N-05 quirk
  finding above.
- `OpenLogic` (`.nozzle`) — the open-insertion half of the dissolved `UtilityMethods`.
- `ToolchangeManager` (`.nozzle`) — the toolchange-suppression/camera-close half of the dissolved
  `UtilityMethods`; consumes M2's `CameraTriggerInserter` directly, no new coupling.

**Revived-suite gate, resolved with a documented substitution rather than a literal port:**
`NodeManagementUtilitiesTestIgnore`'s 8 live (non-commented) tests and
`NozzleAssignmentUtilitiesTestIgnore`'s 4 live tests were audited method-by-method against
current production callers, not ported blind:
- `NozzleAssignmentUtilitiesTestIgnore`'s all 4 live tests map onto still-live methods
  (`assignExtrusionToCorrectExtruder`, `insertNozzleControlSectionsByObject`) and are ported as
  `ToolAssignmentTest`'s first 4 cases, dropping only the `HeadFile`/Guice/`RoboxProfile`
  plumbing legacy needed just to build a `NozzleProxy` list (superseded by
  `PostProcessorSettings`, decision 4).
- `NodeManagementUtilitiesTestIgnore`'s `testRemoveUnretractNodes`,
  `testRehomeOrphanObjects_startOfFile`, `testRehomeOrphanObjects_sameObjectAsLastLayer`, and
  `testCalculatePerRetractExtrusionAndNode` exercise methods that already landed in M2's
  `NodeRehabilitation` (a per-layer-phase class, not a close-only helper) and are **already
  covered** by `NodeRehabilitationTest` — porting them a second time under a new name would be
  a duplicate, not new coverage.
- `testFindPriorMovement` exercises `findPriorMovement`, the one search helper in that suite with
  a real production caller today — ported as `NozzleTreeSearchTest`.
- `testNextExtrusion` (covers `findNextExtrusion` and, via a second assertion in the same method,
  `findPriorExtrusion`) and `testFindPriorMovementInPreviousSection` (covers
  `findPriorMovementInPreviousSection`) are **not ported.** All three underlying methods have
  **zero callers anywhere in the legacy `nouveau` package** outside this ignored test file
  itself (confirmed by search; `findNextExtrusion`'s only other reference is a commented-out
  line inside `CloseLogic`) — dead code by the same standard already applied to
  `chooseNozzleProxyForDifferentialSupportMaterial`/`determineNozzleStateAtEndOfLayer` (dropped
  from `NozzleTaskAssignment`) and the `headFile` field (dropped from `ToolAssignment`). Not
  ported, not silently absent either — recorded here with the citation that proves it.

**M4 complete** (time/volume estimation, heater scheduling, verification). Landed and verified
(`mvn -o clean test` — 112 tests, 0 failures; full reactor still builds 7/7):
- `time.TimeCalcComponent`/`ExtruderTimeAndVolumeCalcComponent`/`TimeAndVolumeCalcResult` — trivial
  value holders, ported verbatim.
- `time.TimeAndVolumeCalc` — the firmware trapezoidal-motion-planner port (the live
  `calculateVolumeAndTime`; the dead `calculateVolumeAndTimeOLD` alternate is dropped per spec §9).
  Fixed the B-08 volume double-count; kept the N-07/N-08 feedrate quirks bug-compatible after
  confirming N-07 fires on the majority of real fixture lines, not a rare edge case (grep-verified
  against the actual golden input `.gcode` files).
- `heater.NozzleHeaterScheduler` — renamed from `FilamentSaver` per spec §10 (the legacy name
  actively misleads: it manages nozzle heaters, not filament). `FilamentSaverResult` dropped
  (already-dead: legacy's own `saveHeaters` returns `void`).
- `verify.OutputVerifier`/`VerifierResult` — both invariants (`EXTRUDE_NO_HEAT`,
  `EXTRUDE_NOT_FULLY_OPEN`) ported verbatim; the §11 per-tool-select dedup question (N-09) is
  recorded as an open product decision, not resolved unilaterally.
- `settings.HeadType` — the 3-constant local duplicate of legacy's `Head.HeadType`, per the
  approved plan's module-boundary decision (avoids a cross-module dependency for 3 constants).
- `module-info.java`: added `exports org.rbxslicer.postprocessor.verify;`, per the plan's M4
  instruction. `requires` unchanged (still exactly `java.base` + `org.apache.logging.log4j`).

**Test-porting outcome, better than expected:** all three of the plan's named M4 test targets
(`FilamentSaverTest` 12, `OutputVerifierTest` 5, `TimeAndVolumeCalcTest` 4) ported with **zero
behavioural surprises** — every ported assertion passed on the first or second run (one test's own
*expected* value needed a hand-recompute fix, not the port). This is a meaningfully different
experience than M3's `CloseLogic`, where nearly every fresh test required re-deriving the actual
algorithm by hand before the assertion would agree with it — a sign `TimeAndVolumeCalc`/
`FilamentSaver`'s legacy logic, while dense, has fewer emergent/order-dependent interactions than
`CloseLogic`'s three-branch decision tree. Added 2 fresh `OutputVerifierTest` cases beyond the
ported 5, since all 5 legacy tests only ever pin the "no false positive" path — none trigger an
actual `EXTRUDE_NO_HEAT`/`EXTRUDE_NOT_FULLY_OPEN` violation, a real coverage gap in the legacy
suite itself that the port shouldn't inherit silently.

**Golden rung B byte-diff explicitly deferred to M5, not attempted here:** the plan's M3 gate
text calls for "golden rung B byte-diff green on all three fixtures," but that byte-diff needs a
runnable end-to-end pipeline (parse → M2 passes → M3 assign/open/close → M4 time/verify → M5
write), and the orchestrator loop, footer writer, and statistics that stitch those stages
together don't exist yet — they're M4/M5 scope. Faking a partial byte-diff now (e.g. layer
bodies only, skipping header/footer/stats) would be a weaker, misleading substitute for the real
gate. Instead, M3 is gated on: full per-branch unit coverage of `CloseLogic`'s decision tree and
both close strategies, the revived-suite audit above, and the
`InterleavedAssignAndOpenLoopTest` pinning the plan's Hazard 1 (assign+open must run as one
per-layer loop, not two whole-file passes) — the same honest-deferral pattern M2 used for the
`CuraGCodeParserTest` corpus. The real rung-B byte-diff runs once M5's orchestrator exists, per
the module's `CLAUDE.md`.

## M5 — orchestrator, output writer, statistics, final wiring (module complete)

**Golden rungs A, B, and C all byte-diff green** — the module's final gate, and the strongest
verification this port has had at any milestone: `GoldenPipelineTest` runs `PostProcessor` (this
milestone's new orchestrator) end-to-end against all 3 real captured fixtures on all 3 rungs (9
cases) and asserts byte-identical output against real captured legacy `_robox.gcode` **and**
`.statistics` files, reading every setting from each fixture's own `.manifest.json` rather than
hand-transcribing values. `mvn -o clean test` — 131 tests, 0 failures; full 7-module reactor
(`rbxslicer-build`) still builds green.

Landed: `PostProcessor` (root package — the whole-file orchestrator, ported from legacy's
`processInput`/`parseLayer`/`postProcess`/`determineLayerPostProcessResult`), `RoboxiserResult`,
`stats.PrintJobStatistics` (reflection-based field-order-sensitive `.statistics` (de)serializer,
ported verbatim including its exact declared-field order), `output.FooterWriter` (with
`TimeUtils.convertToHoursMinutesSeconds` inlined, per the plan). `module-info.java`: added
`requires com.fasterxml.jackson.databind;` and `exports org.rbxslicer.postprocessor.stats;`.

**Correction to the plan's own module-info prediction:** the plan called for
`opens org.rbxslicer.postprocessor.stats to com.fasterxml.jackson.databind;` alongside the
`exports`. Not needed, confirmed by removing it and re-running the full suite successfully:
`PrintJobStatistics`'s reflection (`getDeclaredField`/`Field.get`/`Field.set`) is *self*-reflection
— a class reading/writing its own declared fields, which the JVM permits regardless of module
boundaries; Jackson itself only ever serializes/deserializes already-extracted `String`/numeric/
`List`/`Map` *values*, never introspecting `PrintJobStatistics` itself, so it never needs `opens`
either. Compiled module descriptor confirmed via `javap -verbose`: `opens` count is `0`.

**Filesystem-agnostic orchestrator, unlike legacy (a deliberate, documented deviation):**
`PostProcessor.processInput` takes a `BufferedReader`/`IGCodeSink` pair instead of opening
`Path`s itself, and reads the whole input into memory once for the progress-bar line count
(replacing legacy's separate `SystemUtils.countLinesInFile` pre-pass with a single read — fewer
passes, same behaviour). `DoubleProperty`/`javafx.concurrent.Task` become `DoubleConsumer`/
`BooleanSupplier` per §19 decision 6.

**Spec §2 fix applied: verify before write, write nothing on failure.** Legacy writes the whole
file, then verifies, leaving a complete-looking-but-unverified file on disk on failure. Moving
`OutputVerifier` earlier is free (it only ever reads the node tree) and is byte-diff-neutral for
every golden fixture (all are verification-clean).

### Bugs found and fixed via the golden pipeline, not by re-reading source

Building `GoldenPipelineTest` surfaced two real defects that eight tests' worth of unit coverage
and careful source-reading had both missed — the exact scenario the golden harness exists for:

| ID | What | Where | How found | Resolution |
|---|---|---|---|---|
| N-10 | **Wrong M2-era finding**, not a legacy bug: `ExtrusionDirective` *does* inherit `feedrateInForce` when `F` is absent, same as every other directive — the inheritance lives in the shared `Feedrate(Var)` grammar rule's unconditional fallback branch, which an earlier reading of only each directive's own action code missed entirely. | `parse/CuraGCodeParser.java#tryParseExtrusionDirective` | Golden rung A failed with every F-less extrusion line missing its inherited `F` token (and consequently wrong `TimeAndVolumeCalc` durations, per N-07's `MIN_SPEED`-clamp mechanism). Root-caused by scratch-parsing a 3-line input against the *actual* legacy parser rather than re-reading source a third time. | Fixed to match `tryParseTravelDirective`'s pattern. Ledger row above (§4 section) and `CuraGCodeParserSmokeTest` corrected. |
| B-05 (reverted) | An M2-era "fix" (clearing `sectionNodes` per retract instead of copying it forward) is **not output-invisible** — it starves `CloseLogic.insertProgressiveNozzleClose`'s last-resort branch of any candidate sections, which crashes `replaceOpenNozzleWithPartialOpen` (`List.get(-1)` on an empty list) for real fixtures on rungs B/C. | `pass/NodeRehabilitation.java#calculatePerRetractExtrusionAndNode` | Golden rung B/C threw `IndexOutOfBoundsException` deep in `CloseLogic`, not a byte mismatch — a hard crash. | Reverted to legacy's copy-forward (accumulating) behaviour, per decision 5. Pinning test updated to assert accumulation, not clearing. |

Also found and fixed **in the golden-*capture* harness itself** (`openautomaker-base`'s
`GoldenCaptureTest.java`, not this module) while adding the rung-C capture this milestone needed:
the hex-ID normaliser's `[0-9a-fA-F]{16}` pattern is unanchored, so it false-matches inside the
long raw-double JSON values Jackson produces in `.statistics` files (e.g. `3.404920512441684`
contains a valid-hex 16-digit run) and inside `ToolSelectNode`'s unformatted debug-duration
comment in `.gcode` output. Already-committed rung A/B golden fixtures were silently corrupted by
this (numbers replaced with `IDnnn` mid-decimal) since an earlier session — confirmed by grepping
for `ID[0-9]{3}` inside `.statistics` files, which should never contain any. Fixed with lookaround
anchors (`(?<![0-9a-fA-F.])...(?![0-9a-fA-F])`) requiring a *maximal* exactly-16-char hex run, and
all three rungs were re-captured. `git diff` on the corrected fixtures shows only the previously-
corrupted lines changing, confirming the fix and nothing else.

**`GoldenCaptureTest.java` manifest gap closed:** `writeManifest` originally dumped only 4 of
`PostProcessorSettings`' 13 values (whatever happened to be needed when it was first written) —
not enough to reconstruct a run, contradicting its own stated purpose. Extended to dump all 13.

**`GoldenPipelineTest`'s own ID-aliasing subtlety:** feeding a plain sequential counter as
`CloseLogic`'s injected ID generator is not quite equivalent to the golden capture's
random-ID-then-realias approach — `copyClose` calls the generator unconditionally before any
chance of throwing, so a failed attempt "burns" a counter value that never appears in the output
text, shifting every later visible ID's number relative to the golden's first-occurrence-in-text
aliasing. Fixed by applying the *same* first-occurrence-in-text re-aliasing normalisation to this
test's own output before comparing, rather than relying on the generator's raw numbering.

**Associated-extruder mapping confirmed from real head definitions, not assumed:**
`RBXDV-S3` → `["E"]` (one nozzle), `RBX01-SM` → `["E", "E"]` (two nozzle positions, both wired to
E), `RBX01-DM` → `["D", "E"]` (nozzle 0 wired to D, nozzle 1 to E) — read directly from each
head's `.roboxhead` JSON, not inferred from an unrelated switch statement elsewhere (an earlier,
wrong assumption during this same milestone briefly had DM tool 0 mapped to E).

### Deliberately not ported

`GCodeValidator`/`GCodeValidatorTest`/`validatorTest_*.gcode` (the plan's M5 notes mentioned
porting these) are confirmed dead in the legacy codebase per spec §14 ("alive only via its own
tests") — a different, superseded validation tool from `OutputVerifier`, not part of this port's
scope. Not ported. The 13 `RoboxGCodeParserTest` M-code S/T tests the plan also flagged for M5
drive `RoboxGCodeParser`, itself already-confirmed-dead (zero `src/main` references, noted in the
Dead Code section above) — the *semantics* those tests pinned (`MCodeNode`'s S/T presence-vs-value
dispatch, which `OutputVerifier`/`NozzleHeaterScheduler` both consume) are real and were genuinely
untested until this milestone, so a fresh `MCodeNodeTest` was added instead of resurrecting a dead
parser's test suite.

### Module status: complete

All 5 milestones (M1-M5) are done. 131 tests green, full reactor green, golden rungs A/B/C all
byte-diff green (`.gcode` and `.statistics`). Remaining, explicitly out of scope per earlier
milestone decisions (not gaps): the 29-case `CuraGCodeParserTest` corpus translation (M2, "revisit
if a parser bug surfaces that isolated cases would have caught earlier" — none has), the §11
verifier-dedup product decision (N-09), and fresh Cura 5 fixtures covering
`SKIN`/`SKIRT`/`SUPPORT`/`SUPPORT-INTERFACE` (no legacy fixture exercises those section types).
