# Print-bed 3D models

Reference geometry for the legacy JavaFX print-bed visualisation, carried forward here for the
future `rbxslicer-ui` viewport port. Files live in `src/main/resources/bed-models/`, copied
verbatim from `openautomaker-core/src/main/resources/org/openautomaker/ui/models/`. **Not wired
into any Java or web code yet** — `rbxslicer-ui` has no bed/viewport renderer (`Viewport.jsx` /
the `Prepare`/`Preview` screens are still `not ported`, per `CLAUDE.md`'s component map). This
doc records how the legacy app used them so a future port has the real behaviour to match.

## Legacy consumer

`openautomaker-core`'s `celtech.coreUI.visualisation.ThreeDViewManager#buildBed(boolean brobox)`
loads these files by classpath `URL`, parses them with `ObjImporter`
(`openautomaker-project/.../importer/ObjImporter.java` — a small hand-written OBJ parser, no
JavaFX/Guice dependency), and turns each into a JavaFX `MeshView` added to the bed `Group`.
`whenCurrentPrinterChanged` picks the file set from the current printer's `typeCode`: `"RBX10"`
(Robox Pro) → `buildBed(true)`, everything else → `buildBed(false)`.

## Per-file role

| File | Printer | Role |
|---|---|---|
| `bed_frame_210x300.obj` | Robox Pro (`RBX10`) | Bed outer frame mesh, 210×300 bed |
| `bed_glass_210x300.obj` | Robox Pro (`RBX10`) | Glass/build-plate sheet mesh, 210×300 bed |
| `bedBase.obj` + `bedBase.mtl` | Robox (classic) | Bed outer frame mesh |
| `pei.obj` + `pei.mtl` | Robox (classic) | PEI build-plate sheet mesh |
| `clips.obj` + `clips.mtl` | Robox (classic) | Bed retaining-clips mesh (Robox Pro has none — `bedClipsURL` is `null` in the `brobox` branch) |
| `roboxLogo.png` | Robox (classic) | Referenced by `pei.mtl`'s `map_Kd` — **not actually loaded via that reference** (see below) |
| `scaleHandle.obj` + `scaleHandle.mtl` | — | **Dead resource.** No Java code references `scaleHandle` anywhere in the repo; nothing loads it |

Geometry differs per printer; both variants are centred on-bed and offset in Z by a fixed constant
(`bedZOffset`: 210 for Robox Pro, 150 for classic Robox) with a fixed vertical PEI-sheet drop
(`peiDrop`: 0.5 / 0.25) — legacy values matching each printer's physical bed thickness, not
derived from the mesh itself.

## Material handling — colours are NOT read from the `.mtl` files

Each `.obj` has a matching `.mtl` (`mtllib`/`usemtl` directives), but `ThreeDViewManager` ignores
the `.mtl`'s `Kd`/`Ks`/etc. values entirely: it builds its own `PhongMaterial`s with hardcoded
colours and applies them after import —

```
bedOuter → PhongMaterial(#0a0a0a)
peiSheet → PhongMaterial(#a0a0a0), specular power 1.2
bedClips → PhongMaterial(#f0f0f0), specular power 20
```

`ObjImporter` does parse `mtllib`/`usemtl`, but only to assign each named material a sequential
integer id (`RawMeshData.extruder`) — the multi-extruder/multi-material index used elsewhere for
printable models with several extruders. For these single-material bed meshes that id is unused
by the bed-rendering path. Net effect: the `.mtl` files' numeric material properties are inert for
bed rendering; only the *presence* of `usemtl`/`mtllib` lines matters, for parser compatibility.

`pei.mtl`'s `map_Kd roboxLogo.png` line is likewise inert — the OBJ parser never resolves texture
maps. The Robox logo decal actually shown on the bed is a separate flat `ImageView` layered onto
the PEI sheet by `buildBed`, using a *different* image entirely
(`ui/images/Bed Graphic - Robox.png` / `Bed Graphic - RoboxPro.png`, not `roboxLogo.png`). It's
copied here for completeness since it travels with the bed-model set, but it has no live consumer
on either side of the port.

## For a future port

- **These OBJ files are authored in the legacy JavaFX scene's frame** (Y-up, Y-down-on-screen —
  see `celtech.modelcontrol.ModelContainer` in `openautomaker-core`), not `rbxslicer`'s own
  right-handed `Z`-up frame (`rbxslicer-parent/COORDINATES.md`). A future loader must apply
  `(x, y, z) -> (x, z, -y)` itself when reading them into that frame.
  `org.rbxslicer.mesh.ObjMeshReader` deliberately does **not** apply this (or any) remap — see its
  javadoc and `rbxslicer-mesh/CLAUDE.md`'s "Axis Convention" — so reusing it as-is on these files
  produces a bed lying on its side; the remap belongs in the bed-loading code that calls it, not
  the reader.
- `rbxslicer-mesh` already has a Wavefront OBJ reader (`org.rbxslicer.mesh`) — reuse that rather
  than re-porting `ObjImporter`'s parser, applying the remap above on top of its output.
- Any port should keep material colours as explicit constants set by the renderer (matching the
  table above), not derived from the `.mtl` files, to match legacy visual behaviour.
- `scaleHandle.obj`/`.mtl` and `roboxLogo.png` are almost certainly safe to drop rather than port
  — neither has a live legacy consumer (see table above). Kept here only because the task that
  produced this copy asked for the whole directory; flag for removal when the viewport work
  actually starts.
