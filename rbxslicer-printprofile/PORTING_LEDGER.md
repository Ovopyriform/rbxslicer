# Porting Ledger — rbxslicer-printprofile

Per-behaviour fidelity record for the migration from the legacy `.roboxprofile` catalog
(`openautomaker-test-environment/src/main/resources/common/openautomaker/print-profiles/Cura5`)
to the `.rbxprintprofile` format. Verdicts: **FIXED** (legacy defect corrected), **KEPT**
(legacy behaviour reproduced as-is), **RENAMED** (pure translation, no behaviour change),
**DROPPED** (legacy key discarded, no Cura counterpart exists), **DEFERRED** (legacy behaviour
not reachable by any bundled profile, not implemented — added if a profile ever needs it).

Only Cura 5 was migrated — Cura 4 was confirmed a strict subset (see `RBXPRINTPROFILE_FORMAT.md`
§ "Why Cura 5 only").

## Typos (FIXED)

| Legacy key | Where | Fix |
|---|---|---|
| `spped_print` | `Cura5/RBX01-DM/RBX01-DM.roboxprofile` only | Corrected to `speed_print` before translation, so it picks up the ordinary `speed_print` → `speed_print` rename it should always have used. |
| `innerPerimeterSpeed_mm_pers` | `Cura5/RBX01-DM/RBX01-DM.roboxprofile` only | Corrected to `innerPerimeterSpeed_mm_per_s` before translation → `speed_wall_x`. |

Both pinned by `LegacyProfileMigratorTest.fixesTheTwoLiveTyposInTheRbx01DmBaseProfile`.

## Dead-duplicate key (FIXED)

`brimWidth` (no trailing `_mm`) was set in several profiles (e.g.
`Cura5/RBX01-S2/*.roboxprofile`) alongside `brimWidth_mm`, but `slicermapping.dat`'s `CURA_5`
block never read it — a legacy authoring mistake, evidently meant to be Cura's own `brim_width`
key (a distinct, real float setting from `brim_line_count`, which is what `brimWidth_mm` maps
to). Renamed to `brim_width` rather than dropped, since the value was clearly authored with
intent. `brimWidth_mm` → `brim_line_count` is unchanged from legacy (see Kept, below) — that
mapping is dimensionally odd (an mm value fed straight in as a line count) but is a live,
previously-tested translation; changing it would be a bigger redesign than this migration's scope.

## Nonexistent Cura key (FIXED — dropped)

`filter_out_tiny_gaps` — `slicermapping.dat`'s `CURA_5` block maps this to itself as though it
were a real Cura setting id. It is not: absent from both the genuine upstream
`fdmprinter.def.json` (`rbxslicer-curaengine`'s `cura_resources` copy, 762 distilled settings)
**and** the openautomaker fork's own `Cura5/fdmprinter.def.json`. A legacy authoring mistake with
no real setting behind it anywhere — dropped, not translated. Confirmed unmapped by
`CuraSettingSchemaTest.everyBundledProfileSettingKeyIsKnownToTheSchema`.

## Orphaned keys re-expressed under their real Cura name (FIXED)

None of these were read by `slicermapping.dat`'s `CURA_5` block — the profile's value was
silently discarded and CuraEngine used its own default instead. All renamed to the real Cura
key their name and value clearly intended:

| Legacy key | Renamed to | Notes |
|---|---|---|
| `bridgeSpeed_mm_per_s` | `bridge_skin_speed` | |
| `coolIfLayerTimeLessThan_secs` | `cool_min_layer_time_fan_speed_max` | Distinct from `slowDownIfLayerTimeLessThan_secs` → `cool_min_layer_time`, which was already a live mapping. |
| `extruders_enable_count` | `extruders_enabled_count` | Spelling fix only. |
| `interfaceSpeed_mm_per_s` | `speed_support_interface`, `speed_support_roof`, `speed_support_bottom` (fan-out) | All three traced back to this one legacy value in the DSL's derived-expression block. |
| `minPrintSpeed_mm_per_s` | `cool_min_speed` | `CURA_5`'s own mapping already expected a direct `cool_min_speed` key — `minPrintSpeed_mm_per_s` was a Cura-4-era leftover nobody updated. |
| `solidFillExtrusionWidth_mm` | `skin_line_width` | Same target as `skinExtrusionWidth_mm`; the two are rarely set in the same profile, last-declared-in-file wins on collision (matches the flat overwrite semantics the legacy reader always had). |
| `solidFillSpeed_mm_per_s` | `speed_topbottom` | |
| `supportSpeed_mm_per_s` | `speed_support` | Same "Cura 5 expects its own name back" situation as `cool_min_speed`. |
| `supportZDistance_mm` | `support_z_distance` | |
| `topSolidFillExtrusionWidth_mm` | `roofing_line_width` | Same collision caveat as `solidFillExtrusionWidth_mm`. |
| `topSolidFillSpeed_mm_per_s` | `speed_roofing` | |

Already-Cura-spelled orphans (present in a profile, redundant with a fan-out mapping already
producing the same key) are kept as harmless identity renames: `adhesion_extruder_nr`,
`brim_line_count`, `roofing_extruder_nr`, `support_interface_line_width`.

## Value-transform fixes (FIXED)

- **`firstLayerExtrusionWidth_mm` → `initial_layer_line_width_factor`.** Legacy stored an
  absolute mm width; Cura's real setting is a *percentage factor* applied to the normal wall line
  width. Computed as `round(firstLayerExtrusionWidth_mm / wall_line_width × 100)` using the same
  profile's already-translated `wall_line_width`. Skipped (leaving Cura's own default in force)
  when no `wall_line_width` is present to compute a factor against. Pinned by
  `LegacyProfileMigratorTest.computesInitialLayerLineWidthFactorFromFirstLayerExtrusionWidth`
  (`RBX01-DM`: `0.6 / 0.4 × 100 = 150`).
- **`supportPatternAngle_degrees` → `support_infill_angles`.** Cura's setting is a bracketed
  angle-list string (e.g. `"[0]"`), not a bare number. Formatted as a single-element list.
  Pinned by `LegacyProfileMigratorTest.formatsSupportPatternAngleAsACuraAngleList`.

## Nozzle/extruder index validity (FIXED)

Legacy's own Robox nozzle keys (`perimeterNozzle`, `fillNozzle`, `skinNozzle`,
`outerPerimeterNozzle`, `innerPerimeterNozzle`, `firstLayerNozzle`) were set to a literal `2` on
`Cura5/RBX01-DM/RBX01-DM.roboxprofile` for the model-material nozzle, and to `1` on
`Cura5/RBX01-SM/Draft.roboxprofile`/`Cura5/RBX01-S2/Draft.roboxprofile` for the coarse nozzle —
values that were never actually invalid *for legacy*, since legacy fed them straight into
`nozzleProxies.get(n)` (`openautomaker-base/.../nouveau/NozzleManagementUtilities.java:131-151`,
no bounds check) or, for `firstLayerNozzle` only, through an explicit clamp-to-`0`-if-out-of-range
(`openautomaker-base/.../nouveau/NozzleAssignmentUtilities.java:304-312`). Both paths only run
under `PostProcessingMode.TASK_BASED_NOZZLE_SELECTION`, which legacy's `PostProcessor` selects
only for non-`RBX01-DM` heads — so `RBX01-DM`'s nozzle values were never actually read at
post-processing time; `RBX01-SM`/`RBX01-S2`'s (a valid `1` in Robox-nozzle terms) were.

The migration translates these straight into Cura's own `*_extruder_nr` settings
(`perimeterNozzle` → `wall_extruder_nr`, etc. — see "Orphaned keys re-expressed" above), which
**are** range-checked, both by CuraEngine itself and by this module's own
`ProfileValidator.checkExtruderRanges`. A Robox nozzle index is not the same number space as a
Cura extruder index (a head can have more physical nozzles than Cura extruders — e.g. `RBX01-SM`
has two nozzles sharing one extruder), so the literal legacy values needed correcting rather than
carrying through:

- **`*_extruder_nr` (`RBX01-DM` base, `RBX01-SM`/`RBX01-S2` draft).** Clamped to
  `machine_extruder_count - 1` where the raw translated value would exceed it: `RBX01-DM`'s
  model-material keys `2 → 1` (a genuine 2-extruder head — model material is extruder 1),
  `RBX01-SM`/`RBX01-S2` draft's `1 → 0` (a single-extruder head — every extruder index must be
  `0`). First corrected by hand in commit `5f9a79d4`; `LegacyProfileMigrator.clampIndices` now
  reproduces the same correction mechanically, from each head's own converted `settings.
  machine_extruder_count`, so a re-migration doesn't reintroduce it. Pinned by
  `ProfileValidatorTest.everyBundledProfilePassesTheExtruderRangeCheck`,
  `LegacyProfileMigratorTest.clampsModelMaterialExtruderIndicesIntoRange`,
  `LegacyProfileMigratorTest.clampsEveryExtruderIndexToZeroOnASingleExtruderHead`.
- **`roboxSettings.firstLayerNozzle` (`RBX01-DM` base).** `2` is out of range for a two-nozzle
  head (`ejectionVolume` has 2 entries; valid indices `0`/`1`) — invisible to
  `checkExtruderRanges` since `roboxSettings` sits outside `CuraSettingSchema`'s vocabulary
  entirely. Reset to `0`, matching legacy's own clamp-to-`0` behaviour for an out-of-range value
  (`NozzleAssignmentUtilities.java:304-312`, ported to
  `rbxslicer-postprocessor`'s `ToolAssignment.resolveToolNumber`). `ProfileValidator.
  checkNozzleIndexRange` and `LegacyProfileMigrator.clampIndices` now both enforce this — the
  former as a range guard on any resolved profile, the latter as the same clamp-on-migrate
  mechanism as the extruder case above. Pinned by
  `ProfileValidatorTest.firstLayerNozzleOutOfNozzleRangeIsAnError`,
  `ProfileValidatorTest.everyBundledProfilePassesTheFirstLayerNozzleRangeCheck`,
  `LegacyProfileMigratorTest.clampsOutOfRangeFirstLayerNozzleToZero`.

## Legacy default layers restored (FIXED)

The legacy pipeline never sent a profile on its own. Under every profile it layered two sets of
defaults — Robox's fork of `Cura5/fdmprinter.def.json` and the UI defaults in
`Cura5/print_profile_settings.json` — so any key a profile didn't set got a Robox-tuned value, not
the engine's. The migration translated the profiles but not those layers, and `cura-settings.json`
is the *upstream* schema, so every unset key fell to upstream's default. Found by diffing both
legacy layers against the schema key by key; each key below was an individual decision
(KEEP legacy), recorded here. Machine-level keys (`relative_extrusion`, start/end gcode, the heat
flags, feedrates, `meshfix_*`, `speed_z_hop`) belong to the printer, not a print, and live in
`.rbxprinter`'s `curaSettings` — see `rbxslicer-printer/RBXPRINTER_FORMAT.md` and
`rbxslicer-workflow/PORTING_LEDGER.md` W-17.

Added to each head's `base.rbxprintprofile` (a quality delta still wins):

| Keys | Value | Heads |
|---|---|---|
| `infill_before_walls`, `roofing_monotonic` | `false` | all |
| `acceleration_travel_enabled`, `jerk_travel_enabled` | `false` | all |
| `retraction_min_travel` | `0.5` | all |
| `skin_preshrink` / `expand_skins_expand_distance` / `gradual_infill_step_height` | `0` / `2.8` / `10` | all |
| `bridge_settings_enabled` | `true` | all |
| `bridge_wall_material_flow`, `bridge_skin_material_flow` (+`_2`, `_3`) | `40`, `50` (`60`, `70`) | all |
| `bridge_skin_density_2` / `_3` | `100` / `100` | all |
| `bridge_skin_speed_2` / `_3`, `bridge_fan_speed_2` / `_3` | `15` / `20`, `100` / `100` | all |
| `bridge_skin_speed` | `12` | `RBX01-S2`, `RBX01-SM` (the others set it) |
| `support_use_towers`, `support_brim_enable` | `false` | all |
| `support_brim_line_count`, `support_offset` | `10`, `0.2` | all |
| `support_interface_pattern`, `gradual_support_infill_step_height` | `grid`, `10` | all |
| `support_tree_angle` / `_branch_diameter` / `_branch_diameter_angle` | `40` / `2` / `5` | all |
| `skirt_brim_minimal_length` | `0` | all |
| `brim_line_count` | `0` | `RBXDV-S1`, `RBXDV-S3` |
| `speed_print`, `speed_wall_x` | `40`, `30` | `RBXDV-S1`, `RBXDV-S3` |
| `inset_direction` | `outside_in` | `RBXDV-S1` (every other head already sets `inside_out`) |

**Not restored, by decision:**

- `travel_retract_before_outer_wall` — legacy `false` was a boolean ("don't force a retract before an
  outer wall"); the schema's setting is now an enum (`automatic`/`force_retracted`/`force_not_retracted`/
  `force_not_retracted_from_infill`). **Decided: `false` maps to `automatic`** (the schema default, so no
  profile entry is needed); a legacy `true` would be `force_retracted`. `force_not_retracted` is not the
  equivalent — it forbids retracts, where `false` only stopped forcing them.
- `cool_fan_speed_min` / `_max` / `cool_min_layer_time` — an early diff said three heads lacked them;
  they set them per extruder in `extruderSettings`, which wins, so there was nothing to restore.
- `support_brim_width` (only used when `support_brim_enable` is true, and it isn't).
- Keys legacy set that CuraEngine's schema no longer has (`wall_split_middle_threshold`,
  `wall_add_middle_threshold`, `infill_randomize_start_location`, `skin_edge_support_*`,
  `support_tree_branch_distance`, `support_tree_collision_resolution`,
  `support_interface_skip_height`, `brim_outside_only`, `limit_support_retractions`,
  `wall_overhang_speed_factor`, `bridge_sparse_infill_max_density`,
  `material_flow_dependent_temperature`, all `wireframe_*`) — nothing to send them to.
- `wall_0_extruder_nr`, `wall_x_extruder_nr`, `support_top_distance`, `support_bottom_distance` —
  handled by `rbxslicer-workflow` (W-13) / derived from the support gap, not defaults.

**Known consequence — `brim` adhesion.** Every head now has `brim_line_count: 0` (three already
did). The Prepare view's adhesion picker sets only `adhesion_type`, so choosing `brim` currently
prints no brim lines on any head; before this change `RBXDV-S1`/`S3` fell through to the schema's
20. Legacy set the brim size alongside the adhesion type. The picker needs to set
`brim_line_count` when `brim` is chosen — not done here.

**Pinned by:** `RoboxPrintDefaultsTest`.

## Dropped — confirmed no Cura counterpart anywhere (DROPPED)

`smallPerimeterSpeed_mm_per_s`, `gapFillSpeed_mm_per_s`, `fillEveryNLayers`,
`forcedSupportForFirstNLayers`. Absent from `slicermapping.dat`'s `CURA_5` mapping and from the
762-entry distilled schema. Discarded entirely rather than carried into `roboxSettings` as dead
weight.

## Kept in `roboxSettings` — no Cura counterpart, still needed (KEPT)

`ejectionVolume`, `partialBMinimum`, `firstLayerNozzle` (value corrected on `RBX01-DM` — see
"Nozzle/extruder index validity" above), `maxClosesBeforeNozzleReselect`,
`supportGapEnabled`, `infillLayerThickness`, `supportInfillLayerThickness`. The last two are
layer counts; `CuraConfigEmitter` multiplies them by `layer_height` at resolve time to produce
`infill_sparse_thickness`/`support_infill_sparse_thickness`, replacing what
`slicermapping.dat`'s DSL did inline. `supportGapEnabled` gates
`CuraConfigEmitter`'s zeroing of `support_z_distance`/`support_top_distance`/
`support_bottom_distance`.

## Deferred — unreachable by the 20 bundled profiles (DEFERRED)

None of the shipped heads' base or quality profiles set `adhesion_type=raft` or a tree support
pattern, so these `slicermapping.dat` conditionals were left unimplemented in
`CuraConfigEmitter` rather than speculatively built against no real input:

- The raft literal-constant overrides gated on `adhesion_type != none`
  (`raft_base_line_spacing=2`, `raft_base_speed=15`, `raft_fan_speed=100`,
  `raft_interface_line_spacing=0.8`, `raft_interface_line_width=0.4`,
  `raft_interface_thickness=0.28`, `raft_margin=3`, `raft_surface_line_spacing=0.3`,
  `raft_surface_line_width=0.3`, `raft_surface_thickness=0.27`) — all bundled profiles use
  `adhesion_type=skirt`.
- The tree-support conditionals (`support_infill_rate`, `support_line_distance`/
  `support_initial_layer_line_distance`'s tree branch, `support_wall_count`'s tree branch) —
  no bundled profile sets a tree `support_structure`.
- `support_roof_enable`'s `enableSupportInterface=true → true` passthrough — no bundled profile
  sets `enableSupportInterface`.

Add these to `CuraConfigEmitter` when a profile that actually reaches them is authored; building
them now against no real input would be exactly the kind of speculative complexity the root
CLAUDE.md's simplicity rule warns against.

## Part-cooling fan moved to the material (DROPPED from profiles)

| Legacy key | Was renamed to | Now |
|---|---|---|
| `enableCooling` | `cool_fan_enabled` | Dropped from every bundled profile; material-owned. |
| `minFanSpeed_percent` | `cool_fan_speed_min` | Dropped; material-owned. |
| `maxFanSpeed_percent` | `cool_fan_speed_max` | Dropped; material-owned. |
| `bridgeFanSpeed_percent` | `bridge_fan_speed` | Dropped; material-owned (global in Cura — the highest among loaded reels). |
| `disableFanFirstNLayers` | `cool_fan_full_layer` | Dropped; material-owned. Its approximate semantic match (Cura's "layer at which the fan reaches regular speed" vs. legacy's "layers with fan disabled") is unchanged, but it was always `0` in every bundled profile and the old UI never showed it. |

**Why:** the right fan speed follows the plastic, not the head. Every head profile carried one fixed
set (min 60 / max 100 / bridge 100 / full at layer 0), so PLA and ABS cooled identically, with
`rbxslicer-workflow`'s PLA-only hack (`applyPlaCoolingHack`) as the lone exception. The defaults now
live on `rbxslicer-material`'s `MaterialType` and are overridable per material; see that module's
`RBXMATERIAL_FORMAT.md` "Cooling".

**Behaviour changes:** (1) non-PLA materials now get less fan than the old blanket 60/100; (2) the
first layers ramp up to full fan (`cool_fan_full_layer` 2 or 3 for most types) instead of running at
full fan from layer 0; (3) **`RBXDV-S3`'s `cool_fan_speed_min: 10` is gone** — it was the one head with
a different value, and its fan now follows the material like every other head's.

**Kept in the profile:** `cool_min_layer_time`, `cool_min_layer_time_fan_speed_max`, `cool_min_speed`,
`cool_lift_head`, `bridge_fan_speed_2`/`_3` — geometry/head-driven, not plastic-driven. A profile (or a
project's `settingOverrides`) that sets any material-owned key explicitly still beats the material.

Pinned by `RoboxPrintDefaultsTest.noBundledProfileCarriesAMaterialOwnedFanSetting` and
`LegacyProfileMigratorTest.dropsTheMaterialOwnedFanKeysRatherThanTranslatingThem`.

## Support pattern and angles (CHANGED — deliberate deviation from legacy)

| Key | Legacy/migrated | Now |
|---|---|---|
| `support_pattern` | `lines` for `RBX01-DM` (the other four heads already `zigzag`) | `zigzag` for every head |
| `support_infill_angles` | `"[0]"` for every head | `"[0, 90]"` for every head |

Why: CuraEngine indexes the angle list by layer (`angles[layer % size]`), so `[0]` points every
layer's support lines the same way, and `lines` leaves each line a separate path — on the valved
head every line costs a B open/close plus a partial-open prime. Observed on a tree-support cup
slice (`RBX01-DM`): every support extrusion on every layer was Y-direction, disconnected. These
values are the new defaults until a later iteration lets the user choose them. Existing `.rbxproj`
files keep the profile snapshot embedded at slice time.

Pinned by `RoboxPrintDefaultsTest.supportIsConnectedAndAlternatesDirectionEachLayer`.
(`LegacyProfileMigratorTest` still asserts `"[0]"` — it tests the one-time migrator against legacy
input, which is unchanged; the migrator was not re-run.)

## Schema re-distilled for CuraEngine 5.14.1

`cura-settings.json` was re-distilled from `cura_resources/5.14.1` (from 5.13.0): 736 → 762
settings, 26 added, none removed, and no existing setting changed type, default or limits. The
changes to existing entries are labels, descriptions, and `material_guid`/`material_type`/
`material_brand` moving to `command_line_settings`. The migrator produces byte-identical output
with the old and new schema, so it was not re-run into the bundled profiles.

CuraEngine 5.14 reads `support_wall_thickness` in place of `support_wall_count`, so
`rbxslicer-workflow`'s `DerivedProfileSettings` derives the thickness from the count and
`support_line_width`. **Deliberate deviation from legacy:** `support_wall_count: 0`, restored earlier
from the legacy default layers, was removed from all five base profiles, so the count is Cura's
default of 1 and supports print one wall line.

Likewise `brim_width: 0` (restored from the legacy default layers, or renamed from the dead
`brimWidth` key, see "Dead-duplicate key") was removed from all five base profiles, so it is Cura's
8 mm. It sizes the outer support base; the adhesion brim itself still follows `brim_line_count`,
though the engine also reserves `brim_width` of room around supports under brim adhesion.

## Verification scope note

The plan for this migration called for byte-diffing translated profiles against the real legacy
`AbstractSlicerConfigWriter` pipeline's own output. That pipeline requires standing up
`openautomaker-base`'s Guice wiring and working around a live bug
(`AbstractSlicerConfigWriter.slicerType` is never assigned, so `generateConfigForSlicerWithMappings`
NPEs unconditionally — see that class, line ~45/104). Doing so was judged disproportionate to
what it would add over the verification actually built: `LegacyProfileMigratorTest` pins the
migrator's output against the real legacy `RBX01-DM` source files (the head with both typos) for
every fix above, and `CuraSettingSchemaTest.everyBundledProfileSettingKeyIsKnownToTheSchema`
confirms every key any bundled profile now uses resolves in the real Cura schema — the specific
check that would have caught all 30 originally-orphaned legacy keys.
