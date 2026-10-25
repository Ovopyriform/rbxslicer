# Bundled Print Profiles — Settings Reference

This documents what each bundled `.rbxprintprofile` actually sets and why, head type by head
type. For the file format itself (shape, base/delta merge rule, Cura-native keys) see
`RBXPRINTPROFILE_FORMAT.md` — this doc is the semantic companion: what each setting does and how
the five bundled head profiles differ.

## Base + quality delta recap

Every head type ships four profiles: `base`, `draft`, `normal`, `fine`. `base` carries the full
setting set for that head. `draft`/`fine` are deltas — only the keys that differ from `base`,
merged at resolve time by `ProfileResolver` (present key overwrites/adds, explicit `null` removes,
omitted keys inherit from base). `normal` is an **empty delta** for all five bundled heads — it
resolves to exactly `base` with no overrides. So "Normal" quality *is* the base profile; `draft`
and `fine` are what tune away from it.

## Head hardware quick reference

| Head | Type | Nozzle(s) | Valves | Extruders (physical / Cura `machine_extruder_count`) | Max nozzle temp |
|---|---|---|---|---|---|
| `RBX01-DM` | Dual Material | 0.4mm (D) / 0.4mm (E) | Fitted | 2 physical, `machine_extruder_count=2` | 280°C both |
| `RBX01-S2` | Single Material v2 | 0.3mm (E) / 0.8mm | Fitted | 1 physical, `machine_extruder_count=1`, `extruders_enabled_count=2` (fine + coarse nozzle modelled as two Cura extruders on one physical head) | 280°C |
| `RBX01-SM` | Single Material | 0.3mm (E) / 0.8mm | Fitted | same shape as `RBX01-S2` | 260°C |
| `RBXDV-S1` | SingleX Experimental | 0.6mm | Not fitted | 1 physical, `machine_extruder_count=1`, `extruders_enabled_count=1` | 300°C |
| `RBXDV-S3` | SingleLite | 0.4mm | Not fitted | 1 physical, `machine_extruder_count=1`, `extruders_enabled_count=1` | 280°C |

`RBX01-S2` and `RBX01-SM` ship **identical** print-profile settings at every quality level (base,
draft, fine all byte-for-byte the same `settings`/`extruderSettings`/`roboxSettings` values) — the
only difference between the two heads is hardware (`RBX01-SM`'s heater caps at 260°C vs. `S2`'s
280°C). They're documented together below.

---

## `RBX01-DM` — Dual Material

Two independently-driven 0.4mm nozzles (extruder `D` and extruder `E`), both valved. Base profile
sets `machine_extruder_count: 2`.

**Extruder role assignment** — walls, top/bottom skin, roofing and infill are all pinned to
extruder 1 (`wall_extruder_nr`/`top_bottom_extruder_nr`/`roofing_extruder_nr`/`infill_extruder_nr`
`= 1`); support and every adhesion/raft feature (`support_extruder_nr`, `adhesion_extruder_nr`,
`skirt_brim_extruder_nr`, `raft_*_extruder_nr`) stay on extruder 0. This is the only bundled head
where wall/infill printing is *not* on extruder 0 — a consequence of dual-material printing, where
one nozzle is dedicated to the model material and the other to support/raft.

**Shell/infill** — `layer_height: 0.2` (`layer_height_0: 0.3` first layer), `wall_line_count: 3`,
`infill_sparse_density: 30%`, `infill_pattern: lines`, 3 top/3 bottom skin layers
(`top_layers`/`bottom_layers`/`initial_bottom_layers`). Line widths held at the nozzle diameter
(`wall_line_width`/`infill_line_width`/`skin_line_width`/`roofing_line_width`/`support_line_width`
all `0.4`). `z_seam_type: sharpest_corner`, `z_seam_corner: z_seam_corner_outer`,
`inset_direction: inside_out`, `fill_outline_gaps: true`, `optimize_wall_printing_order: true`.

**Speeds** — `speed_print: 30`, walls at `20`, top/bottom and infill at `25`, support at `35`,
first layer at `15` (`speed_layer_0`/`speed_print_layer_0`/`skirt_brim_speed`), bridging at `25`
(`bridge_skin_speed`).

**Support/adhesion** — `support_angle: 40°`, `support_pattern: lines`,
`support_line_distance: 1.5`, `support_z_distance: 0.15`, `support_xy_distance: 0.7`.
`adhesion_type: skirt`, `skirt_line_count: 2`, `skirt_gap: 3.0`, `brim_line_count: 0`. Raft (unused
unless adhesion type is switched to raft): `raft_airgap: 0.2`, `raft_surface_layers: 1`,
`raft_base_thickness: 0.3`.

**Cooling** — `cool_min_layer_time_fan_speed_max: 60`. Per-extruder (`extruderSettings[0]`/`[1]`,
identical for both): `cool_min_layer_time: 15`, `cool_min_speed: 8`. The fan itself (`cool_fan_enabled`, `cool_fan_speed_min`/`_max`, `bridge_fan_speed` and `cool_fan_full_layer`) is not in the profile: it follows the loaded material (see the Cooling glossary below).

**Robox-only (`roboxSettings`)** — `ejectionVolume: [0.8, 0.8]` and `partialBMinimum: [50, 50]`
(one entry per physical nozzle — see the format doc's "extruderSettings is index-positional"
note; these two arrays follow the same per-nozzle indexing even though they live outside
`extruderSettings`). `firstLayerNozzle: 0` (the legacy `.roboxprofile` carried an out-of-range
literal `2` here — corrected to match legacy's own runtime clamp for an invalid nozzle index; see
`PORTING_LEDGER.md`). `supportGapEnabled: false`,
`maxClosesBeforeNozzleReselect: 10`, `infillLayerThickness`/`supportInfillLayerThickness: 1`.

### Draft delta

Coarser shell: `wall_line_count: 2` (down from 3), line widths widened to `0.6` (wall/infill/skin/
roofing, up from `0.4`), `layer_height: 0.3`, `infill_sparse_density: 20%`. Speeds raised on walls/
infill/top-bottom (`30`, up from `20`/`25`) and support (`40`), but `bridge_skin_speed` *dropped*
to `15` (from `25`) — slower bridging even at draft quality. `cool_min_layer_time: 15` (both
extruders, same as base — draft doesn't touch cooling dwell here). `initial_layer_line_width_factor`
lowered from `150` to `100`.

### Fine delta

`layer_height: 0.1`, `infill_sparse_density: 40%`, `wall_line_count: 3` (same as base — draft is
the one that drops wall count, not fine). Skin layers jump from 3 to `10` (`top_layers`/
`bottom_layers`/`initial_bottom_layers`) to compensate for thinner layers needing more of them to
hit the same skin thickness. Line widths tightened (`infill_line_width: 0.5`,
`roofing_line_width: 0.35`, `support_line_width: 0.5`). Speeds slowed across the board
(`speed_wall`/`speed_infill`/`speed_topbottom: 25`, `speed_roofing: 20`, `bridge_skin_speed: 20`).
`cool_min_layer_time_fan_speed_max` tightened to `30` (from `60`) and per-extruder
`cool_min_layer_time` raised to `25` (from `15`) — thin layers print fast, so cooling needs more
margin before ramping fan to max. `raft_airgap: 0.1`, `raft_surface_layers: 2`.

---

## `RBX01-S2` / `RBX01-SM` — Single Material (v2 / original)

Single physical head, two nozzle diameters modelled as two Cura "extruders" on one machine
extruder (`machine_extruder_count: 1`, `extruders_enabled_count: 2`) — a fine 0.3mm nozzle for
walls/skin/infill/support and a coarse 0.8mm nozzle available for faster infill/support. All
role-assignment settings (`wall_extruder_nr`, `top_bottom_extruder_nr`, `roofing_extruder_nr`,
`infill_extruder_nr`, `support_extruder_nr`, every `*_extruder_nr` for raft/adhesion/support
interface) are pinned to `0` — everything routes through the fine nozzle by default in the bundled
profiles; the coarse nozzle exists as a selectable option but isn't defaulted to for any feature.

**Shell/infill** — `layer_height: 0.2` (`layer_height_0: 0.3`), `wall_line_count: 3`,
`infill_sparse_density: 30%`, `infill_pattern: lines`, `top_bottom_pattern: lines`,
`connect_skin_polygons: false`. Line widths sit below the coarse nozzle's diameter:
`wall_line_width: 0.35`, `skin_line_width: 0.35`, `roofing_line_width: 0.35`,
`infill_line_width: 0.42`, `support_line_width: 0.35`, `support_interface_line_width: 0.42`.
Same seam/order settings as `RBX01-DM` (`sharpest_corner` / `z_seam_corner_outer` /
`inside_out` / `fill_outline_gaps` / `optimize_wall_printing_order`).

**Speeds** — `speed_print: 30`, `speed_wall: 30` but `speed_wall_0`/`speed_wall_x: 20` (outer/inner
wall speed both slower than the general wall speed setting — outer-wall-first ordering benefits
from the slower, more accurate pass), `speed_topbottom`/`speed_infill`/`speed_roofing: 25`,
`speed_support: 35`, first layer `15`.

**Support/adhesion** — `support_pattern: zigzag` (unlike `RBX01-DM`'s `lines`), otherwise same
angle/distance/z-distance/xy-distance as `RBX01-DM`. `adhesion_type: skirt`, `skirt_line_count: 2`,
`skirt_gap: 3.0`, `brim_line_count: 0`, `brim_width: 0.0`.

**Cooling** — `cool_min_layer_time_fan_speed_max: 60`. Per-extruder (both slots, identical):
`cool_min_layer_time: 10`, `cool_min_speed: 10` — a shorter minimum layer time than `RBX01-DM`'s `15` before the cooling fan
ramps up, since this is a smaller/lighter single-material head.

**Robox-only** — `ejectionVolume: [0.8, 0.8]`, `partialBMinimum: [50, 50]` (fine + coarse nozzle),
`firstLayerNozzle: 0` (the fine nozzle), `supportGapEnabled: false`,
`maxClosesBeforeNozzleReselect: 10`.

### Draft delta

Widens every line width past the base's fine-nozzle sizing and up toward/past the coarse nozzle's
0.8mm (`wall_line_width`/`infill_line_width`/`skin_line_width: 0.8`, `roofing_line_width: 0.6`,
`support_line_width: 0.35` — support stays fine). `layer_height: 0.3`,
`infill_sparse_density: 20%`. `skirt_line_count: 0` (draft skips the skirt entirely — the only
bundled draft profile across all five heads that disables the skirt). `roboxSettings.ejectionVolume`
changes shape from base's `[0.8, 0.8]` to `[0.3, 0.6]` — draft quality ejects less filament on
nozzle switch.

### Fine delta

`layer_height: 0.1`, skin layers `10` (from 3), `infill_sparse_density: 40%`. Line widths tighten
below base (`skin_line_width: 0.3`, `roofing_line_width: 0.2`, `support_line_width: 0.3`) while
`wall_line_width` stays at base's `0.35`. Same cooling-dwell tightening pattern as `RBX01-DM`'s
fine delta (`cool_min_layer_time_fan_speed_max: 30`, per-extruder `cool_min_layer_time: 25`).

### Using the coarse (0.8mm) nozzle more — open idea, not implemented

Captured for later; nothing below is applied or tested. The suggestions come from reading the
legacy `Cura5` profiles only — no test slices were run, and the post-processor/workflow routing in
the first caveat below was not traced.

**Current state.** In the bundled set the 0.8mm nozzle is never used: every `*_extruder_nr` is
`0` at every quality. Legacy was different — `Cura5/RBX01-SM/Draft.roboxprofile` (and `S2`)
routed perimeters, inner/outer perimeters, skin and infill to nozzle `1`
(`perimeterNozzle`/`fillNozzle`/`skinNozzle`/`outerPerimeterNozzle`/`innerPerimeterNozzle=1`)
with 0.8mm widths. Migration clamped those `1 → 0` because `machine_extruder_count` is `1` (see
`PORTING_LEDGER.md`, "Nozzle/extruder index validity"). So the Draft delta above keeps its
`0.8` line widths but drives them from the **0.3mm** nozzle — almost certainly not intended, and
worth resolving before any of the suggestions below.

**Caveats to settle first.**
- ~~Does a Cura `*_extruder_nr` of `1` reach the coarse nozzle at all, given
  `machine_extruder_count: 1` / `extruders_enabled_count: 2`?~~ **Settled for one case:** yes.
  `rbxslicer-workflow`'s `MachineSettings` sends the head's *nozzle* count as
  `machine_extruder_count` (so CuraEngine really has two trains, train 1 = the 0.8 mm nozzle, and
  this file's `1` is a valid index), and for a single-material head `rbxslicer-postprocessor`
  ignores Cura's `T` words and picks the tool from `fillNozzle`/`perimeterNozzle`/
  `firstLayerNozzle` (`ToolAssignment`, task-based mode). A *spiralised* print can be sent through
  either nozzle that way — `WholePrintNozzle`, driven by the Prepare view's Wall nozzle picker, and
  pinned by `SliceWorkflowIT#aSpiralisedPrintOnTheSingleMaterialHeadUsesOnlyTheChosenNozzle`.
  The bundled profiles themselves are still untouched (every `*_extruder_nr` stays `0`), and the
  mixed-nozzle suggestions below remain unbuilt and unrun. `ProfileValidator` counts
  `extruders_enabled_count` toward the valid extruder range, so a `1` no longer fails validation
  here; the migrator's `1 → 0` clamp is a separate step and is unchanged.
- Every nozzle switch costs a valve close/open plus the head move for the nozzle offset, with
  ooze/stringing risk. Prefer splits that switch rarely (infill vs. shell) over interleaving both
  nozzles in one layer. `maxClosesBeforeNozzleReselect` (`10`) is the existing wear guard.

**Suggestions, highest payoff first.**
1. **Normal: infill on 0.8mm.** `infill_extruder_nr` → coarse, `infill_line_width` → `0.8`. Infill
   is hidden, so surface quality is unchanged. Pair with Cura's `infill_sparse_thickness` (in the
   schema, unset by every bundled profile) so the thick nozzle lays fewer, taller infill layers.
   Not the Robox-only `infillLayerThickness` — that is display/estimation only
   (`PostProcessorSettingsAdapter`) and does not change slicing. CuraEngine prints each combined
   infill pass at the *top* layer of its group, after the walls of the layers below it already
   exist, so the nozzle never crosses unprinted wall height.
2. **Normal/Fine: interior solid infill on 0.8mm**, keeping perimeters and top/bottom skin on
   0.3mm.
3. **Draft: support on 0.8mm.** Legacy had `supportNozzle` commented out. `support_extruder_nr` →
   coarse with a wide `support_line_width` (~`0.8`); keep the support interface on 0.3mm.
4. **Draft: first layer and brim/raft on 0.8mm.** Legacy had `firstLayerNozzle=1` and
   `adhesion_extruder_nr=1` commented out — find out why (first-layer adhesion or Z offset?)
   before re-enabling.
5. **Fine: infill only on 0.8mm.** Optional; per-layer switching may cost more than it saves.

Any change here edits the committed `base`/`draft`/`fine` files by hand (or the migrator's
`clampIndices` step), so log it in `PORTING_LEDGER.md` as a deliberate divergence from legacy.

---

## `RBXDV-S1` — SingleX Experimental

Experimental unvalved single-nozzle head, 0.6mm, `zReductionMm: 4.0` (a hardware Z offset, not a
print-profile setting). Only one Cura extruder (`extruders_enabled_count: 1`) — no dual-nozzle
role assignment needed, so this base profile has an **empty `extruderSettings` array**; cooling
settings that live per-extruder on the other four heads (`cool_min_layer_time`,
`cool_min_speed`, …) are instead flattened directly into the top-level `settings` map here.

**Shell/infill** — `wall_line_count: 2` (thinner-walled default than the valved heads' `3`),
`infill_sparse_density: 30%`. Line widths run wide relative to the 0.6mm nozzle:
`wall_line_width: 0.6`, `infill_line_width: 0.6`, `skin_line_width: 0.6`,
`roofing_line_width: 0.5`, `support_line_width: 0.5`. `z_seam_corner: z_seam_corner_inner` — the
only bundled head using inner-corner seam placement instead of outer (shared with `RBXDV-S3`,
the other unvalved head).

**Speeds** — `speed_wall: 30`, `speed_infill: 30`, `speed_topbottom`/`speed_roofing: 25`,
`speed_support: 35`, `bridge_skin_speed: 25`, first layer `15`.

**Support/adhesion** — `support_pattern: zigzag`, same distance/angle values as the S2/SM heads.
`skirt_gap: 2.0` (tighter than the valved heads' `3.0`).

**Cooling (flattened, single extruder)** — `cool_min_layer_time_fan_speed_max: 60`,
`cool_min_layer_time: 15`, `cool_min_speed: 8`.

**Robox-only** — `ejectionVolume: 24.6` and `partialBMinimum: 50` are **bare scalars**, not
arrays — the single-nozzle unvalved heads (`RBXDV-S1`/`RBXDV-S3`) store these Robox-only values
without the per-nozzle array wrapping the two-nozzle valved heads use, since there's only one
nozzle to eject from. `firstLayerNozzle: 0`, `supportGapEnabled: false`,
`maxClosesBeforeNozzleReselect: 10`.

### Draft delta

`layer_height: 0.3`, `infill_sparse_density: 20%`, widths widened to `0.8`
(wall/infill/skin), `roofing_line_width: 0.6`. `speed_support: 40` (up from `35`),
`bridge_skin_speed: 15` (down from `25`, same pattern as `RBX01-DM`'s draft).

### Fine delta

`layer_height: 0.1`, skin layers `10`, `infill_sparse_density: 40%`, `wall_line_count: 3` (up from
base's `2`). Line widths tighten toward the nozzle diameter (`wall_line_width: 0.5`,
`infill_line_width`/`skin_line_width: 0.6`, `roofing_line_width`/`support_line_width: 0.5`).
`initial_layer_line_width_factor: 120` — the only fine delta in this head's set that touches first-
layer width factor. Per-extruder `cool_min_layer_time: 25` reappears here as a proper
`extruderSettings[0]`/`[1]` two-entry array even though base had none — `ProfileResolver` adds new
keys a delta introduces, it doesn't require the base to have declared the same shape first.

---

## `RBXDV-S3` — SingleLite

Unvalved single-nozzle head, 0.4mm, `zReductionMm: 4.0`. Same single-extruder flattened-cooling
shape as `RBXDV-S1` (empty base `extruderSettings`).

**Shell/infill** — `wall_line_count: 2`, `infill_sparse_density: 30%`. Line widths scaled to the
finer 0.4mm nozzle: `wall_line_width: 0.4`, `infill_line_width: 0.5`, `skin_line_width: 0.45`,
`roofing_line_width: 0.45`, `support_line_width: 0.5`. Same `z_seam_corner_inner` /
`inset_direction: inside_out` pairing as `RBXDV-S1`.

**Speeds** — identical to `RBXDV-S1`'s base (`speed_wall: 30`, `speed_infill: 30`,
`speed_topbottom`/`speed_roofing: 25`, `speed_support: 35`, `bridge_skin_speed: 25`).

**Cooling (flattened)** — `cool_min_layer_time: 20`, `cool_min_layer_time_fan_speed_max: 20`
(both far tighter than `RBXDV-S1`'s `60`), `cool_min_speed: 10`. This head used to carry
`cool_fan_speed_min: 10` (far lower than every other head's `60`); that was dropped with the rest of
the fan settings when they moved to the material, so its fan now follows the material like any
other head's.

**Robox-only** — same scalar-not-array shape as `RBXDV-S1`: `ejectionVolume: 24.6`,
`partialBMinimum: 50`, `firstLayerNozzle: 0`, `supportGapEnabled: false`,
`maxClosesBeforeNozzleReselect: 10`.

### Draft delta

`layer_height: 0.3`, `infill_sparse_density: 20%`, widths widened (`wall_line_width: 0.6`,
`infill_line_width: 0.7`, `skin_line_width`/`roofing_line_width: 0.6`). Unlike every other bundled
draft profile, this one explicitly sets `adhesion_type: skirt` and `adhesion_extruder_nr: 0` even
though those already equal base's values — a redundant-but-harmless override, not a behavioural
change. `skirt_line_count: 1` (down from base's `2`), `skirt_gap: 2.0` (same as base).

### Fine delta

`layer_height: 0.1`, skin layers `10`, `infill_sparse_density: 40%`, `wall_line_count: 3`. Widths
tighten slightly below base (`wall_line_width: 0.4` unchanged, `infill_line_width: 0.45`,
`skin_line_width: 0.45` unchanged, `roofing_line_width: 0.4`, `support_line_width: 0.5`
unchanged). `cool_min_layer_time: 25` (up from base's `20`), `initial_layer_line_width_factor: 125`.

---

## Setting glossary

Brief description of the less self-explanatory Cura setting ids that recur above, and the
Robox-only (`roboxSettings`) fields. Full type/range/default data for any Cura id lives in
`src/main/resources/printprofiles/schema/cura-settings.json` (`CuraSettingSchema`).

**Shell/skin**
- `layer_height` / `layer_height_0` — normal layer height / first-layer height (mm).
- `wall_line_count` — number of perimeter walls.
- `top_layers` / `bottom_layers` / `initial_bottom_layers` — solid skin layer counts (top, normal
  bottom, first-layer bottom — the last is often thicker for bed adhesion of the solid base).
- `z_seam_type` / `z_seam_corner` — where Cura places the vertical seam (`sharpest_corner` hides it
  at the model's sharpest corner; `z_seam_corner_outer`/`_inner` picks which corner type qualifies).
- `inset_direction` — order walls are printed in (`inside_out` = innermost wall first).
- `fill_outline_gaps` — print thin/gap areas the normal wall pass can't reach.
- `optimize_wall_printing_order` — let Cura reorder wall printing for less travel/better quality.
- `connect_skin_polygons` — stitch adjacent skin island outlines into one path.
- `initial_layer_line_width_factor` — percentage scale applied to line width on the first layer only.

**Infill**
- `infill_sparse_density` — percentage fill of internal infill.
- `infill_pattern` — infill geometry (`lines`, etc.).
- `magic_spiralize` — vase-mode single-wall spiral printing (off in all bundled profiles).

**Extruder routing** (dual/multi-nozzle heads only)
- `wall_extruder_nr`, `top_bottom_extruder_nr`, `roofing_extruder_nr`, `infill_extruder_nr`,
  `support_extruder_nr` (+ `support_infill_extruder_nr`, `support_interface_extruder_nr`,
  `support_roof_extruder_nr`, `support_bottom_extruder_nr`, `support_extruder_nr_layer_0`),
  `adhesion_extruder_nr`, `skirt_brim_extruder_nr`, `raft_*_extruder_nr` — which Cura extruder
  index prints each feature. `0`-indexed; extruder 0 is always support/adhesion/raft on every
  bundled multi-extruder-capable head, extruder 1 (`RBX01-DM` only) is the model material.

**Speed** (mm/s)
- `speed_print` — overall default.
- `speed_wall` / `speed_wall_0` / `speed_wall_x` — walls generally / outer wall / inner walls.
- `speed_topbottom`, `speed_infill`, `speed_roofing`, `speed_support`,
  `speed_support_interface`/`_roof`/`_bottom` — per-feature speeds.
- `speed_layer_0` / `speed_print_layer_0` / `skirt_brim_speed` — first-layer speeds.
- `bridge_skin_speed` — speed when bridging unsupported spans. (`bridge_fan_speed`, the fan level while
  bridging, is material-owned — see Cooling below.)

**Support**
- `support_angle` — maximum overhang angle before support generates.
- `support_pattern` / `support_line_distance` / `support_initial_layer_line_distance` — support
  infill geometry and density (as a line spacing, not a percentage).
- `support_z_distance` / `support_xy_distance` — gap left between support and model, vertically
  and horizontally, so support can be broken away cleanly.
- `support_infill_angles` — infill angle list for support (JSON-array-as-string, `"[0, 90]"` in every
  bundled profile, so support lines alternate direction per layer).

**Adhesion/raft**
- `adhesion_type` — `skirt` in every bundled profile (vs. `brim`/`raft`).
- `skirt_line_count` / `skirt_gap` — number of skirt loops and their offset from the model.
- `brim_line_count` / `brim_width` — brim sizing (unused while `adhesion_type: skirt`, present for
  when a user switches modes).
- `raft_airgap`, `raft_surface_layers`, `raft_base_thickness`, `raft_base_line_width` — raft
  geometry (also dormant unless `adhesion_type` is switched to `raft`).

**Cooling** — split between the material and the profile.

Profile-owned (the layer-time / slow-down half):
- `cool_min_layer_time` — layer time floor; printing slows down (or fan ramps) below this.
- `cool_min_layer_time_fan_speed_max` — layer time at/below which fan hits `cool_fan_speed_max`.
- `cool_min_speed` — floor on print speed itself when a layer is very short.
- `bridge_fan_speed_2` / `bridge_fan_speed_3` — fan level for the second/third bridge skin layers.

Material-owned (the fan itself). A bundled base profile no longer sets these; the loaded material
supplies them (`rbxslicer-material`'s `MaterialType#getDefaultCooling`, per-material override on
`.rbxmaterial`, applied by `rbxslicer-workflow`'s `MaterialSettingsOverlay`). A profile may still set
any of them explicitly, and then the profile wins over the material:
- `cool_fan_enabled` — master fan on/off.
- `cool_fan_speed_min` / `cool_fan_speed_max` — fan speed range as layer time shrinks.
- `bridge_fan_speed` — fan level while bridging (global in Cura, so a multi-material print takes the
  highest value among the loaded reels).
- `cool_fan_full_layer` — first layer number the fan is allowed to run at full configured speed.

**`roboxSettings` (no Cura counterpart — consumed by `rbxslicer-postprocessor`)**
- `ejectionVolume` — filament volume (mm³) purged when switching away from a nozzle. Array
  (per-nozzle, index-positional like `extruderSettings`) on the two-nozzle valved heads; a bare
  scalar on the single-nozzle unvalved heads.
- `partialBMinimum` — minimum B-axis (valve) position for a partial nozzle close. Same
  array-vs-scalar split as `ejectionVolume`.
- `firstLayerNozzle` — which nozzle prints the first layer. A 0-indexed Robox nozzle index
  (`0 .. nozzleCount - 1`, `nozzleCount` = `ejectionVolume`'s length/1 for an array/scalar) —
  distinct from the Cura extruder indices described above under "Extruder routing".
- `supportGapEnabled` — whether a gap layer is left between model and support at the Robox
  post-processing level (distinct from `support_z_distance`, which is CuraEngine's own gap).
- `maxClosesBeforeNozzleReselect` — how many valve closes are allowed before the post-processor
  forces a full nozzle reselect (wear/reliability guard on the valve mechanism).
- `infillLayerThickness` / `supportInfillLayerThickness` — legacy layer-count multipliers used by
  post-processing time/volume estimation; always `1` in the bundled set.
