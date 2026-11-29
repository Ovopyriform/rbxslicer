# rbxslicer coordinate system

Single authority for axis conventions across `rbxslicer-*`. Every module that touches geometry or
placement links here instead of restating this.

## Frame

Right-handed, **Z-up**.

| Axis | Meaning | Direction |
|---|---|---|
| `X` | bed width | right |
| `Y` | bed depth | away from the operator |
| `Z` | height | up |

Origin at the bed's front-left corner. `Z = 0` at the bed surface. All extents non-negative:
`[0, width] × [0, depth] × [0, height]`. Units are millimetres throughout.

This is the same frame the Robox gcode/machine side already uses (`CuraGCodeParser`'s bed-bounds
checks reject negative X/Y — see `rbxslicer-postprocessor`), and the same handedness and up-axis
CuraEngine uses. There is exactly one mesh frame in `rbxslicer` — no axis conversion, ever.

**One caveat about the origin, not the axes:** CuraEngine itself assumes meshes are centred on the
bed and translates them by half the bed size. `rbxslicer-workflow` cancels that with
`mesh_position_x/y` (see its `SLICE_WORKFLOW.md`), so nothing in `rbxslicer` outside the slice-request
assembly needs to know it exists.

## Rotations

Three orthogonal Tait-Bryan rotations, all right-handed, degrees, pivoting about the local origin:

| Name | Axis | Positive sense | Formula |
|---|---|---|---|
| Turn (yaw) | `+Z` | `+X → +Y` | `x' = x·cos θ − y·sin θ`, `y' = x·sin θ + y·cos θ` |
| Lean (pitch) | `+X` | `+Y → +Z` | `y' = y·cos θ − z·sin θ`, `z' = y·sin θ + z·cos θ` |
| Twist (roll) | `+Y` | `+Z → +X` | `z' = z·cos θ − x·sin θ`, `x' = z·sin θ + x·cos θ` |

## Composition

Applied to a vertex, in order (extrinsic XYZ — the conventional slicer/DCC Euler order):

```
scale (xScale, yScale, zScale, about local origin)
  -> lean  (X)
  -> twist (Y)
  -> turn  (Z)      outermost: always a flat spin about the world vertical
  -> translate (x, y, z)
```

Turn is outermost so it always behaves as a flat spin on the build plate, regardless of what lean
and twist hold — the behaviour a "turn the model to fit the bed diagonally" control needs. See
`rbxslicer-mesh`'s `MeshTransform` for the implementation and `MeshTransformTest` for the pinning
cases.

A group's transform composes with its children the same way: each ancestor's full TRS is applied
in turn, nearest ancestor first, to the child's already-placed vertices (see
`rbxslicer-workflow`'s `CuraSettingsAssembler.collectMeshes`).

## Readers never remap axes

`StlMeshReader`, `ObjMeshReader` and `StepMeshReader` (`rbxslicer-mesh`) read vertices completely verbatim — file
`X`/`Y`/`Z` become mesh `X`/`Y`/`Z` with no reorientation. STL is conventionally authored Z-up in
the wild and needs no correction; a de-facto-Y-up OBJ imports lying on its side and needs
`lean = 90°` (or `-90°`) applied as an ordinary placement, the same way a user would fix any other
badly-oriented import. This is deliberate: a wrong-but-uniform orientation is one rotation away
from correct, whereas a reader-level remap baked in for one format's common case is not recoverable
for a file that doesn't follow it.

STEP declares its length unit, so `StepMeshReader` converts to millimetres. That is a unit
conversion, not an axis remap: STEP axes are taken as the file gives them.

## No quaternion or matrix type

The persisted format (`rbxslicer-project`'s `ModelTransformData`) keeps the plain
`rotationTurn`/`rotationLean`/`rotationTwist` degree triple — it is the user-facing vocabulary, the
thing a rotation panel edits field-by-field, and it stays readable and diffable in the archive.
Gimbal lock is not reachable here: the outermost rotation is always world-Z, so there is no
"straight up" pose where two axes collapse. A quaternion or affine-matrix type would earn its place
if an auto-orient feature ("lay this face flat on the bed") is added — nothing in `rbxslicer` does
that yet.

## Not the same as `openautomaker-project`'s `ModelTransformData`

`openautomaker-project` (legacy reactor, `org.openautomaker.project.rbxproj.data.ModelTransformData`)
has a same-named class carrying **legacy JavaFX-frame values** (Y-down scene frame, turn/twist
about the scene's Y axis, lean about the scene's Z axis — see `celtech.modelcontrol.ModelContainer`
in `openautomaker-core`). It does not depend on `rbxslicer-*` and the two are not interchangeable —
matching field names is a coincidence of vocabulary, not a shared format. Do not port values
between them without an explicit conversion.
