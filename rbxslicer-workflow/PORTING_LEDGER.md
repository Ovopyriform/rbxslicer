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

### W-01 — PLA cooling hack (CHANGED: replaced by material-owned cooling)

Legacy (`GCodeGeneratorTask.java:186-203`): either loaded reel being PLA forces
`enableCooling=true`, `minFanSpeed_percent=100`, `maxFanSpeed_percent=100`. It was the only place
the fan knew anything about the material; every other plastic got the head profile's one blanket
value (min 60 / max 100 / bridge 100).

Now the fan is material data. `rbxslicer-material`'s `MaterialType#getDefaultCooling` carries a
default per family (PLA is 100/100, the same as the hack), an `.rbxmaterial` may override any of the
five fields, and `MaterialSettingsOverlay.applyCooling` writes `cool_fan_enabled`,
`cool_fan_speed_min`/`_max` and `cool_fan_full_layer` into **that extruder's** settings, so on a
dual-material print CuraEngine switches fan speed per extruder itself. `bridge_fan_speed` is global
in Cura, so `applyBridgeFanSpeed` sets one value: the highest among the loaded reels.

**Precedence, lowest to highest:** schema default, `MaterialType` default, the material's override,
then an explicit profile value (a quality delta, a user/project profile, or a project's
`settingOverrides`). The overlay is handed the profile's own maps (`CuraConfig#global()`/
`#perExtruder()`) to decide "did the profile set it", because the assembled global map already holds
every schema default. Bundled base profiles no longer carry these keys (`rbxslicer-printprofile`'s
`PORTING_LEDGER.md`), so a value present there is always a deliberate choice.

**Differences from legacy:** (1) PLA is no longer forced — a profile or project override of the fan now
beats it, where legacy's hack beat everything; (2) a PLA reel no longer drags a second, non-PLA
extruder's *regular* fan to 100 — each extruder uses its own material's — but the bridge fan still
follows "highest wins", which is the same direction as the hack; (3) every non-PLA material gets less
fan than before, and the first layers ramp up to full fan rather than starting at it. An extruder with
no reel loaded gets no cooling keys from the overlay and so keeps the schema defaults.
**Pinned by:** `MaterialSettingsOverlayTest.coolingFollowsTheMaterialsTypeDefault`,
`.aMaterialsOwnCoolingOverrideBeatsItsTypeDefault`, `.anExplicitProfileValueBeatsTheMaterial`,
`.bridgeFanSpeedIsTheHighestAmongTheLoadedReels`, `.bridgeFanSpeedUsesTheOnlyLoadedReel`,
`.bridgeFanSpeedIsLeftAloneWhenTheProfileSetsItOrNoReelIsLoaded`;
`CuraSettingsAssemblerTest.partCoolingFollowsEachExtrudersMaterialNotTheHeadProfile`,
`.anExplicitProfileFanValueBeatsTheMaterialEndToEnd`.

### W-02 — ABS raft hack, draft quality (KEPT)

Legacy (`GCodeGeneratorTask.java:205-211`): ABS on either reel + `DRAFT` quality sets
`raftBaseLinewidth_mm=1.250`, `raftAirGapLayer0_mm=0.285`, `interfaceLayers=1`. First two mapped
via `RoboxKeyMapping` (`raft_base_line_width`, `raft_airgap`); `interfaceLayers` has no
`RoboxKeyMapping` entry (absent from that table and from `rbxslicer-printprofile`'s
`PORTING_LEDGER.md`'s orphaned-key list) — mapped here to `raft_interface_layers` by inspecting
the real Cura settings schema directly (`cura-settings.json`), the closest and only plausible
match. **Pinned by:** `MaterialSettingsOverlayTest.absOnDraftQualityOverridesRaftSettings`.

### W-03 — ABS raft hack, draft quality: copy-paste bug (FIXED)

Legacy (`GCodeGeneratorTask.java:206-207`): the `DRAFT`-quality branch's boolean condition guards
extruder 1 with `effectiveFilamentsProperty().get(1) != null` but then reads
`effectiveFilamentsProperty().get(0).getMaterial()` — the first extruder's material again — in the
second disjunct (line 207). ABS loaded only on extruder 1 therefore never triggers the draft raft
tweaks in legacy. (The `NORMAL` branch at :214-215 reads `get(1)` correctly.) An unintended
copy-paste slip with no behavioural value worth preserving (unlike the bug-compatible quirks
`rbxslicer-postprocessor`'s ledger pins against real golden output). Fixed here: both extruders are
checked correctly for both qualities. *(An earlier version of this row, and
`MaterialSettingsOverlay.applyAbsRaftHack`'s javadoc, placed the bug in the `NORMAL` branch; the
behaviour implemented was always the correct one.)* **Pinned by:**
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
the other two would be a no-op. (Camera control points are live but are *not* enabled here — W-29.) Not enabled here, for clarity (a feature flag that does nothing
would be misleading in a fresh implementation, unlike carrying it forward silently in an already-
ported module). **Pinned by:** `PostProcessorFactoryTest.enablesTheValveFeaturesButNotCameraControlPointsForANonStylusHead`.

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

### W-12 — `mesh_position_x`/`y` (FIXED — dropping it was a mistake; restored)

Legacy's `Cura4PlusConfigConvertor` sets `mesh_position_x/y = -(machine_width/2), -(machine_depth/2)`
(`openautomaker-base/.../slicer/Cura4PlusConfigConvertor.java:68-155`). This module first copied it,
then **dropped it** on the evidence of one real-engine slice: a cube placed at the bed corner came
out "reasonably centered-ish, comfortably inside" the bed, which was read as proof the offset was
unnecessary (and explained away as legacy pre-centring its STLs).

**That reading was wrong.** CuraEngine's `MeshGroup::finalize()` translates every mesh by
`(machine_width/2, machine_depth/2)` whenever `machine_center_is_zero` is false — it assumes meshes
arrive centred on the bed, not in this reactor's front-left-corner frame
(`rbxslicer-parent/COORDINATES.md`). The corner cube only looked sane because a 20 mm cube at
`[0,20]` happens to be pushed to roughly mid-bed. Measured against the real engine once placement was
varied (cube spanning `[x,x+20] x [y,y+20]`, Cura's own `;MINX…` header):

| Placed at | Printed at | Result |
|---|---|---|
| `[95,115] x [65,85]` (bed centre — the Prepare view's default) | ≈ `[182,206] x [132,156]` | **post-processor throws** `Y value outside bed: 155.115` |
| `[5,25] x [5,25]` (front-left) | ≈ `[92,120] x [72,100]` | "succeeds" — printed mid-bed, nowhere near where placed |
| `[185,205] x [125,145]` | ≈ `[276,296] x [196,216]` | **throws** `X value outside bed: 295.125` |

So the Prepare view's model placement did not control where anything printed, and a model centred
the way the UI centres it could not be sliced at all. (The shift was `+(91,71)` rather than
`+(105,75)` because of a second defect — nozzle offsets, W-18.)

**Fix:** `MachineSettings.global` sets `mesh_position_x/y = -width/2, -depth/2`, cancelling the
engine's shift exactly, as legacy did. **Pinned by:**
`CuraSettingsAssemblerTest.meshPositionCancelsCuraEnginesBedCentreShift` and, the test that would
have caught it, `SliceWorkflowIT.aModelPrintsWhereItWasPlaced` (three placements, real engine,
asserts Cura's reported bounding box is centred on the cube).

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
multiplier applies twice. `rbxslicer-printer`'s `PrinterSubsystem#startPrintJob` now calls it before
every print job (USB and Root), pinned by `PrintJobTest`; any other sender must do the same, as
nothing enforces it. **Pinned by:**
`MaterialSettingsOverlayTest` (unity no-op, flow-leaf scaling, layer-0/travel/jerk exclusion,
override-vs-default resolution order), `CuraSettingsAssemblerTest.perExtruderCalibrationScalarsAreIndependentPerExtruder`.

### W-16 — Formula-derived Cura settings (FIXED, with deliberate changes — `infill_line_distance`, `wall_line_width_0`/`_x`)

**Legacy:** `slicermapping.dat` mapped `infill_line_distance` from `fillDensity_normalised` and
`fillExtrusionWidth_mm` (`:?0->-1:[…:*100`), and `wall_line_width`/`_0`/`_x` from the perimeter
widths — so the density and line widths a profile set reached the engine.

**Gap:** `.rbxprintprofile` stores Cura's own ids and `slicermapping.dat`'s DSL was not carried
forward, so nothing computed the formula-driven settings CuraEngine actually reads. They stayed at
their distilled-schema literal default (`infill_line_distance` 2, `wall_line_width_0`/`_x` 0.4)
for every profile — surfaced when the Prepare view's infill/line-width overrides turned out to have
no effect on the engine request.

**Not a faithful port, on purpose.** Legacy never actually derived `wall_line_width_0`/`_x` from
the profile: no bundled profile sets the outer/inner perimeter widths, so legacy sent the UI default
`0.4` for both whatever `wall_line_width` was. Following `wall_line_width` is a change. Likewise the
pattern multiplier in `infill_line_distance` (×2 grid, ×3 cubic…) is Cura's own formula and legacy's
mapping lacked it, and at 0% density this yields `0` where legacy yielded `-1`. The bundled
profiles all use `lines`, so today's output matches legacy except for the wall widths.

**Fix:** `DerivedProfileSettings` computes them from the merged global settings (Cura's own
`infill_line_distance` formula; the wall widths follow `wall_line_width`), leaving any key the
profile sets itself untouched. **Baseline slices change** — see `SLICE_WORKFLOW.md`'s "Formula-derived
settings". **Pinned by:** `DerivedProfileSettingsTest`,
`CuraSettingsAssemblerTest.profileDensityAndWallWidthReachTheEngineSettingsItActuallyReads`.

### W-17 — Robox machine defaults (FIXED — CuraEngine's own defaults corrupt a Robox print)

**Legacy:** `CuraDefaultSettingsEditor` loaded Robox's own fork of `Cura5/fdmprinter.def.json`
(`openautomaker-test-environment/.../print-profiles/Cura5/fdmprinter.def.json`) rather than
upstream's, and that fork changed a set of machine-level defaults.

**Gap:** this module's settings floor is the distilled *upstream* schema (`cura-settings.json`),
so none of those changes reached the engine. Confirmed against a real CuraEngine slice, not just by
reading defaults: absolute extrusion (a running E total, where firmware and the post-processor read
per-move amounts), Cura's own `G28`/`G1 Z15`/prime start block and park/`M84` end block running
around the Robox `before_print`/`after_print` macros, and `M109 S245` heat-and-waits.
`SliceWorkflowIT` passed throughout because it asserted only that *some* gcode came back.

**Fix:** a `curaSettings` block on the `.rbxprinter` hardware definition (new optional field,
`rbxslicer-printer/RBXPRINTER_FORMAT.md` "Cura settings"), applied by `CuraSettingsAssembler`
over the schema defaults and under the print profile. Each key was reviewed individually against
legacy: `relative_extrusion`, empty start/end gcode, the four temperature prepend/wait/enabled
flags, `machine_max_feedrate_x/y/z`, the four `meshfix_*` resolutions, `speed_z_hop`. The finer
legacy `meshfix_*` values are kept deliberately; a later iteration may coarsen them per print
profile (the layering allows it).

Related schema bug found on the way: `CuraSchemaDistiller` narrowed integer defaults to 32 bits,
turning upstream's `299792458000` into `-855252720` for `machine_max_feedrate_x/y/z/e` (and
`gantry_height`). Fixed in the distiller and the committed `cura-settings.json` regenerated; a
negative max feedrate was reaching the engine verbatim.

**Pinned by:** `CuraSettingsAssemblerTest.bundledPrinterDefinitionOverridesCuraMachineDefaultsThatWouldCorruptARoboxPrint`,
`.printProfileOverridesThePrinterDefinitionsCuraSettings`,
`.everyCuraSettingInTheBundledPrinterDefinitionsIsKnownToTheSchema`; `RbxPrinterJsonTest`;
`CuraSchemaDistillerTest.integerDefaultsBeyond32BitsAreKeptNotWrapped`. `SliceWorkflowIT` now
asserts on CuraEngine's *raw* output (no `G28`/`M109`/`M190`/`G1 Z15`, relative-extrusion mode, no
running-total E word) and was confirmed to fail with the block removed.

### W-18 — Nozzle offsets are not sent to CuraEngine (FIXED)

`MachineSettings.perExtruder` sent `machine_nozzle_offset_x/y` from the head definition
(`RBX01-SM` nozzle 0: `14`/`4`). CuraEngine bakes those into every coordinate it writes, so that
nozzle's output sat 14 mm left and 4 mm in front of where the model was placed. Legacy's converter
never mentions nozzle offsets: Robox applies its calibrated per-head offsets in firmware, and
`rbxslicer-postprocessor` has no offset logic, so baking them into the gcode would apply them twice.
Found alongside W-12 — it is the `91`-not-`105` in that row's table. No longer sent (the schema's `0`
applies). **Pinned by:** `CuraSettingsAssemblerTest.nozzleOffsetsAreNotSentToCuraEngine` and
`SliceWorkflowIT.aModelPrintsWhereItWasPlaced`.

### W-19 — Valveless heads could not be sliced (FIXED)

`RBXDV-S1`/`S3` (single-nozzle, `valves: NOT_FITTED`) store `roboxSettings.ejectionVolume` and
`partialBMinimum` as a bare number rather than a per-nozzle list. `ProfileValidator` documented that
shape as valid (`checkNozzleIndexRange`) yet rejected it in `checkNumberList`, and
`PostProcessorSettingsAdapter.requireNumberList` rejected it too — so *every* slice for those two heads
failed in PREPARE with `ejectionVolume is missing or empty`. Nothing noticed: no test sliced them (the
validator test that appeared to cover scalars passed either way, since the list error also made the
result invalid). Both now treat a bare number as a one-nozzle list, and a scalar/list nozzle-count
disagreement is still an error. Confirmed on the real engine that the valveless post-processing path
works end to end (`RBXDV-S3`: every unretract is rewritten to exactly the profile's `ejectionVolume`).
**Pinned by:** `ProfileValidatorTest.aBareScalarEjectionVolumeIsValidForASingleNozzleHead`,
`.aScalarAndAListDisagreeingOnNozzleCountIsRejected`, `.everyBundledProfileValidates`;
`PostProcessorSettingsAdapterTest.buildsASingleNozzleSettingsFromTheBundledUnvalvedHeads`;
`SliceWorkflowIT.everyBundledHeadSlicesAtNormalQuality`.

### W-20 — `SliceWorkflow.run` now really never throws (FIXED)

The post processor reports bad input — notably gcode that leaves the bed — by throwing a
`RuntimeException`, which `run()` did not catch, contradicting its documented contract that every
failure becomes a `SliceOutcome`. Any `RuntimeException` is now a `FAILED` outcome in the phase it
occurred in, carrying the root cause's message (e.g. `Layer 0, line 39: Y value outside bed: 155.115`).
**Pinned by:** `SliceWorkflowTest.gcodeThatLeavesTheBedIsAFailedPostprocessOutcomeNotAThrownException`.

### W-21 — `material_diameter` is the reel's real diameter (CHANGED — confirmed harmless)

Legacy told Cura the filament was `1.128` mm (a 1 mm² cross-section — the "volumetric trick",
`AbstractSlicerConfigWriter.java:112`); this module sends the reel's real `1.75`. With volumetric E
that changes only how Cura converts *millimetre* quantities to volume — chiefly retraction: the
default `retraction_amount` of 6.5 mm becomes 15.6 mm³ instead of legacy's 6.5 mm³. Measured on the real
engine across `RBX01-SM`, `RBXDV-S1` and `RBXDV-S3`: **the post-processed gcode is byte-identical
regardless of diameter** (apart from timestamps and `TIME_ELAPSED` noise). The post processor uses
Cura's retracts only as markers — on valved heads each is deleted and replaced by a nozzle close, on
valveless heads each is rewritten to exactly `±ejectionVolume`. Not pinned by a test (the invariant
lives in `rbxslicer-postprocessor`'s golden rungs); recorded so it is not re-investigated.

### W-22 — `machine_extruder_count` follows the head's nozzle count (CHANGED — confirmed harmless)

Legacy ended up with `1` on the two-nozzle single-material heads (`RBX01-SM`/`S2`) because the profile's
value overwrote the head's; this module applies the nozzle count after the profile, giving `2`.
Slicing `RBX01-SM` and `RBXDV-S1` both ways on the real engine produced identical gcode apart from one
header comment. Left as is.

### W-23 — ABS raft hack is keyed on the profile id (KEPT — legacy parity)

`applyAbsRaftHack` fires only for profiles whose id is `draft`/`normal`. An early read flagged this as a
gap for user profiles "derived from" those, but a profile has no parent/quality link (it is
id/name/head/settings only), and legacy gated the hack on the UI's quality enum, which a custom profile
never matched either. The hack also runs after project overrides, but no override key it touches is
user-editable. No change.

### W-24 — Support-gap and support-interface formulas (DEFERRED — unreachable)

Legacy computed `support_z_distance`/`support_top_distance`/`support_bottom_distance` (layer count ×
layer height, or 0 with the gap off) and the support interface height/pattern/line-distance family from
profile inputs. Every bundled profile has `supportGapEnabled: false` (already zeroed by
`CuraConfigEmitter`), nothing sets `support_interface_enable` (schema default `false`), and the Prepare
view exposes neither — so there is no input that reaches them. Same reasoning as `rbxslicer-printprofile`'s
"Deferred" section: build them when a profile or UI control actually reaches them.

### W-25 — Slice-time validation (NEW — replaces part of legacy `modelIsSuitable`)

Legacy refused to slice when any model was off the bed or too tall for the head
(`GCodeGeneratorManager.modelIsSuitable`). This module had no equivalent: an off-bed model was found
only after a full slice, when the post processor threw on out-of-bounds gcode (W-20), and a model whose
file could not be parsed was dropped from the print with only a log warning
(`ProjectMeshLoader`'s "skip what can't load"). `SliceValidator` now runs in PREPARE, after the request
is assembled and before CuraEngine is invoked, and fails with one message per issue:

- a leaf model whose geometry did not load ("could not be read, so it would be missing from the print");
- a placed mesh whose bounding box leaves `[0,width] x [0,depth] x [0,height - head.zReductionMm]`, naming
  the offending axes and the limits (0.05 mm slack — the UI clamps flush to a wall).

**Deliberately not checked** (legacy allowed these when slicing and blocked only *printing*, which belongs
to the not-yet-built print path): no reel loaded for a used extruder (a virtual printer legitimately has
empty reels, and legacy sliced for a preview with "no filament"), and a filled material on a head that
is not hardened (the virtual reel picker already enforces it, and the backend refuses a violating write).
**Raft and spiral allowance:** the height limit also reserves what the print adds above the model — for
`adhesion_type=raft`, `raft_base_thickness` + interface layers x thickness + surface layers x thickness +
`raft_airgap`; for `magic_spiralize`, one `layer_height`. Read from the settings actually sent to the engine,
so the ABS raft hack's changed air gap counts. **CHANGED from legacy:** `modelIsSuitable` computed the raft sum
with hard-coded 0.28/0.27 layer thicknesses and a flat 0.5 mm for spiral (with a TODO to derive it); measured
against the real engine, the raft lifts the top by that sum to within a layer of rounding, and a spiral ends
at most a layer above the model. `SliceWorkflowIT.aRaftLiftsThePrintByTheValidatorsAllowance` pins the raft
claim. The Prepare view uses the same limit: `rbxslicer-ui`'s `PrinterJson#buildVolume`
(print volume less the fitted head's `zReductionMm`) drives its volume box, clamp and out-of-bounds tint, so a
model can't be placed above what this check allows on `RBXDV-S1`/`S3` (4 mm).
**Pinned by:** `SliceValidatorTest` (5), `SliceWorkflowTest.aModelPlacedOffTheBedFailsPrepareBeforeTheEngineRuns`,
`.aModelWhoseFileCannotBeReadFailsPrepareInsteadOfBeingLeftOut`, `.aRaftReservesHeightSoATallModelFailsPrepareOnlyWithTheRaft`, `SliceWorkflowIT.aRaftLiftsThePrintByTheValidatorsAllowance`.

### W-26 — Multi-material slicing on a dual-material head (FIXED — everything sliced in one material)

Two defects stacked, both invisible to the single-model tests. (1) The bundled `RBX01-DM` profile names
one fixed Robox nozzle (`1`) for walls/skin/roofing/infill, which `rbxslicer-postprocessor` reads for a
task-based head; sent to CuraEngine unchanged it pins *every* mesh's model features to extruder train 1,
so a two-material project produced a single tool and no tool change. Fixed:
`CuraSettingsAssembler.followMeshExtruderOnDualMaterialHead` sends `-1` ("use the mesh's `extruder_nr`",
`Settings::get<ExtruderTrain&>`) for those keys on a `DUAL_MATERIAL_HEAD`; support/adhesion keep the
profile's nozzle. (2) A mesh's `extruder_nr` was the raw model extruder (0 = E, 1 = D) but a nozzle index is
the Cura train *and* the `T` number the post-processor passes through on a DM head, and `RBX01-DM`'s
nozzle 0 is D — so E-assigned models printed on the D nozzle (legacy swapped them in `SlicerTask`:
`extruderNo = extruder > 0 ? 0 : 1`). Fixed: `PrintContext.nozzleIndexForExtruder` (shared with
`PostProcessorFactory`) maps extruder -> nozzle index, falling back to `0` on a head with no nozzle for it
(a single-nozzle head otherwise got `extruder_nr=1` against one train); `forceSingleExtruderIfUnambiguous`
uses it too.
**Pinned by:** `SliceWorkflowIT.dualMaterialHeadPrintsEachModelOnItsOwnNozzle` (real engine: E mesh under
`T1`, D mesh under `T0`), `CuraSettingsAssemblerTest.dualMaterialHeadSlicesEachModelOnItsExtrudersNozzleAndLetsFeaturesFollowTheMesh`,
`.dualMaterialHeadWithOneExtruderInUsePinsEveryFeatureToItsNozzle`,
`.singleNozzleHeadSlicesAModelAssignedToTheAbsentExtruderOnTheOnlyTrain`.

### W-27 — Ironing needs no post-processor support (KEPT — confirmed on the real engine)

The Prepare view's Ironing toggle sends `ironing_enabled`. CuraEngine writes ironing as ordinary
`;TYPE:SKIN` inside the top layer, so `rbxslicer-postprocessor` handles it with its existing close/open
rules and no code of its own; the behaviour on valved heads (one run, closing ramp lands on the ironing
tail) is written up in `rbxslicer-postprocessor/GCODE_POSTPROCESSING.md` §6 "Ironing on valved heads".
No legacy counterpart: the legacy UI never exposed ironing.
**Pinned by:** `SliceWorkflowIT.ironingOnAValvedHeadExtendsTheTopLayersRunAndClosesOverItsTail`,
`.ironingSlicesOnEveryBundledHead`. **Unverified:** how the output prints on a machine.

### W-28 — Valve-less heads were post-processed as if valved (FIXED)

Found while writing W-27's ironing test: `RBXDV-S1`/`S3` (`valves: NOT_FITTED`) came out with
`G1 B1 F150 E24.6` opens and ~1800 `B`-ramped moves. `PostProcessorFactory.buildFeatureSet` enabled
`REMOVE_ALL_UNRETRACTS` and `OPEN_AND_CLOSE_NOZZLES` for every non-stylus head and nothing in
`rbxslicer-workflow` or `rbxslicer-postprocessor` read `RbxPrintHead#getValves()`, whereas the legacy
`PostProcessor` force-disabled both when `valves == NOT_FITTED` (`GCODE_POSTPROCESSING.md` §6 "Valved vs
valve-less heads"). The port's golden rung A had always exercised the right feature set by hand, so it
never noticed, and W-19's "confirmed end to end" note was wrong about the output (it had only checked that
slicing succeeded). Fixed: `buildFeatureSet` now disables both features for a `NOT_FITTED` head, so Cura's
retracts/unretracts are kept and rewritten to `±ejectionVolume`. Whether the old `B` words were harmful on
the machine was never established; they are simply no longer emitted.
**Pinned by:** `PostProcessorFactoryTest.valvelessHeadsKeepRetractsInsteadOfOpeningAndClosingNozzles`,
`SliceWorkflowIT.aValvelessHeadPrintsWithPlainRetractsAndNoValveWords` (real engine, both bundled
valve-less heads: no `B` word in the print, one retract/unretract pair of equal and opposite volume).
`PostProcessorFactoryTest.suppressesNozzleOpenCloseForStylusHeads` now builds its synthetic stylus head
with valves fitted so it still isolates the stylus gate (a valve-less stylus head loses both features).

### W-29 — Camera control points were enabled for every print (FIXED)

Found while checking why a real-engine spiral print closed and re-opened the valve at the end of every
layer. `PostProcessorFactory.buildFeatureSet` enabled `INSERT_CAMERA_CONTROL_POINTS` unconditionally;
legacy enabled it only when the user had turned the camera on (`PostProcessorTask.java:109`,
`printableMeshes.isCameraEnabled()`), and `rbxslicer-workflow` has no camera support at all
(`SliceWorkflow` always passes `NO_CAMERA_TRIGGER`). The flag had two effects on every print:

- **A camera pause at every layer change.** `CameraTriggerInserter` emits its selfie pause (`M1 C`) and a
  return move whatever the `CameraTriggerInfo` says — `NO_CAMERA_TRIGGER` only suppresses the bed move and
  the head lights. `W-05`'s "only the live features" reasoning had listed the flag as live, but live only
  *given a camera*.
- **A valve close at the end of every layer.** `ToolchangeManager.insertCameraTriggersAndCloses`'s second
  half runs `closeAtEndOfToolSelectIfNecessary` whether or not a trigger was inserted. A normal layer ends in
  a retract, so the valve is already closed and it does nothing; a spiralised wall has no retracts, so it
  closed the valve at each of ~100 layer ends and the next layer re-opened it (~100 close/open pairs on a
  20 mm vase-mode cube, where the wall wants one open and one close).

Fixed: the flag is no longer enabled. Golden fixtures never saw this (camera is off in all of
`rbxslicer-postprocessor`'s rungs). **Open:** camera support, when it is built, must enable the flag only
when a camera is in use, and — per the owner — will use a different strategy for spiral prints, so the
layer-end close must not simply be switched back on for them.
**Pinned by:** `PostProcessorFactoryTest.enablesTheValveFeaturesButNotCameraControlPointsForANonStylusHead`,
`.valvelessHeadsKeepRetractsInsteadOfOpeningAndClosingNozzles`, `SliceWorkflowIT.aPrintCarriesNoCameraPauses`,
`.aSpiralisedWallRunsOnOneValveOpen` (real engine; both fail with the flag restored).
**Unverified:** how the spiral prints on a machine, and what the firmware does with `M1 C` when no camera
is attached.

### W-26 — Children of the parents a profile sets (FIXED, with deliberate changes — `DerivedProfileSettings`)

**Legacy:** `slicermapping.dat` sent the engine each of these from its own profile key —
`speed_support_infill`/`speed_support_roof`/`_bottom` from `supportSpeed_mm_per_s`/`interfaceSpeed_mm_per_s`,
`support_roof_pattern`/`support_bottom_pattern` from `support_interface_pattern`,
`top_skin_preshrink`/`bottom_skin_preshrink`, `support_top_distance`/`support_bottom_distance`.

**Gap:** the migration kept the parent (`speed_support`, `support_interface_pattern`, `skin_preshrink`,
`expand_skins_expand_distance`, `speed_wall_0`/`_x`, `speed_topbottom`, …) but not the fan-out, and Cura
hands a parent's value to its children by formula, which the distilled schema drops. The children therefore
sat at their schema defaults: support infill printed at 60 mm/s whatever `speed_support` said (35), support
roof/floor used `concentric` instead of the profiles' `grid`, and top skin kept Cura's 1 mm pre-shrink and
expansion instead of the profiles' 0 / 2.8 mm. `speed_wall_0`/`_x`'s roofing and flooring variants
(`speed_wall_0_roofing`, …), `speed_flooring` and `speed_travel_layer_0` likewise ignored their source.

**Fix:** `DerivedProfileSettings` copies or scales the parent into the child unless the resolved profile
sets the child itself — the whole `speed_print` tree (`speed_wall`/`speed_topbottom` = half, `speed_layer_0`
= ×30/60, the `_x` ×2, `speed_support_interface` ÷1.5, ironing and raft speeds, `speed_travel` = the print
speed while spiralizing), plus `speed_travel_layer_0` and `support_bottom_distance`, which are formulas
rather than copies. A parent the profile sets stops the chain from above and feeds its own children, and an
override of a parent (e.g. the Advanced dialog's `speed_wall_0`) carries to its children because overrides
are merged into the profile first. `bridge_wall_speed`/`bridge_skin_speed` (they depend on the per-extruder
`cool_min_speed`) and the jerk family are not derived. **Baseline slices change:** support infill speed, support
interface pattern and top skin expansion now follow the profiles. Only the formulas the bundled profiles
feed are implemented (see W-24 for the support-gap ones that stay deferred). **Pinned by:**
`DerivedProfileSettingsTest` (copies, the whole speed tree from the print speed alone, an explicit parent
stopping the chain, spiral travel speed, profile-wins, parent absent, plate-only support, zero print speed,
every written key a real Cura setting, no bundled profile's own speed overwritten), `CuraSettingsAssemblerTest.parentSettingsOfTheBundledProfileReachTheChildrenTheEngineReads`.

## Module status: complete for its stated scope

Per the approved plan's milestones (M1-M5): mesh/geometry, settings assembly, engine drive,
post-process + write-back, and a real-engine integration test are all in place with passing tests.
Deliberately out of scope, not gaps: a print-job spool directory (legacy's `PrintEngine`/
`PrintJobUtils` 16-digit-UUID-and-copy dance) and transfer-to-printer (`TransferGCodeToPrinterTask`)
— the plan's "End boundary" decision stops at gcode + statistics written into the `.rbxproj`.
