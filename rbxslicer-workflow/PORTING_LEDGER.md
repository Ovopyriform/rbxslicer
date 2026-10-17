# Porting Ledger

Per-behaviour fidelity record for `rbxslicer-workflow`'s port of the legacy
`GCodeGeneratorTask`/`SlicerTask`/`PostProcessorTask` chain
(`openautomaker-base/.../services/gcodegenerator/`, `.../slicer/`, `.../postProcessor/`). Verdict
vocabulary matches the sibling modules' ledgers: **FIXED** (a legacy defect, not carried forward),
**KEPT** (legacy behaviour preserved, bug-compatible or not), **CHANGED** (deliberately different
by design, not a bug), **NEW** (no legacy behaviour to port — a fresh decision this module had to
make on its own, since it wires stages together in a way legacy never modularised this way).

Each row cites the legacy source when one exists and names the test that pins the verdict.

## Rows

### W-01 — PLA cooling hack (KEPT)

Legacy (`GCodeGeneratorTask.java:186-203`): either loaded reel being PLA forces
`enableCooling=true`, `minFanSpeed_percent=100`, `maxFanSpeed_percent=100`. Mapped through
`RoboxKeyMapping`'s authoritative legacy-key table (`enableCooling` -> `cool_fan_enabled`,
`minFanSpeed_percent`/`maxFanSpeed_percent` -> `cool_fan_speed_min`/`max`), not guessed.
**Pinned by:** `MaterialSettingsOverlayTest.plaOnEitherExtruderForcesFanTo100Percent`,
`.nonPlaMaterialsLeaveCoolingSettingsUntouched`.

### W-02 — ABS raft hack, draft quality (KEPT)

Legacy (`GCodeGeneratorTask.java:205-211`): ABS on either reel + `DRAFT` quality sets
`raftBaseLinewidth_mm=1.250`, `raftAirGapLayer0_mm=0.285`, `interfaceLayers=1`. First two mapped
via `RoboxKeyMapping` (`raft_base_line_width`, `raft_airgap`); `interfaceLayers` has no
`RoboxKeyMapping` entry (absent from that table and from `rbxslicer-printprofile`'s
`PORTING_LEDGER.md`'s orphaned-key list) — mapped here to `raft_interface_layers` by inspecting
the real Cura settings schema directly (`cura-settings.json`), the closest and only plausible
match. **Pinned by:** `MaterialSettingsOverlayTest.absOnDraftQualityOverridesRaftSettings`.

### W-03 — ABS raft hack, normal quality: copy-paste bug (FIXED)

Legacy (`GCodeGeneratorTask.java:214-217`): the `NORMAL`-quality branch's boolean condition reads
`effectiveFilamentsProperty().get(0)`'s material **twice** — once for extruder 0, and again where
extruder 1's material should have been checked (`.get(0).getMaterial()` instead of
`.get(1).getMaterial()` in the second disjunct). ABS loaded only on extruder 1 therefore never
triggers this branch in legacy. Not a documented/intentional quirk — an unintended copy-paste slip
with no behavioural value worth preserving (unlike the bug-compatible quirks
`rbxslicer-postprocessor`'s ledger pins against real golden output). Fixed here: both extruders are
checked correctly. **Pinned by:**
`MaterialSettingsOverlayTest.absHackChecksBothExtrudersUnlikeTheLegacyCopyPasteBug`.

### W-04 — Stylus-head nozzle-open/close suppression (CHANGED)

Legacy (`PostProcessorTask.java:87-107`, per the exploration that informed this module's plan):
`OPEN_AND_CLOSE_NOZZLES` (and other nozzle-open features) suppressed for head ids `"RBX01-SL"`/
`"RBX01-DL"`. Neither id, nor any `HeadType.STYLUS_HEAD`-typed head at all, exists in
`rbxslicer-printhead`'s current bundled default set (confirmed by inspecting every bundled
`.rbxprinthead` file's `type` field). Gating on the literal id list would therefore be dead code
that silently does nothing — this module gates on the structural
`RbxPrintHead.getType() == HeadType.STYLUS_HEAD` instead, which is correct regardless of which id
a stylus head eventually ships under. **Pinned by:**
`PostProcessorFactoryTest.suppressesNozzleOpenCloseForStylusHeads` (against a synthetic
`STYLUS_HEAD`-typed head, since none is bundled).

### W-05 — Only the three live `PostProcessorFeature`s are enabled (CHANGED)

Legacy (`PostProcessorTask.java:87-107`) enables `OPEN_NOZZLE_FULLY_AT_START` and
`REPLENISH_BEFORE_OPEN` alongside `REMOVE_ALL_UNRETRACTS`/`OPEN_AND_CLOSE_NOZZLES`. Per
`rbxslicer-postprocessor`'s own CLAUDE.md, only `REMOVE_ALL_UNRETRACTS`, `OPEN_AND_CLOSE_NOZZLES`,
and `INSERT_CAMERA_CONTROL_POINTS` have any enabling code anywhere in the ported pipeline — setting
the other two would be a no-op. Not enabled here, for clarity (a feature flag that does nothing
would be misleading in a fresh implementation, unlike carrying it forward silently in an already-
ported module). **Pinned by:** `PostProcessorFactoryTest.enablesTheThreeLiveFeaturesForANonStylusHead`.

### W-06 — Extruder-number-to-letter convention (KEPT)

Legacy (`Extruder.getExtruderLetterForNumber`): extruder `0` -> `"E"`, extruder `1` -> `"D"`.
Reused verbatim for `PostProcessorFactory.buildObjectToNozzleNumberMap`'s
`IProjectModel.getExtruder()` (int) -> `RbxPrintHead.getNozzleIndexForExtruder(String)` (letter)
bridge. **Pinned by:** `PostProcessorFactoryTest.mapsEachLeafModelsExtruderToItsPrintingNozzleIndex`
(against the real bundled `RBX01-DM` head, whose two nozzles map to opposite letters).

### W-07 — Extruder-index inversion (DROPPED, not ported)

Legacy inverted extruder numbers in two paired places specific to the CLI invocation shape
(`SlicerTask.java:180-186`'s `-e{extruderNo}` argument swap, `CuraDefaultSettingsEditor.java:166-181`'s
single-nozzle `"extruder"`-type coercion). Both exist only because the legacy CLI path built one
`.def.json` per extruder and needed to compensate for how CuraEngine's `-e`/`-l` flags paired mesh
files to extruder slots. The Arcus path used here assigns each mesh's extruder directly via a
per-object `extruder_nr` setting (see `CuraSettingsAssembler.collectMeshes`) — there is no
CLI-argument-pairing step to compensate for, so neither half of the inversion has anything to port
against. Confirmed empirically, not just by inspection: `SliceWorkflowIT` slices a real single-
extruder cube through the real engine with no inversion applied and succeeds.

### W-08 — Progress weighting (KEPT)

Legacy (`GCodeGeneratorTask.java:108,139,149`): PREPARE-ish setup at 10%, slicer at 10-60%,
post-processor at 60-100%. Reused directly, with a 95-100% WRITE phase carved out of the tail
(legacy has no equivalent — its post-processor's 100% *is* "done", since legacy writes the
`.roboxprofile`/gcode files as side effects of the slice/post-process steps themselves rather than
a distinct final archive write). **Pinned by:** inspection of `SliceWorkflow.runOrThrow`'s
`progress.accept` call sites — no dedicated timing test; the phase boundaries are behavioural
documentation, not a numeric contract worth pinning independently of the phases they gate.

### W-09 — Mesh bed-coordinate convention (NEW; FIXED after a real-engine test caught it)

No legacy behaviour to port against: legacy's STL export swizzled `(x, z, -y)` from an internal
Y-up JavaFX scene graph into the slicer's own frame — a quirk of that scene library, not a format
requirement, and irrelevant here since `rbxslicer-project`'s `.rbxproj` format is a clean v2
design with its own documented axis convention. *(At the time this row was written, that
convention was `x`=width, `y`=height/"drop-to-bed", `z`=depth — since re-axised; see "Superseded"
below.)* `rbxslicer-mesh`'s `TriangleMesh`/`MeshTransform` stay in that same local frame; this
module's `CuraSettingsAssembler` is the one place a CuraEngine-frame conversion could matter.

**The first implementation shipped with no swap and was wrong.** Reasoning alone (and 32 passing
unit/fake-engine tests, none of which exercise a real engine's own axis interpretation) concluded
no swap was needed. `SliceWorkflowIT` — the only test that drives a real CuraEngine binary —
falsified that: CuraEngine's `MeshGroup.cpp` applies `mesh_position_x/y/z` as a plain
`Point3LL(x, y, z)` offset with no relabeling, so whichever local axis is sent as the vertex's
third component becomes CuraEngine's own build (`Z`) axis. Sending this module's local frame
unswapped therefore handed CuraEngine the mesh's local *depth* as its build height and the local
*height* as its `Y`-bed-depth position — `CuraGCodeParser`'s own bed-bounds check on the resulting
real gcode correctly rejected the result (`GCodeParseException: Y value outside bed`).

**Swapping two axes alone is a second, subtler bug: it mirrors the mesh.** A two-axis swap has
determinant -1 — every triangle's winding is reversed relative to the new axes, which real-engine
output confirmed directly: an axis-swap-only fix still parsed, but produced a bounding box far
larger than the 20mm input cube (`;MAXX`/`;MAXY` in the hundreds of mm), the signature of a slicer
computing garbage cross-sections from an inside-out mesh, not a placement error (this specific
test cube's own symmetry meant a naive before/after comparison of just the axis swap couldn't
have distinguished "correct" from "mirrored" — the garbage-bounds symptom is what actually gave
it away).

Fixed (at the time): `CuraSettingsAssembler.toEngineFrame` swapped local `Y`/`Z` into CuraEngine's
`Y`(depth)/`Z`(height) *and* swapped the last two vertices of each triangle to restore consistent
outward winding in the new frame. **Pinned by:** `SliceWorkflowIT` (real engine, real cube, real
bed placement — now green, with a tight bounding box matching the 20mm input) and
`CuraSettingsAssemblerTest.nestedGroupTransformComposesOntoTheLeafsOwnTransform` (pure transform-
composition math, independent of engine coordinate assumptions). This row was the concrete
argument for keeping `SliceWorkflowIT` in the suite even though it needs a native binary and is
excluded from the default build — it was the only test in this module that could catch either half
of this bug.

**Superseded.** `rbxslicer-mesh`'s local frame was later re-axised to be right-handed and `Z`-up —
identical to CuraEngine's own frame (see `rbxslicer-parent/COORDINATES.md`) — specifically to
retire this conversion rather than carry it forward as permanent bridging code between two
`rbxslicer`-internal frames that had no reason to differ. `CuraSettingsAssembler.toEngineFrame` has
been deleted outright (not left as a no-op); `CuraSettingsAssemblerTest` gained
`meshVerticesReachArcusMeshUnmodifiedInTheSameZUpFrame` to pin that vertices reach `ArcusMesh`
unswapped. `SliceWorkflowIT` is still the only test that can catch a *regression* of this kind
(a reintroduced swap, or a newly-mismatched frame), so it remains load-bearing for the same reason
this row originally argued for keeping it.

### W-10 — Object-to-nozzle-number-map keying (NEW, inference)

No legacy behaviour to port: legacy's own `objectToNozzleNumberMap` construction
(`PostProcessorTask.java:113-125`) is keyed the same way — by object index in slice order — but
that index came from Cura's CLI invocation order, a different mechanism than Arcus's `ObjectList`.
This module keys the map by each leaf model's position in
`CuraSettingsAssembler.leafModelsInGcodeOrder`, the exact order meshes are added to the `Slice`
message's object list — a reasonable inference that `CuraGCodeParser`'s `;MESH:` markers appear in
that same order, but not a value CuraEngine's Arcus protocol ever echoes back explicitly. See that
method's javadoc. **Pinned by:** `SliceWorkflowIT` end-to-end (confirms the inference holds for a
real single-object slice); multi-object ordering is exercised only by
`PostProcessorFactoryTest.mapsEachLeafModelsExtruderToItsPrintingNozzleIndex`, which does not
involve the real engine.

### W-11 — Statistics write-back (FIXED — a gap in this module's own first draft, not legacy)

`PostProcessor.processInput` only populates `RoboxiserResult.getPrintJobStatistics()` — it never
writes the `;#Statistics:` block into the gcode sink itself (confirmed by reading
`PostProcessor.java:340-373`: `writer`/the sink is fully written by the time `PrintJobStatistics`
is constructed, and nothing after that point touches the sink again). Legacy's own
`PostProcessorTask.java:150-154` writes that block to a **separate** `.statistics` sidecar file —
a concept this project format has no slot for (see the plan's "End boundary" decision: gcode +
statistics land together in `.rbxproj`, there is no sidecar). `SliceWorkflow.runOrThrow` calls
`PrintJobStatistics.writeStatisticsToFile(sink)` itself, appending the block onto the same gcode
that becomes `gcode/output.gcode`, while the sink is still open. **Pinned by:**
`SliceWorkflowTest.firstRunSlicesAndWritesGcodeIntoTheArchive` (asserts the extracted gcode
contains `;#Statistics:`).

### W-12 — `mesh_position_x`/`y` (DROPPED — real-engine testing showed it isn't needed)

Legacy's `Cura4PlusConfigConvertor` sets `mesh_position_x/y = -(machine_width/2), -(machine_depth/2)`
(`openautomaker-base/.../slicer/Cura4PlusConfigConvertor.java:68-155`), which an early version of
`MachineSettings.global` copied on the (untested) assumption that CuraEngine needs this to place a
corner-origin mesh sensibly on a `machine_center_is_zero=false` bed. Real-engine testing showed
this assumption was simply wrong for this module's pipeline: with no `mesh_position` override at
all, a single mesh group's bed footprint already landed at a reasonable position on the bed
(centered-ish, comfortably inside `[0, machine_width] x [0, machine_depth]`); adding the
half-width/half-depth offset on top pushed it toward — and, combined with W-09's axis bug still
present at the time, off — the bed corner. This is very likely because legacy's own STL export
pre-centered each mesh around its own local origin before ever writing the file (a step this
module's mesh pipeline does not replicate — see `rbxslicer-mesh`'s CLAUDE.md), making legacy's
negative offset correct for *that* input shape and simply inapplicable to this module's
corner-origin (`0` to bounding-box-size) mesh vertices. Dropped entirely rather than guessing a
replacement formula: `MachineSettings.global` no longer sets `mesh_position_x`/`y` at all, leaving
CuraEngine's own (apparently sufficient) placement in effect. **Pinned by:** `SliceWorkflowIT` —
the bounding box in the real captured gcode is checked implicitly by the post-processor's own bed-
bounds validation, which only passes when the object is actually on the bed.

### W-13 — Per-feature extruder assignment for single-extruder projects (NEW)

No legacy behaviour to port: legacy's Robox profile vocabulary (`fillNozzle`/`perimeterNozzle`/
etc.) has no Cura counterpart in `rbxslicer-printprofile`'s bundled profiles, so Cura's own
per-feature extruder settings (`infill_extruder_nr`, `wall_0_extruder_nr`, `wall_x_extruder_nr`,
`support_extruder_nr`, …) were left at their distilled-schema defaults — all `1`. Real-engine
testing showed the consequence directly: a project whose only mesh is assigned to extruder `0`
still triggered an unrequested `T0`→`T1` tool change (since walls/infill defaulted to extruder 1),
and the resulting nozzle-switch prime/wipe move landed outside the bed — a second, independent
cause of the same `GCodeParseException: Y value outside bed` symptom W-09 was originally blamed
for. Fixed: `CuraSettingsAssembler.forceSingleExtruderIfUnambiguous` forces every schema setting of
type `extruder`/`optional_extruder` whose id ends `_extruder_nr` to the project's single in-use
extruder, whenever every leaf model shares one — a real, general correctness fix (any single-
extruder project would otherwise risk a spurious tool change), not a test-only workaround; left
alone when more than one extruder is genuinely in use, since no single value would be correct.
**Pinned by:** `SliceWorkflowIT` (real engine; the captured gcode contains zero `T0`/`T1` lines and
a tight bounding box matching the input geometry once this fix landed, versus a corner-overflowing
box and unwanted tool change before it).

### W-14 — `machine_gcode_flavor` (FIXED — wrong E unit)

No `machine_gcode_flavor` was emitted anywhere, so the distilled schema's own default
(`"RepRap (Marlin/Sprinter)"`) applied and CuraEngine wrote E/D in linear filament mm. Legacy
forced volumetric output (`openautomaker-test-environment/.../Cura5/fdmprinter.def.json:375`
setting `default_value: "RepRap (Volumetric)"`, backed by the `filamentDiameterToYieldVolumetricExtrusion`
trick in `AbstractSlicerConfigWriter.java:113`) — and everything downstream of CuraEngine still
assumes volumetric: Robox firmware (`Robox-Firmware/src/position.c:198-202`, dividing the E/D word
by the filament cross-section) and `rbxslicer-postprocessor`'s `TimeAndVolumeCalc`
(`time/TimeAndVolumeCalc.java:69,433-434`, same division) both read E/D as mm³. Left unfixed, a
real slice under-extruded by roughly the filament's cross-sectional area (~2.4× for 1.75mm
filament) — invisible in the golden pipeline tests because those fixtures are captured *legacy*
gcode fed straight into the postprocessor, never through settings assembly. Fixed:
`MachineSettings.global` now sets `machine_gcode_flavor` to `"RepRap (Volumetric)"` — the exact
Cura option id, confirmed against `rbxslicer-curaengine`'s vendored source
(`Settings.cpp:393-394` → `EGCodeFlavor::MARLIN_VOLUMATRIC`). **Pinned by:**
`CuraSettingsAssemblerTest.gcodeFlavorIsVolumetricToMatchRoboxFirmwareAndThePostprocessor`; only a
real-engine slice (`SliceWorkflowIT`) can actually prove the E magnitude changed.

### W-15 — `filamentMultiplier`/`feedRateMultiplier` (FIXED — was inert / absent)

Legacy never fed either material calibration scalar into a slice: `HardwarePrinter.printProject`
(`openautomaker-base/.../printerControl/model/HardwarePrinter.java:1860-1877`) pushed both to
printer firmware over USB at print start instead (`SET_E/D_FILAMENT_INFO`,
`SET_E/D_FEED_RATE_MULTIPLIER`), applied by firmware at gcode-parse time
(`Robox-Firmware/src/position.c:202,233`). This module's first draft carried `filamentMultiplier`
into `material_flow` (`MaterialSettingsOverlay.perExtruder`) but that setting is never actually read
by CuraEngine — confirmed against the vendored source, every `get<Ratio>("*flow*")` call site reads
one of the per-feature leaves (`wall_0_material_flow`, `infill_material_flow`, …) instead, all left
at their schema default of 100. `feedRateMultiplier` had no consumer anywhere in the slice path.

Fixed: `MaterialSettingsOverlay.applyMaterialScalars` multiplies `filamentMultiplier` into every
flow leaf CuraEngine actually reads (excluding the `*_layer_0` relatives, which multiply the base
leaf rather than standing alone — scaling both would square the multiplier on layer 0), and
`feedRateMultiplier` into every print-speed leaf covering moves that carry both XYZ and extrusion —
the same condition Robox firmware's own scalar applies under (`position.c:231-233`). Travel,
retraction, wipe, tool-change speeds and every `jerk_*`/`machine_max_feedrate_*` are left untouched,
matching firmware. **CHANGED, not KEPT**, for the speed scaling specifically: applying it pre-slice
(in Cura) rather than post-hoc (in firmware) also feeds Cura's own minimum-layer-time and
acceleration models the true speed, which legacy's firmware-side application never did — a
deliberate, arguably more correct divergence.

Baking these into the gcode means whatever streams a job must first neutralise firmware's own
reel-loaded scalars back to `1.0` — see `rbxslicer-printer`'s `FilamentScalarNeutraliser` — or the
multiplier applies twice. No print-submission path exists yet in this reactor to call it from; this
is a documented contract for the future one, not something wired in automatically. **Pinned by:**
`MaterialSettingsOverlayTest` (unity no-op, flow-leaf scaling, layer-0/travel/jerk exclusion,
override-vs-default resolution order), `CuraSettingsAssemblerTest.perExtruderCalibrationScalarsAreIndependentPerExtruder`.

### W-16 — Formula-derived Cura settings (FIXED — `infill_line_distance`, `wall_line_width_0`/`_x`)

**Legacy:** `slicermapping.dat` mapped `infill_line_distance` from `fillDensity_normalised` and
`fillExtrusionWidth_mm` (`:?0->-1:[…:*100`), and `wall_line_width`/`_0`/`_x` from the perimeter
widths — so the density and line widths a profile set reached the engine.

**Gap:** `.rbxprintprofile` stores Cura's own ids and `slicermapping.dat`'s DSL was not carried
forward, so nothing computed the formula-driven settings CuraEngine actually reads. They stayed at
their distilled-schema literal default (`infill_line_distance` 2, `wall_line_width_0`/`_x` 0.4)
for every profile — surfaced when the Prepare view's infill/line-width overrides turned out to have
no effect on the engine request.

**Fix:** `DerivedProfileSettings` computes them from the merged global settings (Cura's own
`infill_line_distance` formula; the wall widths follow `wall_line_width`), leaving any key the
profile sets itself untouched. **Baseline slices change** — see `SLICE_WORKFLOW.md`'s "Formula-derived
settings". **Pinned by:** `DerivedProfileSettingsTest`,
`CuraSettingsAssemblerTest.profileDensityAndWallWidthReachTheEngineSettingsItActuallyReads`.

## Module status: complete for its stated scope

Per the approved plan's milestones (M1-M5): mesh/geometry, settings assembly, engine drive,
post-process + write-back, and a real-engine integration test are all in place with passing tests.
Deliberately out of scope, not gaps: a print-job spool directory (legacy's `PrintEngine`/
`PrintJobUtils` 16-digit-UUID-and-copy dance) and transfer-to-printer (`TransferGCodeToPrinterTask`)
— the plan's "End boundary" decision stops at gcode + statistics written into the `.rbxproj`.
