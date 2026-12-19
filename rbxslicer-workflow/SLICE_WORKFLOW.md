# Slice Workflow — Behavioural Spec

Ported from the legacy `GCodeGeneratorTask`/`SlicerTask`/`PostProcessorTask` chain
(`openautomaker-base/.../services/gcodegenerator/`, `.../slicer/`, `.../postProcessor/`). See
`PORTING_LEDGER.md` for the per-behaviour fidelity record; this document is the shape of the
pipeline itself.

## The four phases

`SliceWorkflow.run(SliceJob, BooleanSupplier isCancelled, DoubleConsumer progress)` never throws —
every failure becomes a `SliceOutcome.failed(phase, message)` instead. Progress is weighted
PREPARE 0-10%, SLICE 10-60%, POSTPROCESS 60-95%, WRITE 95-100% (`PORTING_LEDGER.md` W-08).

### 1. PREPARE

1. `ProjectProfileCatalog.resolveSelected` resolves `project.getSelectedProfile()` against the
   profile library — base + quality delta (or a project-local delta) + the project's
   `settingOverrides` (the Prepare view's per-setting edits; see `rbxslicer-project`'s
   `RBXPROJ_FORMAT.md`).
2. `ProfileValidator.validate` on the resolved profile — a required-key failure aborts here, before
   anything is written.
3. `RbxprojWriter.write(project, rbxprojPath)` — persists the project's *current* state
   (metadata/placements/profiles/models) unconditionally. This has to happen before staleness can
   even be checked: `GeometryHasher.hash` needs the raw `PlacementsData`/`ModelsManifest` the
   writer stores, not a reconstruction from the in-memory `IProject` tree (a reconstruction that
   drifts from what the writer actually wrote would produce a permanent false "stale" —
   `ProjectArchiveFacts`'s javadoc). This `write` call never touches `gcode/` — only
   `updateGcode` (phase 4) does — so a previously cached slice survives it untouched.
4. `IProjectReader.readGeometryHash` reads the just-written archive; `GcodeSettingsBuilder.build`
   assembles the full candidate `GcodeSettingsData` snapshot (printer/head/profile ids, a
   `ProfileDigest` of the resolved profile — so an edited profile or changed override is stale even
   with the same profile id — geometry hash, per-extruder material provenance, engine version,
   safety-features flag).
5. `StalenessCheck.isStale` compares the candidate against whatever `gcode/settings.json` already
   says (if anything). Not stale and not `SliceJob.force()` → return `SliceOutcome.notStale`
   immediately; the engine is never invoked.
6. `CuraSettingsAssembler.assemble` builds the full `SliceRequest` — see "Settings assembly" below.
7. `SliceValidator.validate` — a model whose file could not be read, or one outside the print volume
   (less the head's Z reduction and, with a raft or spiralize, the height that adds), fails PREPARE with a message per issue, before the engine runs
   (`PORTING_LEDGER.md` W-25). No printable geometry → `SliceOutcome.failed(PREPARE, ...)`.

### 2. SLICE

`ISliceEngine.slice(request, progressListener)` — `ArcusSliceEngine` in production (a thin wrapper
over `rbxslicer-curaengine`'s `ArcusClient`), a test double in tests. Progress arrives as a
fraction in `[0,1]` (see `ArcusClient`'s own javadoc) and is remapped into the 10-60% band. A
non-zero exit code or empty gcode is a `SliceOutcome.failed(SLICE, ...)`.

### 3. POSTPROCESS

`PostProcessorFactory.create` builds a `PostProcessor` from the resolved profile + `PrintContext`
+ project (see "Adapters this module owns" below). `PostProcessor.processInput` reads the sliced
gcode from an in-memory `StringReader` and writes to a real file via `FileGCodeSink` (this
module's own tiny `IGCodeSink`, since `rbxslicer-postprocessor`'s own writer package isn't
exported — see this module's CLAUDE.md). Progress arrives as a percent in `[0,100]` (see
`PostProcessor.processInput`'s own inline comment) and is remapped into the 60-95% band.
`RoboxiserResult.isSuccess() == false` (the output verifier rejected something) is a
`SliceOutcome.failed(POSTPROCESS, ...)` — nothing is written to the archive.

**Statistics are appended manually** — `PostProcessor` only *returns*
`RoboxiserResult.getPrintJobStatistics()`; it never writes the `;#Statistics:` block into the sink
itself (`PORTING_LEDGER.md` W-11). `SliceWorkflow` calls
`roboxiserResult.getPrintJobStatistics().writeStatisticsToFile(sink)` right after `processInput`
returns, while the sink is still open, so the block lands in the same file that becomes
`gcode/output.gcode`.

### 4. WRITE

`RbxprojWriter.updateGcode(rbxprojPath, postProcessedGcode, candidateSettings, resolvedProfile)` —
replaces the archive's cached slice (gcode + settings + resolved profile) atomically-ish, per that
method's own contract. Returns `SliceOutcome.succeeded`.

## Settings assembly

`CuraSettingsAssembler.assemble` builds every setting CuraEngine's `connect` mode could look up —
that mode has **no settings-default fallback** at all (confirmed against the real CuraEngine source
in `rbxslicer-curaengine`'s CLAUDE.md), unlike the CLI's `-j` flag.

**Global vs. per-extruder is not a duplication choice.** Confirmed directly against
`ArcusCommunicationPrivate.cpp:readExtruderSettingsMessage` (pulled locally post-build, see
`rbxslicer-curaengine`'s CLAUDE.md): each `ExtruderTrain`'s `Settings` is constructed with the
scene's global `Settings` as its *parent*
(`slice->scene.extruders.emplace_back(extruder_nr, &slice->scene.settings)`), and `Settings::get`
walks up that parent chain on a miss. So:

- **Global map** = every `CuraSettingSchema` entry with a literal default (all but
  `reset_flow_duration`, which has none) → the printer definition's `curaSettings` block (Robox
  machine defaults — relative extrusion, empty start/end gcode, no Cura heat-waits, fine meshfix;
  `PORTING_LEDGER.md` W-17) → the resolved profile's own `CuraConfigEmitter`-emitted
  global settings → `DerivedProfileSettings` (see below) → `MachineSettings.global` (bed dimensions, `machine_extruder_count` — which
  **must** be global, since the engine reads it from `scene.settings` before constructing the
  extruder list at all) → the highest bridge fan speed among the loaded reels and the ABS raft hack
  (`MaterialSettingsOverlay.applyBridgeFanSpeed`/`applyAbsRaftHack`) → `CuraSettingsAssembler.forceSingleExtruderIfUnambiguous` (see
  `PORTING_LEDGER.md` W-13).
- **Per-extruder maps** = only genuine per-extruder overrides: the resolved profile's own
  `extruderSettings[i]`, `MachineSettings.perExtruder` (nozzle size/offset/id), and
  `MaterialSettingsOverlay.perExtruder` (diameter/flow/temperatures) and `applyCooling` (the part-cooling
  fan — `cool_fan_enabled`/`cool_fan_speed_min`/`_max`/`cool_fan_full_layer`, skipped for any key the
  profile sets itself; `PORTING_LEDGER.md` W-01) for that extruder's material.
  Nothing here duplicates the schema defaults — they're already reachable via the parent chain.

**Formula-derived settings.** Cura's own frontend computes some settings from others by formula, but
the distilled schema can only carry a literal default for them and CuraEngine's `connect` mode only
ever reads them. Left alone they sit at that default whatever the profile says: the 20% and 40%
profiles both sliced with `infill_line_distance` 2 mm, and a `wall_line_width` of 0.6 still printed
0.4 mm walls (`wall_line_width_0`/`_x` default 0.4). The legacy `slicermapping.dat` DSL computed
these from the Robox profile keys; `.rbxprintprofile` stores Cura's own ids instead and nothing took
over the arithmetic — found while wiring the Prepare view's per-setting overrides, which could not
otherwise have any effect. `DerivedProfileSettings` now derives `infill_line_distance` (Cura's
formula: 0 at 0% density, else `infill_line_width * 100 / density` scaled by the pattern's lines per
repeat) and `wall_line_width_0`/`_x` (= `wall_line_width`) from the merged global map, unless the
resolved profile sets that key itself. **This changes baseline slices**: draft/normal/fine now
actually differ in infill spacing, and walls follow the profile's width.

The same class also carries Cura's **whole speed tree** and hands the **parents the bundled profiles
set** down to their children, which the engine reads and which otherwise sat at their schema defaults.
Speeds: every child of `speed_print` (`speed_wall` and `speed_topbottom` = half, `speed_layer_0` = ×30/60,
`speed_infill`/`speed_support`/`speed_prime_tower` = the same), `speed_wall_0`/`_x` (= `speed_wall` ×1/×2)
with their roofing/flooring variants, `speed_roofing`/`speed_flooring`, `speed_ironing`
(`speed_topbottom * 20 / 30`), `speed_support_infill`, `speed_support_interface` (= `speed_support / 1.5`)
with its roof/bottom, `speed_print_layer_0`, `skirt_brim_speed`, `speed_travel_layer_0`
(`speed_layer_0 * speed_travel / speed_print`), the raft speeds, and `speed_travel` (the print speed while
`magic_spiralize`, else Cura's 120). Not speeds: the support roof/floor line width and pattern
(= `support_interface_*`), `support_top_distance`/`support_bottom_distance` (`support_z_distance`; the
bottom is 0 unless `support_type` is `everywhere`) and the top/bottom `skin_preshrink` and
`expand_skins_expand_distance` children. A key the profile sets itself, or an override merged into the
profile, always wins and feeds its own children (an explicit `speed_wall` stops the chain from
`speed_print` and drives `speed_wall_0`/`_x`); a parent that is absent leaves the child alone. Legacy sent
these explicitly (`PORTING_LEDGER.md` W-26). Deliberately not derived: `bridge_wall_speed`/
`bridge_skin_speed` (they also depend on the per-extruder `cool_min_speed`, which this global map does not
carry) and the jerk family. Only the non-speed formulas the bundled profiles feed are implemented, not
Cura's whole tree: add more when a profile starts relying on their source keys. The two support distances
matter only for a profile with `supportGapEnabled: true` — every bundled one has it false, and
`CuraConfigEmitter` zeroes `support_z_distance`/`_top_`/`_bottom_distance` before this runs.
The support wall is also derived, because CuraEngine 5.14 reads `support_wall_thickness` (and
`support_enlarged_wall_thickness`), not `support_wall_count`: thickness = `support_wall_count` ×
`support_line_width`, the enlarged one copying it. No bundled profile sets the count, so it is Cura's
schema default of 1.
So is the support base, whose sizes default to zero in the schema (a base that prints nothing):
heights are one `layer_height`; `support_base_width` is `brim_width` while `support_outer_brim_enable`
is on and `support_brim_width` otherwise, the inside width capped at `support_brim_width` and the outside
width equal to it. No bundled profile sets `brim_width`, so the outer base is Cura's 8 mm.
`DerivedProfileSettings.effectiveSettings(profile)` (public) layers schema defaults, the emitter and these
derivations for one profile — what the engine will use, minus printer/machine/material — and is what
`rbxslicer-ui`'s Advanced print settings dialog shows, so a derived row reads its real value rather than
the schema default.

**Value formatting** (`CuraValueFormatter`) is typed off `CuraSettingSchema`, not the Java runtime
type of the value alone (a JSON-sourced `Integer/Double` can't reliably distinguish
`int`/`extruder`/`float`). Confirmed against the real `Settings.cpp`: `bool` is parsed by a
case/word list, `int`/`extruder`/`optional_extruder` by `atoi` (which truncates fractional values,
so this formatter rounds first), everything else numeric by `atof` (tolerant of scientific
notation), and `[int]`-shaped lists by a regex tolerant of whitespace around each comma-separated
element.

**Mesh coordinate convention.** `rbxslicer-mesh`'s `TriangleMesh`/`MeshTransform` and the
`.rbxproj` format's own local frame are right-handed, `Z`-up, **front-left-corner origin** (`X`=bed
width, `Y`=bed depth, `Z`=height — see `rbxslicer/COORDINATES.md`). CuraEngine uses the same
handedness and `Z`-up, so `CuraSettingsAssembler` hands each `ArcusMesh` its vertices unmodified — no
axis swap, no winding fix (this module once carried a `toEngineFrame` Y/Z swap for an earlier Y-up mesh
frame; that frame is gone and the swap was deleted — `PORTING_LEDGER.md` W-09).

**But CuraEngine does not use a corner origin.** Its `MeshGroup::finalize()` shifts every mesh by
`(machine_width/2, machine_depth/2)` unless `machine_center_is_zero` — it expects bed-centred meshes.
`MachineSettings.global` therefore sets `mesh_position_x/y = -width/2, -depth/2`, cancelling the shift
exactly (legacy did the same), and does **not** send `machine_nozzle_offset_x/y`, which CuraEngine would
bake into the coordinates although the firmware applies those offsets itself. Together these make a
model print where the project places it. Both were once believed unnecessary, on the evidence of a
cube that happened to land mid-bed; the real-engine placement test is what showed otherwise — see
`PORTING_LEDGER.md` W-12/W-18, and `SliceWorkflowIT.aModelPrintsWhereItWasPlaced`, the test to keep
green when touching any of this.

**Per-mesh settings.** Each `ArcusMesh` carries one setting, `extruder_nr`, from the owning leaf
model's `IProjectModel.getExtruder()` — the direct replacement for legacy's per-mesh `-e{N}` CLI
argument (`SlicerTask.java:180-186`), with no index inversion needed (`PORTING_LEDGER.md` W-07).

**E/D unit: volumetric, not linear.** `MachineSettings.global` sets `machine_gcode_flavor` to
`"RepRap (Volumetric)"` (`PORTING_LEDGER.md` W-14) — CuraEngine's E/D words are then mm³, matching
what Robox firmware (`Robox-Firmware/src/position.c:198-202`) and
`rbxslicer-postprocessor`'s `TimeAndVolumeCalc` both assume. Left at the distilled schema's own
default (linear filament mm), a slice would under-extrude by roughly the filament's cross-sectional
area — silent, since nothing downstream would reject it, just print thin.

**Material calibration scalars route through Cura's leaf settings, not its aggregates.**
`MaterialSettingsOverlay.applyMaterialScalars` multiplies a material's `filamentMultiplier` into
every per-feature flow leaf CuraEngine's own source actually reads (`wall_0_material_flow`,
`infill_material_flow`, `support_material_flow`, …) rather than the `material_flow` aggregate,
which the engine never reads at all (confirmed against `rbxslicer-curaengine`'s vendored source —
every `get<Ratio>("*flow*")` call site is a leaf, not the aggregate). `feedRateMultiplier` similarly
scales the print-speed leaves (`speed_wall_0`, `speed_infill`, …), restricted to the same class of
move Robox firmware's own `feed_rate_multiplier` scales — one carrying both XYZ and extrusion — so
travel, retraction, wipe and tool-change speeds are left alone. See `PORTING_LEDGER.md` W-15 for the
full key lists and the firmware-neutralisation dependency this creates: gcode now carries the real
scalar, so whatever streams the job to a printer must first zero out firmware's own reel-loaded
copy (`org.rbxslicer.printer.manager.FilamentScalarNeutraliser`) or it applies twice.

**ABS raft hack.** `MaterialSettingsOverlay.applyAbsRaftHack`, called from `CuraSettingsAssembler.assemble`
after project overrides, writes raft overrides into the *global* map whenever ABS is loaded on either reel:

| Profile id | Overrides |
|---|---|
| `draft` | `raft_base_line_width` 1.250, `raft_airgap` 0.285, `raft_interface_layers` 1 |
| `normal` | `raft_airgap` 0.4 |
| `fine`, any custom profile id | none |

It is keyed on the profile *id*, not on a profile's ancestry — a user profile "derived from" `draft` gets
nothing, same as legacy, which gated on the UI's quality enum that a custom profile never matched
(`PORTING_LEDGER.md` W-23). Ported from legacy `GCodeGeneratorTask.java:205-217`, whose source states no
rationale for the values — they are carried over as-is, not explained. Two deliberate deviations: legacy's
`draft` branch read extruder 0's material twice, so ABS on extruder 1 alone never triggered it (a
copy-paste bug, fixed — W-03); and legacy's `interfaceLayers` has no `RoboxKeyMapping` entry, so it maps
to Cura's `raft_interface_layers` by inspecting the schema (W-02). The material family is part of
`MaterialDigest`, so loading or unloading ABS makes a cached slice stale. Pinned by
`MaterialSettingsOverlayTest.absOnDraftQualityOverridesRaftSettings` and
`.absHackChecksBothExtrudersUnlikeTheLegacyCopyPasteBug`.

## Adapters this module owns

Nothing else in `rbxslicer-*` had a natural home for these — see the root CLAUDE.md's module
table and each sibling's own CLAUDE.md for confirmation none of them own this conversion:

| Adapter | From | To |
|---|---|---|
| `CuraValueFormatter` | `Map<String,Object>` (profile/schema values) | `Map<String,String>` (Arcus wire format) |
| `MachineSettings` | `RbxPrinter`/`Nozzle` | `machine_*` Cura settings |
| `MaterialSettingsOverlay` | `RbxMaterial` | `material_*` Cura settings, the two legacy hacks, and `filamentMultiplier`/`feedRateMultiplier` scaled onto Cura's flow/speed leaves |
| `PrintContext.fromRegisteredPrinter` | `RegisteredPrinter`/`PrinterState` | the hardware-only `PrintContext` record |
| `PostProcessorFactory` (head-type mapping) | `printhead.HeadType` (3 constants) | `postprocessor.settings.HeadType` (a deliberately separate 3-constant duplicate — keeps `rbxslicer-postprocessor` dependency-free) |
| `PostProcessorFactory.buildObjectToNozzleNumberMap` | leaf model extruder assignment | tool-number → nozzle-index map |
| `GcodeSettingsBuilder` | `PrintContext` + resolved profile + geometry hash | `GcodeSettingsData` (the staleness-comparison snapshot) |

## One nozzle for a whole spiralised print (`WholePrintNozzle`)

`RBX01-S2`/`RBX01-SM` carry a fine (0.3 mm) and a coarse (0.8 mm) nozzle on one extruder, modelled
as two Cura extruders (`MachineSettings.global` sends the nozzle count as `machine_extruder_count`,
whatever the profile's own `machine_extruder_count: 1` says; train 1 is the coarse nozzle). The
bundled profiles route every feature to nozzle 0. For a **spiralised** print the Prepare view's Wall
nozzle picker overrides `wall_extruder_nr`, and `WholePrintNozzle` makes the whole print follow it,
because two stages each read their own copy of the routing and neither follows `wall_extruder_nr`
alone:

- **CuraEngine:** `route` points every extruder-typed profile setting at the nozzle, and
  `CuraSettingsAssembler.forceSingleExtruderIfUnambiguous` and each mesh's `extruder_nr` use it
  instead of the model's reel-derived nozzle (left alone, `forceSingleExtruderIfUnambiguous` would pin
  every feature back to nozzle 0 — it exists to stop a schema-defaulted key naming a different train).
- **Post-processor:** a single-material head runs in task-based mode, which ignores Cura's `T` words
  and picks the tool per section from `fillNozzle` (infill/skin/skirt), `perimeterNozzle`,
  `supportNozzle`, and `firstLayerNozzle` for all of layer 0. `PostProcessorSettingsAdapter` reads
  those from `infill_extruder_nr`, `wall_extruder_nr`, … and `roboxSettings.firstLayerNozzle`, so
  `route` rewrites all of them; `PostProcessorFactory`'s object→nozzle map follows too.

Not rerouted: any other head (a dual-material head's two nozzles are two extruders and follow each
model's reel), a one-nozzle head, a print that isn't spiralised (the profile's own assignment
stands), or a `wall_extruder_nr` the head has no nozzle for. `SliceWorkflowIT`
`aSpiralisedPrintOnTheSingleMaterialHeadUsesOnlyTheChosenNozzle` pins it against the real engine:
no extruding move on the other nozzle, either way round.

**Known leftover:** layer 0 still opens with an empty `T0` tool node (fan + the travel to the first
point, no extrusion) before switching to the chosen nozzle. It is `ToolAssignment`'s orphan-section
fallback (`requiredToolNumber = 0` when no earlier section fixes the tool), legacy-faithful and
independent of the nozzle choice; with the coarse nozzle chosen it costs one needless `T0`→`T1`
change at the start. Not changed here — it sits in the golden-diffed post-processor.

## Concurrency

`SliceWorkflow.run` keeps no per-run state, so slices of *different* projects run side by side on
different threads (`rbxslicer-ui` runs them on a bounded pool). Each run has its own CuraEngine
process — the Arcus socket server binds an ephemeral loopback port per slice — its own temp
`workDir`, its own `PostProcessor`, and its own `.rbxproj`, whose reader/writer take a per-file
lock (`rbxslicer-project`'s `ArchiveLocks`). `SliceWorkflowIT#differentProjectsSliceConcurrentlyWithoutInterfering`
runs three real CuraEngine slices at once. Two things stay the caller's job: a given `.rbxproj` is
sliced by one run at a time, and the `IProject` handed in is not touched by anyone else meanwhile
(`run` records archive entry paths on it while saving) — `rbxslicer-ui` gives each run a fresh copy
of the saved project. Cost: each run is a multi-threaded native process plus the whole gcode in heap,
so the caller bounds the parallelism; nothing here does. Natives extraction
(`CuraEngineDistribution.resolve`) is unlocked but happens once, at bean creation.

## Deliberately out of scope for now (decided, not oversights)

The legacy chain also did these; the current iteration leaves them out on purpose:

- **Cancelling during CuraEngine.** `ArcusClient.slice` takes no cancel signal, so Cancel is honoured
  between phases and during post-processing but not mid-slice (legacy killed the process).
- **Camera/timelapse trigger data** — `SliceWorkflow` always passes `PostProcessorFactory.NO_CAMERA_TRIGGER`.
- **Time, weight and cost estimates**, **gcode preview**, and **Save G-code** — `SliceOutcome` carries the
  data (`RoboxiserResult.getPrintJobStatistics()`) but nothing surfaces it.
- **Auto-slice on change / background pre-slicing of the other qualities** — Slice is a manual action; the
  `StalenessCheck` cache makes a repeat cheap.
- **Print submission** — done outside this module: `rbxslicer-ui`'s `PrintJobCoordinator` extracts the cached
  slice and `rbxslicer-printer`'s `PrinterSubsystem#startPrintJob` sends it (USB: streamed; Root: SFTP + `printJob`)
  and calls `FilamentScalarNeutraliser` first (below). Still not ported: the purge offer, bed/ambient
  targets from the loaded materials, a spool/reprint list — see `rbxslicer-printer/CLAUDE.md`.

## Safety features

`PrintContext.safetyFeaturesRequired` is the user's "Safety features enabled" preference
(`rbxslicer-printer`'s `PrintingPreferences`, default on), read by the UI per slice. It picks the
`#S`/`#U` macro variant for `before_print`/`after_print`, but the bundled set has no `#U` variant of
either, so it changes only the `; Printed with safety features ON/OFF` header comment and the cached
snapshot's staleness check, not the print itself. It matters for the maintenance macros the Monitor
runs (`MonitorCoordinator`), which do have `#U` variants.

## Known limits (not gaps — see `PORTING_LEDGER.md`'s closing note)

- No print-job spool directory — the plan's "End boundary" decision stops this module at gcode +
  statistics written into the `.rbxproj`. Sending that gcode to a printer lives in `rbxslicer-printer`
  (`PrinterSubsystem#startPrintJob`), driven from `rbxslicer-ui`.
- `CameraTriggerInfo` has no producer anywhere yet — `SliceWorkflow` always passes
  `PostProcessorFactory.NO_CAMERA_TRIGGER`, and `buildFeatureSet` does not enable
  `INSERT_CAMERA_CONTROL_POINTS` (W-29: enabled, it pauses every layer change and closes the valve at
  every layer end). A future caller wanting camera control points needs to thread a real
  `CameraTriggerInfo` through `SliceJob` or `PrintContext` **and** enable the feature only when a camera
  is in use; spiral prints are expected to need a different strategy from regular ones.
- Object-number inference (`PORTING_LEDGER.md` W-10) is proven correct for a single-object slice
  by `SliceWorkflowIT`; no multi-object real-engine fixture exists yet to confirm ordering holds
  when CuraEngine's own internal mesh-group processing reorders anything (no evidence it does, but
  untested against the real engine).
- `CuraSettingsAssembler.forceSingleExtruderIfUnambiguous` (`PORTING_LEDGER.md` W-13) only forces
  per-feature extruder consistency when every mesh in a project shares one extruder. A genuinely
  multi-extruder (dual-material) project is untested against the real engine — `SliceWorkflowIT`'s
  fixture is single-extruder — so a real `RBX01-DM` slice may still need explicit per-feature
  extruder overrides in the bundled profiles (`infill_extruder_nr`, `wall_x_extruder_nr`, …) that
  don't exist yet, since `rbxslicer-printprofile`'s Robox-vocabulary profiles have no counterpart
  for those Cura-specific settings.
- `filamentMultiplier`/`feedRateMultiplier` are only correct in the printed part if whatever
  streams the job also calls `FilamentScalarNeutraliser` first. `PrinterSubsystem#startPrintJob`
  does, for both USB and Root prints; a new sender must too, as nothing enforces it
  (`PORTING_LEDGER.md` W-15).
- The distilled `CuraSettingSchema`'s literal defaults (used as the settings floor for every key
  `connect` mode won't otherwise resolve) were never individually validated against a real print —
  only that a full 762-key default set plus a resolved profile is *sufficient* for CuraEngine to
  slice successfully (which `SliceWorkflowIT` now confirms), not that every default is the value a
  real Robox print should actually use. Tuning individual defaults for print quality is out of
  scope for this module.
