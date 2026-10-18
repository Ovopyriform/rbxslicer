# GCode Post Processing — Behavioural Spec & Porting Verdicts

This document records how the legacy OpenAutoMaker GCode post processor behaves today, as a
basis for the `rbxslicer-postprocessor` reimplementation. It is derived entirely from reading
`openautomaker-base/src/main/java/org/openautomaker/base/postprocessor/` (all paths below are
relative to that root unless stated otherwise) and its tests/fixtures. Every claim carries a
`file:line` citation so it can be re-checked against the live source, and every behaviour carries
a **Verdict** — `keep`, `keep, fix`, or `drop` — so the port does not inherit dead code or latent
bugs by accident.

This is a spec, not an implementation. `rbxslicer-postprocessor` has no Java yet — see
`CLAUDE.md` in this directory.

---

## 1. Why a post processor exists

The Robox printer's print head has **valved nozzles** rather than a generic retract/unretract
mechanism: a `B` axis parameter meters how far a small valve is open, and the firmware uses it to
start/stop extrusion cleanly without needing a full filament retract. Slicers (Cura) have no
concept of this — they emit ordinary `G1 E...`/`G1 E-...` retract/unretract moves. The post
processor's central job is rewriting every slicer retract into a **nozzle close** (a ramp of `B`
down to 0 over some trailing extrusion) and every point where extrusion resumes into a **nozzle
open** (`B` back to 1, with a "replenish" of the material that was elided during the close).

**B value semantics** — `nodes/providers/NozzlePosition.java:40-54`:
- `B1.0` = fully open, `B0` = fully closed, values between = partially open valve.
- `setB(b)`: a deadband snaps anything under `0.01` to `0` (`:40-48`).
- Rendered as `"B" + <2 dp, UK locale>` (`:75-79`) — e.g. `B0.3333` emits `B0.33`.
- `clone()` copies `isBSet`/`b` but **not** `partialOpen` (`:84-90`) — see §15.

Verdict: **keep** the B-axis model as-is; it is the firmware contract, not a legacy quirk.

---

## 2. Contract

Entry point: `services/postProcessor/PostProcessorTask.java` — a `javafx.concurrent.Task` (`:28`).

**Inputs** (`PostProcessorTask.java:67-148`):

| Input | Source |
|---|---|
| Raw slicer GCode | `<printJobDirectory>/<printJobUUID>.gcode` (`PrintJob.getGCodeFileLocation()`) |
| `PrintableMeshes` | settings/model bundle — project name, used extruders, per-object extruder assignment, camera/safety flags |
| `Printer` (nullable) | supplies head/nozzle config; `null` in the headless/estimation path |
| `RoboxProfile` | slicer settings (`settingsProfile` throughout) |
| `PrinterSettingsOverrides` | e.g. spiral-print override |
| `PostProcessorFeatureSet` | assembled per-call, see §3 |
| `Slicer slicerType` | accepted but **never used** — see §4 |
| `Map<Integer,Integer> objectToNozzleNumberMap` | built from `printableMeshes.getExtruderForModel()` via `headFile.getNozzleNumberForExtruderNumber(...)` (`:113-125`); missing entries only log a warning, no hard failure |

**Outputs**:

| Output | Path / type |
|---|---|
| Post-processed GCode | `<printJobDirectory>/<printJobUUID>_robox.gcode` (`PrintJob.getRoboxisedFileLocation()`) |
| Statistics | `<printJobDirectory>/<printJobUUID>.statistics`, written **only on success** |
| Result | `RoboxiserResult{boolean success, PrintJobStatistics}` (`postprocessor/RoboxiserResult.java`), wrapped in `GCodePostProcessingResult{printJobUUID, outputFilename, printerToUse, result}` |

**Flag — output is written before verification runs.** `PostProcessor.processInput` writes the
entire `_robox.gcode` file (phase 12 in §3) and only afterward runs `OutputVerifier` (phase 16).
A failed run (`success=false`, `PrintJobStatistics == null`) still leaves a complete-looking
`_robox.gcode` on disk (`PostProcessor.java:391-516`; confirmed no delete-on-failure path exists).

Verdict: **keep, fix** — the contract shape (paths, `success`/stats split) is fine; write-after-
verify (or write-then-delete-on-failure) should replace write-before-verify.

---

## 3. Pipeline — ordered phases

### 3a. Whole-file phases — `PostProcessor.processInput` (`PostProcessor.java:242-516`)

Guard: the entire method is a no-op returning `success=false` if
`postProcessingMode == NO_AVAILABLE_EXTRUDERS` (`:247`, see §4).

| # | Phase | Collaborator | Ref |
|---|---|---|---|
| 1 | Count lines (progress denominator) | `SystemUtils.countLinesInFile` | `:262` |
| 2 | Open reader/writer | `GCodeOutputWriterFactory.create` | `:268-270` |
| 3 | Line-splitting loop — buffers each layer, parses on `;LAYER:` boundary | inline | `:287-331` |
| 4 | Parse trailing layer | `parseLayer` | `:334-335` |
| 5 | Spiral-print fix, if `printerOverrides.getSpiralPrintOverride()` | `CuraSpiralPrintFixer.fixSpiralPrint` | `:337-341` |
| 6 | **Pass 2**: per layer, extruder letter assignment then opens | `NozzleAssignmentUtilities.assignExtrusionToCorrectExtruder` then `UtilityMethods.insertOpens` | `:343-364` |
| 7 | Time + volume estimate | `TimeAndVolumeCalc.calculateVolumeAndTime` | `:366-370` |
| 8 | Decide heater/extruder requirements | inline | `:372-380` |
| 9 | Resolve printer type | `PrinterContainer.getPrinterByID` | `:382-389` |
| 10 | Write header | `OutputUtilities.prependPrePrintHeader` | `:391-397` |
| 11 | Heater saver, if `DUAL_MATERIAL_HEAD` and mode not forced-single | `FilamentSaver.saveHeaters` | `:399-405` |
| 12 | **Pass 3**: write every layer | `OutputUtilities.writeLayerToFile` + `UtilityMethods.updateLayerToLineNumber` | `:407-433` |
| 13 | Write footer | `OutputUtilities.appendPostPrintFooter` | `:435-443` |
| 14 | Patch last layer's line number | inline | `:448-449` |
| 15 | Build `PrintJobStatistics` | inline | `:460-481` |
| 16 | Verify | `OutputVerifier.verifyAllLayers` | `:483-485` |
| 17 | Log verification errors | inline | `:487-504` |
| 18 | Timer report (DEBUG log) | `outputPostProcessingTimerReport` | `:506` |
| 19 | Set `success` | `success = verificationResults.isEmpty()` | `:511-516` |

Notable: **everything before the first `;LAYER:` line is discarded** — the slicer's own preamble
is thrown away and phase 10 generates a fresh header (`:258-324` comment + logic). Line-boundary
regex is `";LAYER:[-]*[0-9]+"` against the trimmed line (`:311`), matching Cura's `;LAYER:1` style
comments (negative for Cura raft/skirt layers).

Verdict on phase ordering: **keep** — the two-pass split (per-layer content processing, then a
whole-file assign+opens pass, then a whole-file write pass) is load-bearing, see the comment at
`:355-358`: opens are deferred because a layer's processing can affect the previous layer's
close state, and opens must be the last open/close decision made. **Fix**: move phase 16 before
phase 12, or gate phase 12 on phase 16 succeeding (see §2).

**Correction — phase 6 is one interleaved loop, not two separate whole-file passes.** The source
(`PostProcessor.java:343-364`) is a single `for (LayerPostProcessResult resultToBeProcessed :
postProcessResults)` loop that, per iteration, calls
`assignExtrusionToCorrectExtruder(resultToBeProcessed.getLayerData())` and then
`insertOpens(resultToBeProcessed.getLayerData(), lastOpenResult, nozzleProxies,
headFile.typeCode)`, threading `lastOpenResult` forward across layers. It is **not** "assign for
every layer, then open for every layer" — a port that implements it as two separate whole-file
passes breaks `lastOpenResult` continuity and every replenish volume shifts, producing output
that is wrong but structurally plausible (won't fail obviously; will fail a byte-diff against a
golden reference). Implement as one interleaved per-layer loop.

### 3b. Per-layer phases — `PostProcessor.postProcess` (`PostProcessor.java:630-689`)

| # | Phase | Collaborator | Timer | Ref |
|---|---|---|---|---|
| 1 | First-layer-only: drop a leading unretract with no matching retract | `NodeManagementUtilities.removeFirstUnretractWithNoRetract` | — | `:632-634` |
| 2 | Unretract rehab (delete or fill with ejection volume) | `NodeManagementUtilities.rehabilitateUnretractNodes` | `Unretract` | `:636-638` |
| 3 | Orphan object/section rehoming | `NodeManagementUtilities.rehomeOrphanObjects` | `Orphans` | `:640-643` |
| 4 | *(dead feature)* Move perimeters to front | `movePerimeterSections` | `ReorderPerimeter` | `:645-649` |
| 5 | *(dead feature)* Move support after model | `moveSupportSections` | `ReorderSupport` | `:651-655` |
| 6 | Insert tool-select nodes per object | `NozzleAssignmentUtilities.insertNozzleControlSectionsByObject` | `NozzleControl` | `:657-661` |
| 7 | Recalculate section extrusion totals | `NodeManagementUtilities.recalculateSectionExtrusion` | — (untimed) | `:663` |
| 8 | Annotate retracts with prior-extrusion + candidate sections | `NodeManagementUtilities.calculatePerRetractExtrusionAndNode` | `PerRetract` | `:665-667` |
| 9 | Insert nozzle closes | `CloseLogic.insertCloseNodes` | `Close` | `:669-671` |
| 10 | Suppress redundant T-changes; insert toolchange closes | `UtilityMethods.suppressUnnecessaryToolChangesAndInsertToolchangeCloses` | `UnnecessaryToolchange` | `:673-675` |
| 11 | *(if camera enabled)* Camera trigger points + closes | `UtilityMethods.insertCameraTriggersAndCloses` | `CameraEvent` | `:677-681` |
| 12 | Build `LayerPostProcessResult` (carries state to next layer) | `determineLayerPostProcessResult` | `LayerResult` | `:683-686` |

Nozzle **opens are not inserted here** — deliberately deferred to whole-file phase 6 (§3a).

Verdict: **keep** the phase order and the cross-layer state carry (`LayerPostProcessResult`).
**Drop** phases 4/5 as currently gated (`PostProcessorFeature.MOVE_PERIMETERS_TO_FRONT` /
`MOVE_SUPPORT_AFTER_MODEL` are never enabled — their enabling code is commented out,
`PostProcessor.java:216-224`); re-evaluate whether the underlying reordering is still wanted,
but as a fresh feature decision, not a silent carry-forward.

---

## 4. Parsing

**Only `Cura4PlusGCodeParser` runs in production** — `PostProcessor.java:577` instantiates it
unconditionally; the ternary that would have chosen `CuraGCodeParser` based on `slicerType` is
commented out (`:576`). **`slicerType` is threaded through the entire call chain from
`PostProcessorTask` and never used.** `Slic3rGCodeParser` and `RoboxGCodeParser` are complete,
independent grammars with zero `src/main` callers.

Verdict: **drop** `CuraGCodeParser`, `Slic3rGCodeParser`, `RoboxGCodeParser` from the port scope
unless a real multi-dialect need appears; **keep** (as the sole basis) whatever
`Cura4PlusGCodeParser` actually does. Decide up front whether `slicerType` dispatch is worth
resurrecting or should be dropped from the contract entirely.

### Boundary markers (exact strings)

- **Layer**: `;LAYER:<int>` (negative allowed) — both in the outer loop regex (`PostProcessor.java:311`)
  and the grammar rule (`Cura4PlusGCodeParser.java:20-28`).
- **Section** — designator constants, one per node class (`nodes/*SectionNode.java`):

  | Node | Designator |
  |---|---|
  | `FillSectionNode` | `;TYPE:FILL` |
  | `SkinSectionNode` | `;TYPE:SKIN` |
  | `SkirtSectionNode` | `;TYPE:SKIRT` |
  | `OuterPerimeterSectionNode` | `;TYPE:WALL-OUTER` |
  | `InnerPerimeterSectionNode` | `;TYPE:WALL-INNER` |
  | `SupportSectionNode` | `;TYPE:SUPPORT` |
  | `SupportInterfaceSectionNode` | `;TYPE:SUPPORT-INTERFACE` |

  Order matters: `SupportInterfaceSection` must be tried before `SupportSection` in
  `AnySection()` so `;TYPE:SUPPORT-INTERFACE` isn't mis-matched as `;TYPE:SUPPORT`
  (`GCodeParser.java:478-489`).
- **Object**: `T<digits>` starting a line (`GCodeParser.java:156-211`); the outer file-splitting
  loop in `PostProcessor` only recognises `T0`/`T1` for its own preamble bookkeeping
  (`"T[0-1]"`, `:306`), while the grammar accepts any digit count.

**Bug — `;TYPE:SKIRT` asymmetry**: `NotASection()` (`GCodeParser.java:467-476`) omits the skirt
designator while `IsASection()` (`:491-501`) includes it, and `CommentDirective()`'s guards
(`:530-535`) also omit it. A `;TYPE:SKIRT` line can therefore be consumed as a plain comment or
unrecognised line in code paths gated only by `NotASection()`.

Verdict: **keep, fix** — include the skirt designator symmetrically everywhere the other six
appear.

### Orphans

- **Orphan object** (no preceding `T<n>`): parsed as `OrphanObjectDelineationNode`, resolved by
  `NodeManagementUtilities.rehomeOrphanObjects` — policy: "at start of file, treat as object 0;
  otherwise inherit the last layer's object" (`NodeManagementUtilities.java:322-389` doc comment).
- **Orphan section** (no `;TYPE:` marker): the grammar first tries to retype it from
  `currentSection` (the last `;TYPE:` seen, carried across the layer boundary), falling back to
  a bare `OrphanSectionNode` (`GCodeParser.java:695-782`). Resolved in
  `NozzleAssignmentUtilities.insertNozzleControlSectionsByObject:213-293`, defaulting to skirt
  type if nothing else is known. This matters because the nozzle-close strategy branch is chosen
  purely by `instanceof OuterPerimeterSectionNode`/`InnerPerimeterSectionNode` — a mistyped
  orphan changes which close strategy runs.

Verdict: **keep** the orphan-resolution policy; it is intentional slicer-tolerance, not an
accident.

### Bounds validation

`validateXPosition`/`validateYPosition`/`validateZPosition` (`GCodeParser.java:100-122`) throw
`ParserInputException` outside the configured print volume; each check is skipped if its bound
is `0`. Z gets an extra `+0.2mm` tolerance, documented in-source: "This constant was introduced
to allow the slicer to generate output that marginally exceeds 100mm / Firmware v753 onwards
supports a 100.2mm max Z / See ARR-26 and ARR-21" (`:55-58`).

Verdict: **keep** — this is a real firmware compatibility fact, not arbitrary.

---

## 5. Node tree

`GCodeEventNode` (`nodes/GCodeEventNode.java`) is the tree node every phase operates on, walked
via `treeSpanningIterator`/`treeSpanningBackwardsIterator`/sibling iterators (pinned by
`GCodeEventNodeTest`, **16** live tests — 25 `@Test` methods, 9 commented out; see §18 for the
exact contracts). Provider interfaces mixed onto nodes as needed:
`Renderable` (emits GCode text), `MovementProvider` (X/Y/Z), `ExtrusionProvider` (E/D),
`FeedrateProvider` (F), `NozzlePositionProvider` (B).

Parser-emitted node types: `LayerNode`, `PreambleNode`, `ObjectDelineationNode`,
`OrphanObjectDelineationNode`, `OrphanSectionNode`, the seven section node types (§4),
`CommentNode`, `MCodeNode`, `GCodeDirectiveNode`, `RetractNode`, `UnretractNode`, `TravelNode`,
`ExtrusionNode`, `LayerChangeDirectiveNode`, `UnrecognisedLineNode`.

Injected by post-processing (never produced by the grammar): `ToolSelectNode`,
`ToolReselectNode`, `NozzleValvePositionNode`, synthetic `MCodeNode`s (`M104`/`M109`/`M140`).
`NozzleValvePositionDuringTravelNode` and `ReplenishNode` exist in the package but are never
instantiated anywhere — see §14.

Verdict: **keep** the provider-interface node model; it's a clean separation and the rest of the
pipeline depends on it structurally.

**Correction (found and empirically verified during M1 planning, not a real bug):** an earlier
pass of this document and the port's planning notes asserted that
`nodeFunctions/IteratorWithStartPoint`'s constructor — which calls the abstract
`initialiseWithList` before the anonymous subclass's own field initializers run — causes the
fields it sets (`needToConsumeInitialValue`, `childIndex`, `childIterator` in
`GCodeEventNode.treeSpanningIterator`) to be "immediately overwritten by their default
initializers." This is **false**: those three fields are all bare declarations with no `=`
initializer expression, and Java only re-runs initialization for fields that have an explicit
initializer — a bare `private int x;` generates no bytecode after the superclass constructor
returns, so whatever the superclass's constructor already set via virtual dispatch survives
untouched. Verified with a minimal reproduction (`abstract class A { A(){init();} abstract void
init(); }` subclassed anonymously with bare fields set inside `init()`) — the fields hold their
set values, not their defaults. The port therefore has no fidelity obligation here: the
constructor-calls-abstract-method shape is a code smell worth cleaning up (an interface with an
explicit `initialiseWithList` call made right after construction, rather than threaded through a
constructor), not a behaviour to preserve.

---

## 6. Nozzle control — the core

### Nozzle model

`NozzleProxy` (`postprocessor/NozzleProxy.java:11-14`) — one per `settingsProfile.getNozzleParameters()`
entry, index == tool number throughout. **Only `currentPosition` is live** — read/written by
`CloseLogic` (`:174,397,488,649`); `state`/`isOpen`/`isClosed`/`openNozzleFully`/`closeNozzleFully`
and the whole `NozzleState` enum (`CLOSED,CLOSING,OPEN,OPENING`) are dead in the nouveau path,
kept only for the legacy `PostProcessingBuffer`.

`NozzleParameters` (`configuration/slicer/NozzleParameters.java`) — **only two of eleven fields
are live**: `ejectionVolume` (the central quantity — how much material a full close/open ramps
over) and `partialBMinimum` (floor on a partial-open B value). `closedPosition`, `openPosition`,
`diameter`, `openOverVolume`, `preejectionVolume`, `openValueAtMidPoint`, `midPointPercent`,
`wipeVolume`, `travelBeforeForcedClose` are read only by their own getters/the copy constructor.

Verdict: **drop** the nine dead `NozzleParameters` fields and `NozzleState`/`NozzleProxy`'s
open/close bookkeeping from the port; **keep** `ejectionVolume` + `partialBMinimum` as the whole
nozzle-parameter surface unless a concrete need for the others resurfaces.

### Valved vs valve-less heads

`PostProcessor.java:229-232`: if `headFile.valves == Head.ValveType.NOT_FITTED`, both
`REMOVE_ALL_UNRETRACTS` and `OPEN_AND_CLOSE_NOZZLES` are force-disabled. With those off, the
pipeline degrades to classic retract/unretract of exactly `ejectionVolume` mm³ (retracts get
`E = -ejectionVolume` instead of a close, unretracts get `E = +ejectionVolume` instead of being
deleted — `NodeManagementUtilities.java:190,302-306`).

Verdict: **keep** — valve-less degradation to plain retract is correct behaviour, not a gap.

### The close window — `CloseLogic.extractAvailableMovements` (`CloseLogic.java:59-169`)

Given a starting node and a candidate section list, walks **backwards** through sections
(optionally stopping at a perimeter, optionally stopping at the previous close) collecting
`MovementProvider` nodes and summing `ExtrusionNode.getExtrusion().getE()` — **note: E only, not
D** (`:146-148`, contrast with `findAvailableExtrusion` below). Returns `InScopeEvents(reverse-
order node list, availableExtrusion)`. Leading `TravelNode`s are trimmed off the result
(comment: "prevents odd inward close decisions if the slicer puts in strange moves after the end
of the extrusion", `:154-166`).

### Close decision tree — `insertProgressiveNozzleClose` (`CloseLogic.java:171-331`)

Chosen by the section type containing the retract's prior extrusion:

- **Non-perimeter section (fill/skin/support/skirt)** — try in order: (1) close over available
  non-perimeter extrusion if `>= ejectionVolume` (`overwriteClose`); (2) else look for a
  perpendicular intersection with an inner-perimeter path and `copyClose` onto it; (3) else widen
  the window to everything and `overwriteClose` if enough volume; (4) else
  `partialOpenAndCloseAtEndOfExtrusion` (last resort, opens the valve only partially).
- **Inner perimeter** — (1) close over inner-only extrusion if enough; (2) else widen to
  inner+outer; (3) else partial open. `NotEnoughAvailableExtrusionException` anywhere in this
  branch is swallowed and returns empty (`:275-277`).
- **Outer perimeter** — (1) find an orthogonal intersection with an inner perimeter and
  `copyClose` "inwards" onto it; (2) else `copyClose` from as early as possible in the window;
  (3) else `overwriteClose` if enough volume; (4) else partial open.

Two more strategies exist **only as commented-out code**: `closeInwardsOntoPerimeter`
(`:443-468`) and `reverseCloseFromEndOfExtrusion` (`:410-442`) — their behaviour has been folded
into the outer-perimeter branch's orthogonal-intersection `copyClose`. `closeToEndOfFill` does
not exist anywhere despite being extensively tested in the (fully commented-out)
`CloseLogicTest`.

Verdict: **keep** the three-branch decision tree and its fallback ordering — it encodes real
geometric reasoning (prefer closing over material already being extruded nearby; fall back to
copying a path; fall back to under-filling via partial open). **Keep the commented-out
strategies as reference** (they're recoverable from `CloseLogicTest`'s commented bodies) but
don't resurrect them without a concrete reason — their behaviour is already subsumed.

### `overwriteClose` vs `copyClose` — the two B-ramp formulas

Both take the reverse-order in-scope list and a target volume (`ejectionVolume` or, from a
partial-open caller, the actually-available volume), and both **zero E/D on every node they
touch** (the valve, not the extruder, is metering material during a close) and both stash the
elided volume onto `finalCloseNode.setElidedExtrusion(...)` as the sole channel to the next open
(§8).

- **`overwriteClose`** (`CloseLogic.java:479-622`) — mutates existing nodes in place, splitting
  one extrusion node into two when the target volume falls mid-node.
  `B = (runningTotal / volumeToCloseOver) * nozzleStartingPosition`, computed over the
  **reverse-order** list — so in printed (forward) order, B ramps *down* from
  `nozzleStartingPosition` to `0` as volume is consumed.
- **`copyClose`** (`CloseLogic.java:636-978`) — clones nodes and appends the clones after the
  close point, eliding the originals' extrusion (comment audit trail: `Elided-<id>` /
  `copied node <id>` / `copied node =<id>`, 16-digit id from `SystemUtils.generate16DigitID()`).
  `B = 1 - (runningTotal / volumeToCloseOver)`, computed over the **emission-order** list — B
  ramps down from `1` to `0` directly in printed order. Direction (forwards/backwards along the
  path) is chosen by whichever direction actually reaches the target volume
  (`findAvailableExtrusion`, which — unlike `extractAvailableMovements` — sums **both E and D**,
  `NodeManagementUtilities.java:691-721`).

Both always report `CloseResult(1.0, ejectionVolume, finalCloseNode)` regardless of the true
starting position/volume when called with `useAvailableExtrusion=true` — see §15 bug list.

`partialOpenAndCloseAtEndOfExtrusion` (`CloseLogic.java:376-408`) is the last resort: computes
`bValue = max(min(1, available/ejectionVolume), partialBMinimum)`, rewrites (or inserts) the
preceding open to that partial B via `replaceOpenNozzleWithPartialOpen`, then calls
`overwriteClose` with `useAvailableExtrusion=true` over just the available volume.

**Every retract node is deleted unconditionally**, whether or not a close attempt succeeded
(`CloseLogic.java:1032`) — a close failure becomes a fatal `RuntimeException` for the whole
post-process (`:1154-1156`), not a silently-missing close.

Verdict: **keep, fix** — the two ramp strategies and their in-place-mutate vs. clone-and-elide
distinction are the real engineering content of this module and should be ported deliberately.
Fix the `CloseResult` volume/position misreport (§15) and decide whether a close failure should
remain fatal (current behaviour) or degrade gracefully per-retract.

### Ironing on valved heads

The post processor has no ironing-specific code. CuraEngine writes ironing with the same path
config as top skin (`MeshPathConfigs.cpp`: `ironing_config` is `PrintFeatureType::Skin`), so it
arrives as `;TYPE:SKIN` — and, because it follows the top skin in the same layer, with **no new
`;TYPE:` marker**: the ironing moves land inside the top layer's existing `SkinSectionNode`.
They are recognisable only by being slow (`speed_ironing`, 20 mm/s → `F1200`) and tiny (E of
`0.00008`–`0.002` per move, `ironing_flow` × a ~0.14 mm hop). Everything below follows from the
ordinary close/open rules in this section; nothing was added for ironing.

**Case 1 — no retract between the skin and the ironing pass** (the 20 mm cube on `RBX01-SM`,
where the hop to the first ironing line is short enough that Cura does not retract). Ironing is
just more extrusion in the layer's one open run:

- no extra valve open — the layer's `G1 B1 F150 E<replenish>` is the only one;
- every ironing move keeps its own `E` (the extruder meters it, valve fully open at `B1`), exactly
  like any skin line outside a close window;
- the layer's single closing ramp spans the last `ejectionVolume` (0.8 mm³ on the bundled `RBX01-*`
  heads) of extrusion, which is now the tail of the *ironing pass* rather than the last few skin
  lines. Measured on the cube: ~130 `B` words in the top layer with ironing (`B1` → … → `B0`,
  monotonic) against 8 without. Because ironing runs at a tenth of normal flow, 0.8 mm³ is ~120
  moves, so the valve spends a visible fraction of the pass partly closed;
- every layer below is byte-identical (comments aside) to the same slice without ironing.

**Case 2 — a retract separates the skin from the ironing pass** (derived from `CloseLogic`, not
observed on an `RBX01-*` head: a far-apart top island, or a head/profile whose retract threshold
is lower). The skin run closes as usual, and the ironing pass is its own open→close run with its
own `ejectionVolume` replenish. Ironing volume is small (a few mm³ for a 20 mm square top), so
whenever the pass holds less than one `ejectionVolume` the close falls through to
`partialOpenAndCloseAtEndOfExtrusion`: opens at
`max(available / ejectionVolume, partialBMinimum)` — the `; Partial open B<ideal>` comment shows the
unclamped value — and ramps linearly to `B0` over the pass. The floor means a tiny pass still opens at
`partialBMinimum` (50% on the bundled profiles) rather than at its ideal fraction. `B` is rendered to two decimals, so the last stretch of a long ramp prints as `B0` while still
nominally open.

**Valve-less heads** (`RBXDV-S1`/`S3`) never see any of this: `rbxslicer-workflow` turns off
`REMOVE_ALL_UNRETRACTS` and `OPEN_AND_CLOSE_NOZZLES` for them (ledger W-28), so ironing is plain
extrusion and retracts stay retracts of `±ejectionVolume`.

**Not verified:** the physical result. The volume bookkeeping is self-consistent, but whether a
valve ramping closed over the tail (Case 1) or a half-open valve (Case 2) gives acceptable flow
for ironing has only been judged from the gcode, never printed.

**Pinned by:** `SliceWorkflowIT.ironingOnAValvedHeadExtendsTheTopLayersRunAndClosesOverItsTail`
(real engine, `RBX01-SM`) and `.ironingSlicesOnEveryBundledHead`.

### Perimeter intersection search — `CloseUtilities.findClosestMovementNode` (`CloseUtilities.java:32-135`)

Builds a probe segment of length `perimeterExtrusionWidth_mm * 1.01 * numberOfPerimeters` —
either orthogonal to the final extrusion (for closing inward across perimeters) or collinear,
extended past the endpoint (for closing ahead along a path) — and intersects it against every
consecutive movement pair in the window, keeping the closest intersection that isn't an endpoint
of the search segment itself.

Verdict: **keep** — straightforward, correct-looking computational geometry; no issues found.

### Exceptions — actual reality vs. declared surface

| Exception | Ever thrown? | Effect |
|---|---|---|
| `NotEnoughAvailableExtrusionException` | Yes, from both close strategies | Swallowed at each decision-tree fallback point; escapes to a fatal `RuntimeException` if the last fallback also fails |
| `NodeProcessingException` | Yes | Becomes fatal `RuntimeException` |
| `CannotCloseFromPerimeterException` | **Never** | Declared/caught, dead |
| `NoPerimeterToCloseOverException` | **Never** (only in commented-out code) | Declared/caught, dead |
| `PostProcessingError` | **Never** | Declared/caught, dead |

Verdict: **drop** the three never-thrown exception types unless the port reintroduces a case
that needs them.

---

## 7. Tool selection & assignment

`NozzleAssignmentUtilities.insertNozzleControlSectionsByObject` (`:148-382`) turns the
object/section tree into a tool-select tree. Tool number resolution, first match wins on
`postProcessingMode` (see §9 for what selects the mode):

| Mode | Rule |
|---|---|
| `TASK_BASED_NOZZLE_SELECTION` | Layer 0: `firstLayerNozzle` profile setting (clamped 0/1, else 0). Other layers: per-section-type lookup (table below) |
| `LEAVE_TOOL_CHANGES_ALONE_DUAL`/`_SINGLE` | `objectReferenceNumber` directly |
| `FORCED_USE_OF_D_EXTRUDER` / `_E_EXTRUDER` | `0` / `1` |
| `SUPPORT_IN_FIRST_MATERIAL` / `_SECOND_MATERIAL` | support-family sections → `1`/`0`, else fall through |
| default | `objectToNozzleNumberMap.get(objectReferenceNumber)` — **unguarded unboxing, NPE risk if the key is absent** |

Per-section-type lookup for `TASK_BASED_NOZZLE_SELECTION` — `NozzleManagementUtilities.chooseNozzleProxyByTask` (`:95-155`):

| Section | Profile setting |
|---|---|
| Fill, Skin, anything unmatched (incl. Skirt) | `fillNozzle` |
| Outer perimeter, Inner perimeter | `perimeterNozzle` |
| Support | `supportNozzle` |
| Support interface | `supportInterfaceNozzle` |

**D vs E extruder letter** — `assignExtrusionToCorrectExtruder` (`NozzleAssignmentUtilities.java:84-146`):
in `TASK_BASED_NOZZLE_SELECTION` (the default/production mode) extrusion is **left alone and
always uses E** (comment at `:112`); the D/E remap only applies in the leave-alone/forced modes.
Convention, stated in `ToolSelectNode.java:14-16`: "For DM head — Tool 0 is extruder D, Tool 1 is
extruder E."

**Tool-change emission**: same-tool-number selects are suppressed
(`suppressUnnecessaryToolChangesAndInsertToolchangeCloses`, `UtilityMethods.java:109-154`); a
close is inserted at the end of the outgoing tool-select if needed
(`closeAtEndOfToolSelectIfNecessary`); and if the outgoing tool-select's last child is a
`TravelNode` (the only `MergeableWithToolchange` implementer), the tool change is fused onto that
travel move (`T<n> F... X... Y...` instead of a separate `T<n>` line) rather than emitted
separately. `ToolReselectNode` (plain `T<n>`, no suppression) is inserted periodically —
governed by profile setting `maxClosesBeforeNozzleReselect` — to force the firmware to
re-home/re-seat the valve.

Verdict: **keep** — the assignment logic and tool-change merging are real firmware-friendly
optimizations. **Fix** the unguarded `Integer` unboxing in the default-mode fallback.

---

## 8. Replenish

During a close, the elided volume (material the valve metered instead of the extruder) is
recorded as `elidedExtrusion` on the final close node — the **sole channel** from close to open.
At the next open, `UtilityMethods.insertOpens` (`:221-451`) reads it back via `OpenResult`'s
`outstandingEReplenish`/`outstandingDReplenish` accumulators and fuses it directly into the
open's `NozzleValvePositionNode`:

```
[ToolReselectNode]        ; only if queued
M109                       ; ensure temperature maintained
G1 B1 F150 E0.80000        ; open + replenish, fused into one line
```

**Correction — the example above was previously written as `G1 B1.00 F150 E<replenish>`, which
is wrong.** `NozzlePosition.renderForOutput()` (`providers/NozzlePosition.java:66-80`) sets
`setMaximumFractionDigits(2)` with **no minimum fraction digits**, so a fully-open `B` value of
`1.0` renders as `"B1"`, not `"B1.00"` — unlike `Movement`/`Extrusion`, which pin a minimum.
Verified against source.

**Also — E/D replenish are gated independently, and can duplicate `F150`.**
`NozzleValvePositionNode.renderForOutput()` (`:56-68`) appends `" F150 E<5dp>"` only if
`replenishExtrusionE > 0`, and separately appends `" F150 D<5dp>"` only if
`replenishExtrusionD > 0`. A replenish with zero E and zero D emits **neither** token (the line
is just `G1 B1`), and a replenish with both E and D set emits `F150` **twice** on the same line
(`G1 B1 F150 E0.80000 F150 D0.80000`). Both are legacy behaviour to decide on deliberately when
porting — not accidents to silently normalise away.

`F150` (replenish feedrate) is hardcoded. If no replenish is on record when an open is inserted
(elided volume never got set — e.g. the preceding retract had no close, or crossed a layer with
nothing to close over), a warning is logged and the open proceeds with zero replenish — meaning
the following extrusion will genuinely under-extrude by the ejection volume.

`ReplenishNode` (a standalone node type, `nodes/ReplenishNode.java`) renders the same shape but
is **never instantiated anywhere** — the replenish is inlined into `NozzleValvePositionNode`
instead.

Verdict: **keep** the elided-volume-as-channel design; it's the only way this can work without a
much bigger redesign. **Decide** whether to promote `ReplenishNode` to a real, separate node (
clearer audit trail) or drop it — don't carry the current half-dead state forward unexamined.

---

## 9. Time & volume estimation

`nouveau/timeCalc/TimeAndVolumeCalc.calculateVolumeAndTime` (`:345-700`) is a port of the Robox
firmware's trapezoidal motion planner, walking every node and modelling a 6-axis relative move
(`X,Y,Z,E,D,B`) through junction-speed-limited acceleration:

```
TIMER_FREQ = 96e6/32;  SPEED_UNITS = TIMER_FREQ/65536;  ACCELERATION_UNITS = TIMER_FREQ*SPEED_UNITS/4096
MAX_SPEED = 1200*SPEED_UNITS;  MIN_SPEED = 2*SPEED_UNITS;  ACCELERATION = 12*ACCELERATION_UNITS
MAX_SPEEDS      = {200, 200, 3.5, 35, 35, 6}       mm/s   (X,Y,Z,E,D,B)
STEPS_PER_UNIT  = {133.7, 133.7, 6400, 747, 747, 2500}
FILAMENT_CROSS_SECTIONAL_AREA = π·1.75²/4          (E/D volume→length conversion)
```

Fixed costs: 20s initial homing + 40s purge/levelling charged to layer 0
(`timeForInitialHoming_s`, `timeForPurgeAndLevelling_s`); 1s per tool select
(`timeForNozzleSelect_s`).

Note the lookahead is **only 1 move deep** — `calculate_end_speed` uses only the immediately
previous move as "next", so this is an approximation of the firmware's real multi-move
lookahead, not a faithful reproduction.

**Buckets**: results split into exactly three — E-feedrate-dependent, D-feedrate-dependent,
feedrate-independent — each keyed **per layer** (list position, not `LayerNode.getLayerNumber()`
— a mismatch for files with Cura's negative raft layer numbers). **There is no per-feature
(perimeter/infill/skin) breakdown** — section nodes are explicitly skipped during dispatch.

**Bug — volume double-counting**: every `ExtrusionProvider` node (including `RetractNode`s, with
negative E) increments **both** the E and D volume accumulators unconditionally
(`TimeAndVolumeCalc.java:390-395`), regardless of which extruder is actually in use.

A dead alternate implementation, `calculateVolumeAndTimeOLD`, exists alongside the live one and
is never called.

Verdict: **keep** the firmware-planner approach — it's the only source of ground truth for
Robox timing and worth reproducing carefully, magic numbers included (§16). **Fix** the volume
double-count. **Drop** `calculateVolumeAndTimeOLD`. **Consider** whether per-feature time
breakdown is worth adding, since it doesn't exist today and might be a genuine product gap
rather than a legacy omission.

---

## 10. Heater management (`FilamentSaver`)

Despite its name, `nouveau/filamentSaver/FilamentSaver` (`:45-183`) manages **nozzle heaters**,
not filament — it inserts `M103`/`M104` nodes to avoid cooking idle filament in an unused
nozzle. Constructed as `new FilamentSaver(100, 120)` (`PostProcessor.java:238`) — 100s heat-up
lead time, 120s idle-before-switch-off — and runs **only** for `DUAL_MATERIAL_HEAD` in a
non-forced mode (`PostProcessor.java:400-404`).

Depends entirely on the timing data (`finishTimeFromStartOfPrint_secs`,
`startTimeFromStartOfPrint_secs` on `ToolSelectNode`s) stamped by §9's time estimator — an
ordering constraint: heater-saver must run after time estimation and before the output-write
pass, which is exactly where it sits (`PostProcessor.java:399` between phases 7 and 12 of §3a).

Mechanics: per tool, if its heater is off and it's about to be selected, search backwards for a
node ~100s before the tool-select's start time and insert a heat-on there; if the *other* tool
has been idle >120s, insert a heat-off after its last use (or at the very start of the print if
it was never used). `S`/heater 0 ↔ extruder D; `T`/heater 1 ↔ extruder E.

`FilamentSaverResult` exists but `saveHeaters` returns `void` — the result type is dead.

Verdict: **keep** the heater-timeout behaviour (it's a genuine print-quality feature — cooked
filament in an idle nozzle is a real defect) but **rename** the class/concept on port; "filament
saver" is actively misleading for what it does. **Drop** `FilamentSaverResult`.

---

## 11. Verification

`nouveau/verifier/OutputVerifier.verifyAllLayers` (`:35-140`) checks exactly two invariants,
running **after** the file is already written (§2):

- `EXTRUDE_NO_HEAT` — an extrusion happens while the relevant heater is recorded off. Heater
  state starts "on" after the preamble and is tracked via `M104`/`M103` S/T argument patterns.
- `EXTRUDE_NOT_FULLY_OPEN` — gated on `OPEN_AND_CLOSE_NOZZLES`; fires when B `< 1` during a
  positive E or D extrusion.

**Deduplication hides repeats**: the result set is cleared on every `ToolSelectNode`, so at most
one result of each type surfaces per tool-select block, not per actual violation.

Verdict: **keep** both invariants — they're cheap and catch real defects. **Fix** the
per-tool-select dedup if the intent is genuinely "one result per distinct violation" rather than
"one result per tool-select" — decide which was intended and make it explicit either way.

---

## 12. Output format

**Header** (`OutputUtilities.prependPrePrintHeader`, `:43-79`) — a banner, a post-processed-on
timestamp, a `; Settings` block (`infillLayerThickness`, `fillExtrusionWidth_mm`, per-nozzle
`ejectionvolume` when in use), then the `before_print` macro wrapped in
`; Pre print gcode` / **`; End of Pre print gcode`**. That closing comment string is a load-bearing
sentinel — the legacy `GCodeValidator` scans for it to know where to start validating
(`GCodeValidator.java:93`).

**Footer** (`appendPostPrintFooter`, `:94-132`) — the `after_print` macro, then a time/volume
summary: per-extruder (E, D) volume + feedrate-dependent time, feedrate-independent time, and a
grand total.

**Statistics** (`postprocessor/PrintJobStatistics.java`) — one GCode comment line per field,
format `;#Statistics:<fieldName>|-><jacksonJson>`, written via reflection over
`getDeclaredFields()` (any field lacking exactly one `@JsonIgnore` gets emitted — a slightly
brittle contract). Field order (`:38-55`, order is the file's line order):
`printedWithHeadID, printedWithHeadType, requiresMaterial1, requiresMaterial2, printJobID,
projectName, profileName, layerHeight, numberOfLines, eVolumeUsed, dVolumeUsed,
layerNumberToLineNumber, layerNumberToPredictedDuration_E_FeedrateDependent,
layerNumberToPredictedDuration_D_FeedrateDependent,
layerNumberToPredictedDuration_FeedrateIndependent, predictedDuration,
lineNumberOfFirstExtrusion, projectPath`. `lineNumberOfFirstExtrusion` is hardcoded to `0` at the
production call site (`PostProcessor.java:472`) — never actually computed.

Verdict: **keep** the header/footer/statistics shape and the `; End of Pre print gcode` sentinel
if any downstream tool still scans for it. **Fix** `lineNumberOfFirstExtrusion` — either compute
it or drop the field. **Keep** the reflection-based statistics read/write but note the brittle
`@JsonIgnore`-count check if porting it verbatim.

---

## 13. Spiral print fix

`nouveau/spiralPrint/CuraSpiralPrintFixer.fixSpiralPrint` (`:1-54`) — Cura's spiralise/vase mode
keeps Z rising continuously through extrusion, but still emits per-layer travel moves, which
produce visible blobbing ("shagging") on a Robox. Fix: once the first extrusion node with Z set
is seen, a latch flips permanently and **every subsequent travel node in the whole print** is
collected and deleted (collect-then-delete, to avoid mutating a live tree iterator).

Verdict: **keep** — narrow, well-understood fix for a real Cura/Robox interaction. **Fix** the
gate: legacy reads `printerOverrides.getSpiralPrintOverride()`, a value `PrinterSettingsOverrides`
also separately writes into the profile it hands the slicer
(`addOrOverride("spiralPrint", …)`) — two copies of the same flag that can disagree. The port
gates on `PostProcessorSettings.spiralPrint()` (profile key `spiralPrint` / Cura
`magic_spiralize`) instead, so there is one source of truth. See `PORTING_LEDGER.md`.

---

## 14. Dead / do-not-port inventory

**`PostProcessorFeature` values never read** (`nouveau/PostProcessorFeature.java`):
`FIRST_LAYER_OVERTRAVEL_CLOSE`, `OPEN_NOZZLE_FULLY_AT_START`, `REPLENISH_BEFORE_OPEN`,
`RETRACT_AT_TOOLCHANGE` (read but never enabled), `MOVE_PERIMETERS_TO_FRONT`,
`MOVE_SUPPORT_AFTER_MODEL` (both read but their only enabling code is commented out). Only
`REMOVE_ALL_UNRETRACTS`, `OPEN_AND_CLOSE_NOZZLES`, `INSERT_CAMERA_CONTROL_POINTS` are live.

**`PostProcessingMode` values unreachable**: `SUPPORT_IN_FIRST_MATERIAL`,
`SUPPORT_IN_SECOND_MATERIAL`, `LEAVE_TOOL_CHANGES_ALONE_SINGLE` — all only ever assigned from
commented-out code (`PostProcessor.java:198-224`).

**Whole non-`nouveau` `postprocessor/*` package** — superseded by `nouveau/`, mostly dead:
`events/*` (23 classes), `GCodeFileParser`, `GCodeTranslationEventHandler`, `LegacyExtrusionBuffer`,
`PostProcessingBuffer` (its `closeNozzle` body is empty), `GCodeValidator` (text-level ancestor
of `OutputVerifier`, alive only via its own tests). Still genuinely live from that package:
`RoboxiserResult`, `PrintJobStatistics`, `GCodeOutputWriter`/`LiveGCodeOutputWriter`, `NozzleProxy`
(used heavily by `nouveau/`).

**Other dead code**: `nouveau/StackOperations` (parboiled helper, zero references anywhere);
`nouveau/filamentSaver/FilamentSaverResult`; `nouveau/timeCalc/TimeAndVolumeCalc.calculateVolumeAndTimeOLD`;
`ReplenishNode`/`NozzleValvePositionDuringTravelNode` (never instantiated);
`NozzleManagementUtilities.determineNozzleStateAtEndOfLayer`/`chooseNozzleProxyForDifferentialSupportMaterial`
(no callers); `NodeManagementUtilities.tidySections` (call site commented out).

**Stylus/plotter path**: `postprocessor/stylus/PrintableShapesToGCode` is a completely
independent pipeline (own input type `PrintableShapes`, own writer, own macros) that shares only
node classes with the FDM post processor and has **zero callers** — it's an unwired entry point.
Its real consumer is `importers/twod/svg/DragKnifeCompensator`, which uses the
`Stylus{Lift,Plunge,Scribe,Swivel}Node` family directly. This whole family belongs with the SVG
2D importer, not the GCode post processor.

Verdict: **drop** everything in this section from the port. If the stylus/plotter path is wanted
in `rbxslicer-*` at all, it belongs in a future importer module, not here.

---

## 15. Latent bugs to fix, not inherit

- **NPE risk**: `partialOpenAndCloseAtEndOfExtrusion` catches `NotEnoughAvailableExtrusionException`
  from its internal `overwriteClose` call and only logs it, leaving `closeResult` empty, then
  immediately calls `.get()` on it (`CloseLogic.java:401-405`).
- **`CloseResult` misreports partial closes**: both `overwriteClose` and `copyClose` always
  construct `CloseResult(1.0, ejectionVolume, ...)` even when called with
  `useAvailableExtrusion=true` and the true starting position/volume differ
  (`CloseLogic.java:615, 971`); the partial-open caller has to reconstruct the true values itself
  afterward.
- **`NozzlePosition.clone()` drops `partialOpen`** (`NozzlePosition.java:84-90`) — a cloned node
  (as happens throughout `copyClose`) silently loses its partial-open flag.
- **Inconsistent E vs E+D summing**: `extractAvailableMovements` sums only `E`
  (`CloseLogic.java:146-148`) while `findAvailableExtrusion` sums `E+D`
  (`NodeManagementUtilities.java:716-717`) — the same "how much extrusion is available here"
  question answered two different ways in the same close computation.
- **`sectionNodes` not cleared per retract**: `calculatePerRetractExtrusionAndNode` resets
  `extrusionInRetract` to 0 on each retract but the accumulated `sectionNodes` list is not
  cleared, so sections accumulate across retracts within a tool select
  (`NodeManagementUtilities.java:257-320`).
- **`layerNumberToLineNumber` mixes two indexing schemes**: insertion is keyed by
  `LayerNode.getLayerNumber()` (can be negative for Cura rafts) while `TimeAndVolumeCalc`'s
  duration maps are keyed by list position — not guaranteed co-indexed.
- **Unguarded map unbox**: `NozzleAssignmentUtilities.java:344` unboxes
  `objectToNozzleNumberMap.get(objectReferenceNumber)` with no presence check, and the only
  producer of that map (`PostProcessorTask.java:113-125`) merely warns on a missing mapping
  rather than failing.

Verdict: **fix all of the above** during the port — none require a design change, all are
one-function-scope corrections once identified.

---

## 16. Magic numbers

| Value | Meaning | Ref |
|---|---|---|
| `12000` mm/min | Hardcoded travel-to-start feedrate before a `copyClose` | `CloseLogic.java:767` |
| `F150` | Hardcoded replenish feedrate | `NozzleValvePositionNode.java:60,66` |
| `5` mm³ | `outOfUseNozzleRelief` — extra replenish on first use after a toolchange | `UtilityMethods.java:235` |
| `100s` / `120s` | `FilamentSaver` heat-up lead / idle switch-off | `PostProcessor.java:238` |
| `0.00001` | `MathUtils.compareDouble` epsilon in close-volume comparisons | `CloseLogic.java:502,824` |
| `999` | Seed value for "no intersection found yet" distance | `CloseUtilities.java:76` |
| `100` segments | Curve flattening resolution (stylus path only) | `PrintableShapesToGCode.java:197` |
| `20s` + `40s` | Fixed homing + purge/levelling time, charged to layer 0 | `TimeAndVolumeCalc.java:49-55` |
| `1s` | Fixed tool-select time | `TimeAndVolumeCalc.java:51` |
| `0.2mm` | Z print-volume tolerance (firmware v753+, ARR-26/ARR-21) | `GCodeParser.java:55-58` |

Verdict: **keep all values**, they are calibrated to real firmware/mechanical behaviour, but
**name them as constants with comments explaining provenance** in the port rather than leaving
them as bare literals — several of the above were only findable by grep in the legacy code.

---

## 17. Port decisions (resolved)

Originally recorded as open, per the user's instruction to flag rather than pre-commit. All four
are now resolved — see `PORTING_LEDGER.md` and §19 for the full decision record with rationale.

1. **Parser implementation** — **RESOLVED: hand-written recursive descent**, in
   `org.rbxslicer.postprocessor.parse`. The live grammar (`GCodeParser.java` + 2-rule
   `Cura4PlusGCodeParser.java`, 1334 lines) is only ~600 lines of real semantics; the rest is
   parboiled ceremony (25 anonymous `Action` classes, `Var<T>` machinery) that collapses to plain
   statements and locals. Keeps the module cleanly JPMS-modular like every sibling, and eliminates
   two real legacy bug classes: non-transactional actions (a failed `FirstOf` branch can leave
   mutated parser state) and the global value-stack drain (`while
   (context.getValueStack().iterator().hasNext())`, 9 sites).
2. **Geometry library** — **RESOLVED: small local 2D types**, in
   `org.rbxslicer.postprocessor.geometry` (~70 lines: `Vec2`, `Vec3`, `Segment2`, segment
   intersection). No commons-math3. Legacy usage is trivial (`Vector2D(x,y)`, `Vector3D(x,y,z)`,
   `Vector2D.distance()`) plus 5 JavaFX-free members of the 446-line `MathUtils`.
3. **Dependency-management gap** — **RESOLVED: no new entries needed.** Both `jackson-databind`
   and `log4j-api` are already managed in `rbxslicer-parent/pom.xml`. Choosing local geometry and
   a hand-written parser (decisions 1–2) means neither parboiled nor commons-math3 is ever added.
4. **Progress/async plumbing** — **RESOLVED: plain functional interfaces.** `DoubleProperty
   taskProgress` → `DoubleConsumer`; `javafx.concurrent.Task` (used only for
   `isCancelled()` polling) → `BooleanSupplier`. No JavaFX dependency anywhere in this module.

---

## 18. Test assets worth reclaiming

From `openautomaker-base/src/test/java/.../postprocessor/` and
`src/test/resources/postprocessor/`:

- **`GCodeEventNodeTest`** (**16** live tests — 25 `@Test` methods, 9 commented out) — pins the
  tree/iterator contract that every other phase walks. Builds one fixed 16-node tree:
  `A -> [B1 -> [C1,C2,C3], B2 -> [C4,C5,C6], B3 -> [C7 -> [D1,D2,D3], C8, C9]]`. Concrete
  contracts worth calling out because they are the port's acceptance criteria, not just its test
  count: `treeSpanningIterator(null)` from `A` yields all 15 descendants; resuming with
  `startList=[B3,C7]` yields the remaining 5 (`D1,D2,D3,C8,C9`); `treeSpanningBackwardsIterator()`
  from `C8` yields 14, the `...AndMe` variant yields 15; `getAbsolutelyTheLastEvent()` from `A`
  returns **`C9`, not `D3`** — the last *sibling* at the deepest-last branch, not the deepest
  descendant; `getSiblingBefore()` on a first child returns `Optional.empty()` rather than
  wrapping to a cousin. Port these 16 tests **first, before writing `GCodeEventNode` itself** —
  they are the executable specification for the one class the whole pipeline walks.
- **`nouveau/helpers/{TestDataGenerator,LayerDefinition,ToolDefinition}`** — the fixture engine
  behind the aux-component tests (`FilamentSaverTest`, `OutputVerifierTest`,
  `TimeAndVolumeCalcTest`). Fakes what `TimeAndVolumeCalc` would have produced so those tests can
  run without a full parse. Port early — most other tests in this area are built on it.
- **Large Cura fixtures, currently exercising nothing** (`PostProcessorTest` is fully
  commented out): `complexTest.gcode` (23,420 lines, 91 layers), `curaTwoObjects.gcode` (29,048
  lines, 71 layers), `cura_2_colour_dice.gcode` (12,952 lines, 50 layers). **Caveat: these are
  pre-Cura-4 dialect** (`;Generated with Cura_SteamEngine DEV` header) while the only live parser
  is `Cura4PlusGCodeParser` — there are **no Cura 4/5 fixtures anywhere in the legacy repo**.
  Treat these as a starting point for grammar coverage, but generate fresh Cura 4/5 fixtures
  early rather than assuming these prove the target dialect works.
- **`statisticsTestInput.gcode`** (5,042 lines) — a genuine post-processed output; usable as a
  golden reference for the header/footer/statistics format (§12), not just the statistics
  parser test it currently backs.
- **`validatorTest_*.gcode`** (4 tiny fixtures, 2-3 lines each) — cheap text-level smoke tests for
  the "extrude only while open" / "no open-without-close" invariants that `OutputVerifier` (§11)
  also checks structurally. Worth keeping as a fast regression net independent of the full parser.
- **`CloseLogicTest`** (2,323 lines, all commented out) — the richest surviving spec of close
  behaviour despite being non-executing; mine the commented test bodies
  (`testCloseToEndOfFill_*`, `testOverwriteClose_SingleSection`, `testInsertCloseNodes_withRetracts`,
  etc.) as informal documentation of expected close geometry when implementing §6.
- **`RoboxGCodeParserTest`** (13 live tests) — the M-code S/T argument parsing semantics
  (`testMCode_{SOnly,SValue,TOnly,TValue,STValue,STNoValue}`) that `OutputVerifier` and
  `FilamentSaver` both depend on for heater state tracking.

Verdict: **port** `GCodeEventNodeTest` and the `TestDataGenerator` fixture engine first, as
infrastructure. **Reclaim** the large Cura fixtures as smoke tests once the parser exists, but
budget separately for authoring real Cura 4/5 fixtures rather than assuming the legacy ones are
sufficient.

---

## 19. Port decisions and deliverables

Six decisions locked with the user before implementation began:

1. **Full port**, executed as milestones with a build+test gate at each — not a partial or
   foundation-only port.
2. **Parser: hand-written recursive descent** (§17.1).
3. **Geometry: small local 2D types** (§17.2). No new `dependencyManagement` entries (§17.3).
4. **Settings input: plain immutable records**, caller-constructed — not an interface with zero
   implementations. Exactly 14 profile values are needed (§7, §13, §16) — including `spiralPrint`
   (Cura `magic_spiralize`), read from the profile rather than from a separate override flag, so
   it can't disagree with what the slicer was actually told (§13); a future `rbxslicer-profile`
   module constructs the records, and this port is not blocked on it — confirmed by a dedicated
   survey: the postprocessor is the shallowest of 22+ `RoboxProfile` consumers in the legacy
   codebase (one-way read, no mapping-DSL, no cross-key derivation), versus e.g. the slicer
   config writer's ~180 keys/slicer or the settings-editor UI's 221-setting schema.
5. **Fidelity: bug-compatible on the 9 output-affecting node-tree quirks (§6, listed in
   `PORTING_LEDGER.md` as `Q-a`…`Q-i`); fix the output-invisible bugs (§15).** This keeps a
   byte-diff golden harness against legacy output possible — the only strong correctness oracle
   available, since every legacy end-to-end test (`PostProcessorTest`, `CloseLogicTest`) is
   commented out.
6. **No JavaFX, no Guice, no i18n, no notification-manager** in this module (§2, §6, §10 heater
   coupling, §14 camera coupling).

`PORTING_LEDGER.md` (this directory) is the authoritative, per-behaviour fidelity record —
FIXED / KEPT / DEFERRED / DROPPED with legacy citation, golden-diff impact, and the test that
pins each verdict. This spec records *what the legacy does*; the ledger records *what the port
did about it*. Keep the two separate — the ledger updates every milestone, this document should
not need to.

## 20. Golden reference corpus

A byte-diff harness against legacy output is achievable with zero edits to legacy code:
`openautomaker-base/src/test/java/org/openautomaker/base/inject/BaseTestModule.java` already
wires a full Guice injector (`DevNullNotificationManager`/`DevNullTaskExecutor`), and
`HomePathPreference` auto-resolves to `openautomaker-test-environment/env/app` under Surefire
with no fixtures to author.

**Three-rung ladder**, keyed on real heads/profiles already present in the test environment:

| Rung | Head | Mode | Exercises |
|---|---|---|---|
| A — valve-less | `RBXDV-S3` (`SingleLite.roboxhead`, `ValveType.NOT_FITTED`) | closes/opens force-disabled (§6) | parse→render→write identity, unretract-as-±ejectionVolume, orphan rehoming, tool assignment, time/volume, header/footer/stats |
| B — SM valved | `RBX01-SM`, `printer=null` | full close/open | `CloseLogic` all 3 branches, `insertOpens`+replenish, toolchange fusion |
| C — DM valved | `RBX01-DM` + mocked `Printer` | dual-tool | D/E remap, heater scheduler (DM-only, §10), dual-tool stats |

Two nondeterminism sources must be normalised identically on both sides of the diff:
1. The header timestamp (`OutputUtilities.java:48-50`) — strip it.
2. Random 16-hex IDs from `SystemUtils.generate16DigitID()` land in output as node comments
   (`CloseLogic.java:642,835-856`). Do **not** blanket-regex to a constant — that masks
   copied/elided pairing errors. Normalise to first-occurrence sequential aliases (`ID001`,
   `ID002`, …) on both sides; the port injects a `Supplier<String>` ID source, deterministic in
   tests.

**Coverage gap, load-bearing to record here rather than only discover during implementation**:
all three legacy fixture files (`complexTest.gcode`, `curaTwoObjects.gcode`,
`cura_2_colour_dice.gcode`) emit only `;TYPE:WALL-OUTER`, `;TYPE:WALL-INNER`, and `;TYPE:FILL` —
**no `SKIN`, `SKIRT`, `SUPPORT`, or `SUPPORT-INTERFACE` section anywhere in the corpus**. The
golden diff is therefore a strong *regression* net and a weak *coverage* net: the non-perimeter
close branch is only ever exercised via `FILL`, the support-nozzle lookups in
`chooseNozzleProxyByTask` (§7) are untested by the golden set, and the `;TYPE:SKIRT` asymmetry
bug (§4) has no fixture that triggers it. Fresh Cura 5 fixtures covering all four missing section
types must be authored during the parser milestone and added to the rung-A set — they will
parse, since `Cura4PlusGCodeParser` is strictly more permissive than the dead `CuraGCodeParser`
(the only difference is `IsASection()` being commented out).

**Status: rungs A and B captured.** Both live in
`rbxslicer-postprocessor/src/test/resources/golden/expected/{A_valveless,B_sm_valved}/`, one
`_robox.gcode` + `.statistics` + `.manifest.json` triple per fixture (6 combinations, 18 files).
Captured via
`openautomaker-base/src/test/java/org/openautomaker/base/postprocessor/nouveau/GoldenCaptureTest.java`
(`@Disabled` — never runs in CI), which constructs `PostProcessor` directly rather than through
`PostProcessorFactory` — Guice's generated factory proxy rejects `null` for any `@Assisted`
constructor parameter lacking an explicit `@Nullable` annotation (`printer`, `taskProgress`,
`cameraTriggerData` all lack one), but the plain constructor has no such restriction, and
`printer == null` is real, intentional legacy behaviour: the headless "no printer connected"
path. Determinism verified empirically — two independent capture runs diff byte-identical after
normalisation. One real bug caught and fixed during capture: the first timestamp-strip regex
didn't match `OutputUtilities.java:50`'s actual text
(`"; File post-processed by the CEL Tech Roboxiser on ..."`), letting a wall-clock timestamp leak
into the first attempt — caught by inspecting the output before treating it as golden, fixed
before any file was accepted. The manifest capture incidentally confirmed §6's claim
empirically: `PostProcessor`'s constructor mutates the passed-in `PostProcessorFeatureSet` in
place (rung A's manifest shows `REMOVE_ALL_UNRETRACTS`/`OPEN_AND_CLOSE_NOZZLES` already absent
from the *same* feature-set object that was constructed with all four enabled, because the
valve-less force-disable ran on it during construction). Rung C (DM, dual-tool, needs a mocked
`Printer`) is deferred to the milestone that needs it (M4/M5) — not built speculatively now.
