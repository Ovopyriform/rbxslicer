# Bundled Macros

What each macro in `src/main/resources/macros` does, and how the near-identical variants of
the same macro differ. Companion to `CLAUDE.md` (module overview) and `PORTING_LEDGER.md`
(fidelity record). Everything here is read off the committed `.gcode` files — 131 files:
83 under the base directory, 48 under `RBX10/` (`index.json` lists all 131; `index.json` itself is not counted).

## How to read a filename

```
<baseName>[#<headTypeCode>][#<nozzle>][#<safety>].gcode      (optionally under RBX10/)
```

| Token | Meaning |
|---|---|
| `RBX01-DM` | Dual-material head (two nozzles, T0/T1, two extruders **D** and **E**) |
| `RBXDV-S1`, `RBXDV-S3` | "SingleX" head — single nozzle, **no tip-wipe blade dance**, different purge geometry (see below). In every bundled file `S1` and `S3` are byte-identical (`before_print#RBXDV-S3` = `before_print#RBXDV-S1`; S3 has no other files) |
| `RBX01-S2`, `RBX01-SM` | Single-material heads that run `eject_stuck_material` (only that macro) |
| `N0` / `N1` / `NB` | Which nozzle: 0 / 1 / both |
| `U` | Safeties **off** variant (only `U` ships — no `#S` file exists, see ledger R-5) |
| `RBX10/` dir | Larger-bed printer (Robox RBX10). Same macro names, different coordinates |

Resolution picks the best single file: a mismatching qualifier vetoes a file; survivors rank
head (4) > nozzle (2) > safety (1). A file with *no* qualifier is the generic fallback. See
`MacroResolver`.

### Extruder letters — the thing that makes variants "similar"

On a dual-material head the two extruder axes are **`D`** (nozzle 0 / T0) and **`E`** (nozzle 1 / T1).
On single heads there is only **`E`**. Heater/temperature selectors follow the same pattern:
`M104 S…` / `M103 S` / `M190 S` = nozzle 0, `T…` = nozzle 1. Most `#RBX01-DM#N0` vs `#N1` pairs
differ **only** by `S↔T` and `D↔E` (and T0↔T1).

## Conventions

- `Macro:<name>` lines are expanded recursively by `MacroExpander` using the *same* request
  context, so a `Macro:short_purge` inside `before_print#RBX01-DM#N0` resolves to the
  N0/DM variant automatically; the filename-qualified form (`Macro:short_purge#RBX01-DM#N0`) pins one.
- `G36` = un-park/pre-extrude, `G37` = unlock door, `G38` = level gantry, `G39` = clear bed
  levelling points, `G0 B1/B0` = open/close valved nozzle, `M129`/`M128` head light on/off,
  `M83` relative extruder.

## Catalogue (logical macros → base name, job number)

From `MacroId`. Job numbers are wire IDs, never reused.

| Base name | Job | Purpose |
|---|---|---|
| `abort_print` | M1 | Cancel — just `Macro:finish-abort_print` |
| `home_all` | M2 | Home + motors off |
| `home_all_axis_in_sequence` | M24 | Safe homing sequence (new in rbxslicer). Building block inside `home_all`/`before_print`/etc.; the UI's Monitor home button runs `home_all` (M2), not this |
| `home_x` / `home_y` / `home_z` | M25–M27 | Single-axis home (new in rbxslicer). The Monitor page's axis dial runs these; no `M84`, so motors stay on |
| `level_gantry` | M4 | Full gantry level job (light, clear points, home, level, unlock door, motors off) |
| `level_gantry_2-points` | M5 | Two-point gantry level only |
| `speed_test` / `x_test` / `y_test` / `z_test` | M6–M9 | Motion stress tests |
| `nozzle_clean` | M11 | Heat, 10× cleaning subroutine, short purge, finish |
| `purgematerial` | M13 | Full material purge across the bed |
| `eject_stuck_material` | M18 | Purge then eject filament |
| `remove_head` | M20 | Eject filament + open door for head removal |
| `short_purge` | M21 | Short prime at the wipe blade |
| `before_nozzle_cal` | M22 | Purge both nozzles before nozzle calibration |
| `x_commissioning` / `y_commissioning` | C1/C2 | Axis motor commissioning |
| `commissioning_level_gantry_test` | C3 | Z motor direction test |
| `commissioning_head_flush` | C4 | Flush both nozzles |
| `commissioning_eject_stuck_material` | C5 | Factory eject routine |
| `commissioning_eject` | C6 | Factory eject routine |
| `commissioning_articulate` | C7 | Exercise nozzle valves/selection |

Not in the catalogue, but bundled as building blocks: `before_print`, `after_print`,
`finish-abort_print`, `cleaning_subroutine`, `purge_t0`, `purge_t1`,
`7_point_bed_probing-set_washout`, `filament_slip_action_d/e`. `before_print`/`after_print`
are invoked by the post-processor, not the job catalogue.

---

## Print lifecycle

### `before_print` (6 base + 6 RBX10 files)

All variants: relative extruder → set bed/ambient (bare `M139`/`M170`: the host sends the targets) → home → wait (`M190 … P43`) →
heat nozzle → level gantry → 7-point washout probing → short purge(s) → move to centre →
wait for bed → prime → head light on. They differ in **which nozzle(s) heat/purge/prime**:

| File | Heats | Purge | Prime (`G1 …`) | Notes |
|---|---|---|---|---|
| `before_print` (generic) | `M103` (reel default) | `short_purge#N0` then `#N1` | `E5 F1000` | Fallback; purges both nozzles explicitly, no `T0/T1` selection |
| `#RBX01-DM#N0` | `S` only, `T0`, `M109` | `short_purge` (resolves to DM N0) | `D0.5 F400` | Bare `M139`/`M170`, like `NB` — originally `M140 D / M139 D / M170 D`, changed (ledger **G-1**) |
| `#RBX01-DM#N1` | `T` only, `T1`, `M109` | `short_purge` (DM N1) | `E0.5 F400` | Same with `E` / `T`; likewise changed |
| `#RBX01-DM#NB` | both (`S T`), heats/waits T0 then T1 | `short_purge#RBX01-DM#N0` **and** `#N1` | `E0.5 D0.5 F400` | Bare `M139`/`M170` (no `M140` line — the post-processor emits it after layer 1) |
| `#RBXDV-S1` (= `#RBXDV-S3`) | single nozzle | **`short_purge#RBXDV-S1`** only | none — `G0 E25` un-retract before and after | Parks over wipe blade first (`G0 Y-6 X11 Z8`), lights on *before* levelling; no `X105 Y75 Z5` centre/prime |

RBX10 copies differ in coordinates only: centre move `X150 Y105 Z5` instead of `X105 Y75 Z5`;
DM variants prime harder (`D3/E3 F500` vs `0.5 F400`); the SingleX copy parks at
`Y-1 X0 Z1` instead of `Y-6 X11 Z8`/`Z3` (different blade geometry).

### `after_print` and `finish-abort_print`

`after_print`: de-pressurise, then run `finish-abort_print`.

| File | Retract | Then |
|---|---|---|
| `after_print` | `G1 E-3 D-4 F400` (live) | `finish-abort_print` |
| `after_print#RBX01-DM` / `#NB` | commented out (`E-3 D-3`) | `finish-abort_print` |
| `after_print#RBX01-DM#N0` | commented out (`D-3`) | `finish-abort_print` |
| `after_print#RBX01-DM#N1` | commented out (`E-3`) | `finish-abort_print` |
| `after_print#RBXDV-S1` | none | `finish-abort_print#RBXDV-S1` |

**Gotcha:** on every DM variant the de-pressurise line is commented out (`;G1 …`) — only the
generic `after_print` actually retracts. Looks deliberate (comments are kept) but unexplained.
The four DM files are therefore functionally identical to each other.

`finish-abort_print` (shutdown: heaters off, fan on, raise Z 5, move to `X5`, unlock door, all
off, motors off) — four files, three independent switches:

| Variant | `G0 B0` close nozzle | `G37` |
|---|---|---|
| `finish-abort_print` | yes | `G37` (plain) |
| `#U` | yes | `G37 S` (safeties-off form) |
| `#RBXDV-S1` | **no** (SingleX has no valve here) | `G37` |
| `#RBXDV-S1#U` | no | `G37 S` |

`abort_print` = `Macro:finish-abort_print`. The `RBX10/` copies are identical except that each adds
`G91` / `G0 Y-10` / `G90` right after `G37`: `G37` parks the RBX10's bed far enough forward that the
door can't be closed again, so the bed is pulled back 10mm (PORTING_LEDGER.md G-2).

---

## Motion building blocks

### `home_all_axis_in_sequence`
Close nozzle (`G0 B0`) → Z+5 → home Y → Y to centre → **`T0`** → clear bed points (`G39`) → home Z → Z+10 → home X.
- `#RBXDV-S1`: identical minus `T0` (single-nozzle head, nothing to select). Unreachable on RBX10 (see below).
- `RBX10/`: `G0 Y175` instead of `Y105` (bed centre).

`home_all` = `home_all_axis_in_sequence` + `M84`. This is what the UI's Monitor home button runs, so motors are switched off after homing. (`M24` was added so the button could home without `M84`; it no longer does.)

### `home_x` / `home_y` / `home_z`
New in rbxslicer; legacy homed one axis by sending a bare direct `G28 <axis>`. Each closes the nozzle (`G0 B0`), then lifts Z by 5mm *relative* (`G91` … `G90` — unlike `home_all_axis_in_sequence`'s absolute `G0 Z5`, it never moves the head down), then homes.
- `home_x` / `home_y`: `G28 X` / `G28 Y` only.
- `home_z`: Z homes by probing the bed, so Y is homed and centred first, exactly as in `home_all_axis_in_sequence` (`G28 Y` → `G0 Y105` → `T0` → `G39` → `G28 Z` → `G0 Z10`). `#RBXDV-S1` drops `T0`; `RBX10/` uses `Y175`.
- `RBX10/home_z#RBXDV-S1` exists on purpose: with only `RBX10/home_z`, the subdirectory rule (`PORTING_LEDGER.md` R-4) would make the `RBXDV-S1` variant unreachable on RBX10, as it is for `home_all_axis_in_sequence`.
- No `M84`: motors stay energised so the homed position is held.

### `level_gantry_2-points` / `level_gantry`
Two-point levelling: probe left/right at `Y75`, `G38`. `#RBXDV-S1` drops the leading `T0`.
RBX10: `X20…X280 Y105`, lift `Z5` instead of 4. `level_gantry` adds light, `G39`, homing, and a
finish (`G37 S`, light off, motors off).

### `7_point_bed_probing-set_washout`
Probe 7 points (Y20 / X105 / X20 / Y130 / X105 / X190 / centre), then `G39 S0.5` (washout over
first 2 mm). RBX10 version stretches the grid (`X150`, `Y190`, `X280`, centre `X150 Y105`, final lift `Z5`).

### Speed / motion tests
`speed_test`, `x_test`, `y_test`, `z_test` all: home → back-and-forth moves → `G37 S`, light off, motors off.
- Base vs `#RBXDV-S1`: only travel limits shrink `X225 → X215` (and `z_test` `Z100 → Z95`) — SingleX has a smaller envelope.
- `y_test` has no S1 variant. `z_test` also re-levels before and after.
- RBX10: `X300`, `Y210` (`y_test` runs `Y210 ↔ Y-3` vs `Y154 ↔ Y-6`), `z_test` `X150 Y105 … Z400`.

`x_commissioning` / `y_commissioning` are the shorter factory-line versions (`X200`/`Y140`, no
homing, no shutdown); RBX10: `X290`, `Y200`.

---

## Purging

### `short_purge` (6 base + 6 RBX10)

Prime at the front wipe blade. Sequence: park → select nozzle → Z4 → `G36` un-park → open valve
→ short slow extrude → long extrude while sweeping X → close → lift/park.

| File | Park | Selects | Extruder | Short→long extrude | Notes |
|---|---|---|---|---|---|
| `#N0` | `Y-6 X11 Z8` | `T0` | `E` | `E2`, `E30 X23` | single-material head, nozzle 0 |
| `#N1` | `Y-6 X36 Z8` | `T1` | `E` | `E4 F300`, `E30` | single, nozzle 1 — note longer short-step (`E4`) |
| `#RBX01-DM#N0` | `X11` | `T0`+`M109` | **`D`** | `D2`, `D30` | adds temp wait |
| `#RBX01-DM#N1` | `X36` | `T1`+`M109` | `E` | `E2`, `E30` | adds temp wait |
| `#RBXDV-S1` | none | none | `E` | `G1 X36 E70`, `E5` | no valve open/close; retracts `E-25` after |

Differences between the nozzle-0 and nozzle-1 files are not only letters: purge X start is
11 vs 36 (the blade is shared; nozzles sit at opposite X offsets), and `#N1` single uses a
longer first extrude than `#N0`.

**Tie-breaker:** `short_purge#N0` (nozzle-exact, head-generic) and `short_purge#RBXDV-S1`
(head-exact, nozzle-generic) tied under legacy scoring. The ladder now makes head win — an
RBXDV-S1 head always gets the S1 file regardless of nozzle (ledger R-1).

RBX10: park `Y-1 X0`/`Y0 X0`, lower `Z0.5`, `G36 E1500`, longer sweep (`X40`, `E60–80`/`D65`), end `G0 X30 / Z5`. 
**Bug-looking:** `RBX10/short_purge#RBX01-DM#N0` has `G1 E2 F200` where every other D file has `D2` (and the base copy uses `D2`).

### `purge_t0` / `purge_t1`
Single-pass purge along a row (`Z0.3`, valve open, extrude `15 F100`, lift `Z0.8`, sweep with
big extrude, return `Z0.3`, extrude, close with `B0`, `T0/T1`, `Z8`).

| File | Extruder | Sweep |
|---|---|---|
| `purge_t0` | `E` | `X190 E80` |
| `purge_t0#RBX01-DM` | `D` | `X190 D100` |
| `purge_t0#RBXDV-S1` | `E` | `X190 E120` — **no valve** (`B` absent), uses `E25` un-retract / `E-25` retract instead, `Z0.5/1.5` |
| `purge_t1` | `E` | `X20 E150 F150`, `Z1.5` |
| `purge_t1#RBX01-DM` | `E` | `X20 E100 F800`, `Z0.8`, slower `F100` extrudes |

`purge_t1` generic has a higher/faster purge than the DM copy (it's the single-nozzle-1 case);
no S1 `purge_t1` exists. RBX10: sweeps stretched to `X280` and extrude volumes up (`E80→120`, `D100→170`, `E150→230`).

### `purgematerial`
Home, heat (`M190 S[ T]`, `M109`), level, lights/fan, un-park (`G36`), then repeated
`purge_t0`/`purge_t1` passes stepping Y by 4, then finish.

| File | Pattern |
|---|---|
| `purgematerial` (generic) | Alternates `purge_t0` / `purge_t1`, 10 rows from `Y20`, **one** `G36 E1500` un-park |
| `#RBX01-DM#N0` | 5× `purge_t0` only, `G36 D1500`, starts `X20 Y20` |
| `#RBX01-DM#N1` | 5× `purge_t1` only, `G36 E1500`, starts **`X190`** Y20 |
| `#RBX01-DM#NB` | Same alternating 10-row pattern as generic, but un-parks **both** (`G36 E1500` + `G36 D1500`) |
| `#RBXDV-S1` | 5× `purge_t0`, `G36 E1200 F1200`, retracts `E-25` first — no valve |

The heat line also varies (`M190 S` / `T` / `S T` selects which heater(s) wait). RBX10 copies
add `M83` at top, run the 7-point washout after levelling, N1 starts `X280`, the NB copy adds
a final prime (`G1 E3 D3 F500`) and uses `G36 E1500` for S1 (vs 1200).

### `nozzle_clean` and `cleaning_subroutine`
`nozzle_clean`: heat, home, light, run `cleaning_subroutine` ten times (`M109` between each),
`short_purge`, `finish-abort_print`. Four variants chosen by head/nozzle:

| File | Preamble | Subroutine used |
|---|---|---|
| `#N0` | `M103` | `cleaning_subroutine#N0` — `G36 E10`, 5× `T0` |
| `#N1` | `M103` | `#N1` — `G36 E10`, 5× `T1` |
| `#RBX01-DM#N0` | `T0` / `M103 S` | `#RBX01-DM#N0` — **`G36 D10`**, 5× `T0` |
| `#RBX01-DM#N1` | `T1` / `M103 T` | `#RBX01-DM#N1` — `G36 E10`, 5× `T1` |

The only functional difference between single and dual files is the heater/extruder letter and
`T0/T1` selection. Not present under `RBX10/` (falls back to base).

---

## Filament change / eject

### `eject_stuck_material`
Heat → home → fan, dwell → a short purge **inline** (copy of that head's `short_purge`, with
`F100` sweep instead of `F200`) → eject sequence (`M104 S160`, `E-50` neck, `M104 S125`, `E-1500`) → `finish-abort_print`.

| File | Purge | Eject | Notes |
|---|---|---|---|
| `#RBX01-DM#N0` | DM T0 (`D`), `T0` | `D-50`, `D-1500` | `T0`, `M103 S` |
| `#RBX01-DM#N1` | DM T1 (`E`), `T1` | `E-50`, `E-1500` | `T1`, `M103 T`, `M104 T…` |
| `#RBX01-S2` | **Both** nozzles' short purges (N0 then N1, `E`) | `E-50/-1500` | no `T` select before heating |
| `#RBX01-SM` | Identical to `S2` | identical | **only difference: first eject temp `S140` vs `S160`** (reason not recorded in the files) |
| `#RBXDV-S1` | `short_purge#RBXDV-S1` inline (no valve) | `E-50/-1500` | `M83` first; Z3 park |

RBX10 variants: `M83` first, park `Y0 X0` / `Y-1 X0`, lower purge `Z0.5`, `G36 E1500`, longer sweeps (`X40`).
The RBX10 S1 variant adds `G28 Z` mid-sequence.

### `remove_head`
Home, move to eject position, heat to 160 → neck → 125 → eject → fan, door, fan off. Four base
files (+ two RBX10-only) along two axes:

| | Safeties-off `G37 S` | plain `G37` |
|---|---|---|
| single (generic) | `remove_head#U` | `remove_head` |
| dual (`RBX01-DM`) | `remove_head#RBX01-DM#U` | `remove_head#RBX01-DM` |

DM variants apply to both heaters/extruders (`M104 S160 T160`, `G0 E-50 D-50`, `E-1500 D-1500`); single variants use `E` and `S` only.

- RBX10: eject position `X150 Y105 Z12`, then `G0 X308 Y210` before opening the door.
- RBX10 **adds** `remove_head#RBXDV-S1` and `#RBXDV-S1#U`: skip the neck/snap-temperature step (heat to 160, eject `E-1500` directly).
- **Gotcha:** in `remove_head*`, the lines `Move to Eject position;` and `Eject all material;` are
  *not* commented (trailing `;`, not leading). They get sent as text lines to the printer.
  The DM files also contain mojibake in the neck comment (`â€˜neckâ€™`) — a Windows-1252 curly
  quote double-encoded; `eject_stuck_material` files got fixed by the migrator, these were not.

### `filament_slip_action_d` / `_e`
Fan on, reduce slip threshold to 4 (`M909 S4`), back up 20 mm³, dwell 5 s, replenish, restore slip 10.
`_d` = nozzle 0 / D axis; `_e` = nozzle 1 / E axis. Identical otherwise. Not part of the job catalogue; invoked by recovery logic.

---

## Nozzle / head

### `before_nozzle_cal`
Relative extruder, light on, then both single/dual short purges: generic runs
`short_purge#N0` + `#N1`; `#RBX01-DM` runs `short_purge#RBX01-DM#N0` + `#N1` (D vs E).

---

## Commissioning (factory/diagnostics)

Not for normal user flows. Base directory only (except the two axis macros).

| Macro | Variants |
|---|---|
| `commissioning_eject` | Generic: `E` only. `#RBX01-DM`: both heaters, both extruders (`D-50 E-50`, then `-800`), selects `T0` then `T1` |
| `commissioning_eject_stuck_material` | `#N1` (single, no head qualifier — flushes **both** nozzles, `E200`/`E80`, eject `E-1200`), `#RBX01-DM#N0` (D flush `D150`, heat `S210`), `#RBX01-DM#N1` (E, `T` heater) |
| `commissioning_head_flush` | Generic: one heater, `E` only. `#RBX01-DM`: `T0`/`T1`, both heaters, `G36 E1500 D1500`, alternating `D100`/`E100` |
| `commissioning_level_gantry_test` | Z motor direction test: two `T1` level passes with different X ranges. **Quirks:** second pass is commented "Select Nozzle 0" but issues `T1`; trailing `G28 Z?` and `M113` |
| `commissioning_articulate` | 132/135-line exercise of `G0 B1/B0` valves and `T0/T1` switches. `#RBX01-DM` adds `T0`/`T1` heater selects (`M104 S210 T210`, extra `M109`) and `M104 S0 T0` at end; generic is single-heater |
| `x_commissioning`, `y_commissioning` | See motion tests above |

---

## RBX10 subdirectory — what it is and isn't

46 files override 44 base names (+2 new: `remove_head#RBXDV-S1[#U]`). Mostly the same macros with
**RBX10 bed coordinates** (`X150 Y105` centre, `X300`/`Y210` travel, `Z400`, door/eject at `X308 Y210`) and
bigger purge volumes. Byte-identical to base: `abort_print`. The four `finish-abort_print` copies add a 10mm bed retreat after `G37` (ledger G-2).

**Fall-through rule (ledger R-4):** if RBX10 has *any* file for a base name, resolution stays
inside `RBX10/` for that name. Consequence: these base-dir files can never be chosen for an
RBX10 printer with a SingleX head, because RBX10 has no S1 sibling for them —
`home_all_axis_in_sequence#RBXDV-S1`, `level_gantry_2-points#RBXDV-S1`, `speed_test#RBXDV-S1`,
`x_test#RBXDV-S1`, `z_test#RBXDV-S1`. Base names with no RBX10 file at all (e.g. `nozzle_clean`,
`after_print`, `cleaning_subroutine`, `home_all`, `level_gantry`, `before_nozzle_cal`, the
`commissioning_*` set except the two axis macros) fall back to the base directory, using
base-bed coordinates only where no RBX10 geometry exists — worth remembering for RBX10 support.

## Things worth cleaning up (not changed here)

1. `after_print#RBX01-DM*` — de-pressurise commented out; four files collapse to one behaviour.
2. `remove_head*` — uncommented prose lines (`Move to Eject position;`) and mojibake comments.
3. `RBX10/short_purge#RBX01-DM#N0` — `E2` where `D2` expected.
4. `commissioning_level_gantry_test` — `T1` labelled "Nozzle 0"; stray `G28 Z?`.
5. `before_print#RBXDV-S3` duplicates `-S1` byte for byte (both base and RBX10) — expected until S3 diverges.
6. `y_test` has no `#RBXDV-S1` while its siblings do (S1 envelope presumably the same Y range).
7. `eject_stuck_material#RBX01-S2` and `#RBX01-SM` differ only by one temperature — candidate to merge if the head-code distinction isn't needed.
