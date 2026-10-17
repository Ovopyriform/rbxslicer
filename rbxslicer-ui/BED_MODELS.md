# Print-bed 3D models

Reference geometry for the Prepare and Preview screens' 3D viewports, ported from the legacy JavaFX
print-bed visualisation. Files live in `ui/public/bed_models/` (Vite copies them to `/ui/bed_models/`,
served at `app://ui/bed_models/…`); the consumers are `ui/src/components/bed-viewport.js` (Prepare)
and `toolpath-viewport.js` (Preview), which both build the bed through `bed-stage.js`, with the
asset-selection and print-volume-box logic in `bed-scene.js`.

## Legacy consumer

`openautomaker-core`'s `celtech.coreUI.visualisation.ThreeDViewManager#buildBed(boolean brobox)`
loaded the original files (`openautomaker-core/src/main/resources/org/openautomaker/ui/models/`)
through `ObjImporter`, turned each into a JavaFX `MeshView`, and picked the set from the current
printer's `typeCode`: `"RBX10"` (Robox Pro) → `buildBed(true)`, everything else → `buildBed(false)`.
`bed-scene.js#bedVariant` makes the same choice via `printer-hardware.js#isProModel`.

## Files

| File | Printer | Role |
|---|---|---|
| `bed_frame_210x300.obj` | RoboxPRO | Bed outer frame |
| `bed_glass_210x300.obj` | RoboxPRO | Glass build-plate sheet |
| `bed_base.obj` | Robox / RoboxDual | Bed outer frame (was `bedBase.obj`) |
| `pei.obj` | Robox / RoboxDual | PEI build-plate sheet |
| `clips.obj` | Robox / RoboxDual | Retaining clips (RoboxPRO has none) |
| `bed_graphic_robox.png` | Robox / RoboxDual | Logo decal laid on the sheet (2107×1507 px) |
| `bed_graphic_robox_pro.png` | RoboxPRO | Logo decal laid on the sheet (3007×2107 px) |

The decals are drawn at 0.1 mm per pixel from the bed origin, as the legacy app did.

Removed on the port: all `.mtl` files and the `mtllib`/`usemtl` lines in the OBJs (the legacy
renderer ignored the materials' numeric properties, so they were inert), `scaleHandle.obj/.mtl`
(never referenced by any code), and `roboxLogo.png` (referenced only by an inert `map_Kd`).

## Frame

**The OBJ files are already in rbxslicer's right-handed Z-up frame — no axis remap is needed**
(an earlier version of this document said otherwise; that was wrong). The legacy `ObjImporter`
applied `(x, y, z) → (x, −z, y)` to put them into JavaFX's Y-down scene; that is a proper rotation
and the files themselves are Z-up. The extents confirm it: the RoboxPRO glass spans x 0..300,
y 0..210, z −3..0, and the classic PEI x ≈ 0..210, y ≈ 0..150, z −1..0. The printing surface's top
is at z = 0 and the origin is the print volume's front-left corner, so the bed and the print-volume
box (`bed-scene.js#printVolumeBox`) share one frame — see `rbxslicer-parent/COORDINATES.md`.

## Rendering

- Colours are design tokens, not the legacy hardcoded constants (`#0a0a0a` frame, `#a0a0a0` sheet,
  `#f0f0f0` clips): frame `--model-edge`, sheet `--model-base`, clips `--model-light`. They follow
  the light/dark theme.
- The legacy app dropped the sheet by 0.25/0.5 mm to avoid z-fighting; here the surface stays at
  z = 0 (matching the volume origin) and `polygonOffset` on the sheet/decal materials resolves it.
- The print volume is a dashed box (`LineDashedMaterial`, `--text-3`) from the origin to
  `PrinterSummary.printVolume`.
- Project models (`bed-viewport.js` `.models`) share this frame: a model's `ModelTransformData` is
  applied in the bed's own coordinates (`bed-scene.js#modelPlacement`), and a newly added model is
  centred on the print volume with its lowest point on z = 0 (`ProjectCoordinator#addModelFromFile`).
