# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-mesh`.

## What This Is

Standalone mesh library. Part of the `rbxslicer-*` reimplementation (see root
`../CLAUDE.md`). Reads binary/ASCII STL, Wavefront
OBJ and STEP files into a flat interleaved triangle-soup `TriangleMesh`, applies a `ModelTransformData` bed
placement to one, and — via `ProjectMeshLoader` — loads geometry for every leaf model in an
`rbxslicer-project` `IProject`. Not part of the `openautomaker-parent` reactor. Inherits
version/plugin management from `rbxslicer-build` (a sibling module — see root CLAUDE.md) and
still builds standalone from this directory, Java 25.

**STEP is read through a native helper.** STEP holds exact surfaces, so `StepMeshReader`
(`read`/`readParts`, the same shape as `ObjMeshReader`; `StepPart(name, mesh)` per solid) runs
`step2mesh` from `rbxslicer-occt` as a subprocess, over pipes (STEP on stdin, mesh on stdout; no file
path is passed and no temp file written, so multi-file STEP external references are not followed).
Package-private `StepHelper` finds it (system
property `rbxslicer.step2mesh.executable`, else the `occt/<classifier>/` classpath resource,
extracted to `~/.rbxslicer/occt/<version>-<classifier>-<hash>/`, the hash from the jar's manifest, together with any DLLs its `libraries` entry lists — on Windows the VC++ runtime, which must sit beside the helper; an extraction missing one is refreshed) and `StepMeshStream` decodes its output. There is
**no Maven dependency** on `rbxslicer-occt` outside the `native` profile, so the default build needs
no native toolchain; without the helper, STEP reads fail with `MeshFormatException` and everything
else works. Units become mm (a conversion, not a remap); colours are not read; tolerances are
0.02 mm / 0.2 rad. The extraction/classifier logic repeats `CuraEngineDistribution`'s.

**3MF is not supported** — deferred; not part of this module's scope yet. It is the format that
would carry objects, materials and printer settings together, which OBJ cannot.

**OBJ material files (`.mtl`) are not read** — `mtllib` is discarded, same as `vn`/`vt`.
`o`/`g`/`usemtl` **are** used, but only by `ObjMeshReader.readParts`, which splits a file into one
`ObjPart` per (object/group name, material) pair; `TriangleMesh` itself still has no material field.
`rbxslicer-ui`'s `ProjectCoordinator#addModelFromFile` turns those parts into a group and maps
material names to extruders. Names are enough for that, and the `.mtl` would not survive a library
import anyway (a `.rbxmlib` stores only the `.obj`). Printer settings have no OBJ counterpart.

**This module never opens a `.rbxproj` archive itself.** `rbxslicer-project` owns the concrete
`IProject`/`IProjectModel`/`IProjectFactory` implementation (`RbxProject`/`RbxProjectModel`/
`RbxProjectFactory` — see that module's CLAUDE.md) and is the only place that touches the ZIP
filesystem; `ProjectMeshLoader` reaches a leaf's bytes exclusively through
`IProjectModel#openContent()`. This module previously carried its own `org.rbxslicer.mesh.project`
package with a concrete `IProject`/`IProjectModel`/`IProjectFactory`/`IModelLoader` implementation
that handed `RbxprojReader` a raw `Path` **inside the open ZIP filesystem** — that was backwards
(a geometry library defining what a project *is*, and reading the archive besides) and has been
removed; ownership moved to `rbxslicer-project`, this module only consumes it now.

`rbxslicer-project`'s own CLAUDE.md notes mesh importers were deliberately left unported
("rbxslicer handles model display differently") — this module is that consumer, built for
`rbxslicer-workflow`'s slice pipeline rather than for interactive UI editing. It has no debug app
and no dependency on `rbxslicer-model` (whose `.rbxmlib` library stores mesh bytes opaquely, with
no geometry parsing anywhere) — this module is the one place in `rbxslicer` that actually parses
triangle geometry.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.mesh`) exports
`org.rbxslicer.mesh` and `org.rbxslicer.mesh.arrange`. `requires transitive org.rbxslicer.project` — `IProject`/`IProjectModel`
appear directly in `ProjectMeshLoader.loadAll`'s own public signature, so downstream consumers need
readability to them too. `requires org.apache.logging.log4j`. No `opens` — nothing here is
`@JsonCreator`-based; `TriangleMesh`/`MeshBounds` are records with no Jackson binding. When adding
a new package or a dependency on a JDK/third-party module, update this file and verify with a real
`mvn -o compile` — IDE diagnostics can disagree with the actual build.

## Build Commands

```bash
cd rbxslicer-mesh
mvn clean install
mvn test
mvn -Dtest=SomeTest test          # single test class
mvn verify -Pnative               # + StepMeshReaderIT against the real step2mesh (rbxslicer-occt installed)
```

No debug app — not requested when this module was created.

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.mesh` | `TriangleMesh` (flat `x,y,z` triangle-soup record — see its javadoc for the axis convention), `MeshBounds`, `StlMeshReader` (binary + ASCII STL, the standard triangle-count-vs-file-length detection heuristic), `ObjMeshReader` (Wavefront OBJ — geometry from `v`/`f`, fan-triangulated; `read` merges everything into one mesh, `readParts` returns an `ObjPart(objectName, materialName, mesh)` per distinct pair of the latest `o`/`g` name and `usemtl` — which persists across `o`/`g` — in first-appearance order, names `null` when never given, no empty parts; every other directive recognised-and-discarded; see "Axis Convention" below for what it deliberately does not do), `ObjPartJoiner` (`joinOpenSurfaces(parts)` — merges parts that share an open edge, i.e. are surfaces of one solid (a painted face, a CAD group per surface), so none is left unsliceable; welds like `MeshSeparator`; closed parts never merge even when touching, a partnerless open part is left alone; a merged part takes its largest member's material and keeps the object name only if all share it. Vertices that differ by rounding are not welded, so such seams stay split), `MeshTransform` (applies a `ModelTransformData` bed placement, staying in the mesh's own local frame), `MeshFormatException`, `ProjectMeshLoader` (`loadAll(IProject)` — walks every leaf model, reading each one's content via `IProjectModel#openContent()` and dispatching to a reader by (lowercased) extension via a small internal switch — no `IModelLoader`-style registry, matching `rbxslicer-project`'s own removal of that seam; unsupported formats or unreachable content are logged at WARN and skipped, keyed by identity in an `IdentityHashMap` since `IProjectModel` has no `equals()`). `MeshSeparator` (`separate(TriangleMesh)` — splits a soup into its connected pieces by welding exactly-equal vertices (`-0.0` = `0.0`, no tolerance) and union-finding triangles that share one; iterative, ordered by each piece's first triangle, triangles copied verbatim so every piece keeps the original frame; a single-piece mesh comes back as the same instance) and `StlMeshWriter` (binary STL, the inverse of `StlMeshReader` — `ProjectCoordinator#addModelFromFile` uses the pair to store each piece of a multi-part import as its own leaf file). Both readers share one API shape: `read(Path)`/`read(byte[])`/`read(InputStream)`, all `throws IOException`, failures as `MeshFormatException` — see `StlMeshReader`'s javadoc for the shape `ObjMeshReader` matches. |
| `org.rbxslicer.mesh.arrange` | `BedArranger.arrange(items, bedWidth, bedDepth, options)` — packs items onto a rectangular bed without overlap or closer than a spacing, using each item's real shadow. Pure geometry (no project/printer types; an `ArrangeItem` is just `id` + projected `xy` triangles + `rotatable`). `ArrangeOptions` (`spacingMm`, `RotationMode` NONE/QUARTER/FINE_15, `Anchor` CENTRE + four corners, `cellMm` default 1), `ArrangeResult` (one `Placement` per item in input order: `placed`, `rotationDeltaDeg` to add to the item's turn, target bounding-box centre; an item that fits nowhere is `placed=false`). Package-private `FootprintMask` rasterises a turned shadow **conservatively** (a cell is set if the shadow covers any of its area, so cells never under-cover the shape) with a 64-way pre-shifted bitset per row, and `OccupancyGrid` takes a placed item's cells plus every cell closer than the spacing (box-to-box distance, so the stored gap is at least the spacing and at most a cell more) — which means a candidate's *own* cells are tested against it, with the spacing paid once, not twice. Items go largest bounding box first, each at the first free spot scanning from the front-left, over the allowed turns, keeping the turn that leaves the packed cluster's bounding box smallest (ties: further front, then left); the cluster is then translated whole to the anchor (never mirrored). Turns are rotations about the origin of the shadow itself (turn is the outermost rotation, `COORDINATES.md`), applied as counter-clockwise `rotationTurn`. Cost is rasterising each item once per allowed turn, so FINE_15 (24 turns) is the slow setting on heavy meshes. Replaces the legacy `openautomaker-base` `Math/packing` bounding-rectangle packer. |

## Axis Convention

See `rbxslicer/COORDINATES.md` for the single authoritative statement of this reactor's
coordinate system — right-handed, `Z`-up: `X` = bed width, `Y` = bed depth, `Z` = height. This is
the same frame `ModelTransformData` places objects in and the same frame CuraEngine expects
internally, so `TriangleMesh` vertices need no conversion anywhere in the pipeline.

`MeshTransform.apply`'s rotation composition (`rotationLean` about `X`, then `rotationTwist` about
`Y`, then `rotationTurn` about `Z`, turn outermost) and each rotation's right-handed sign
convention are pinned in `COORDINATES.md`'s "Rotations" table; `MeshTransformTest` pins the same
cases in code. This deliberately does not match legacy `celtech.modelcontrol.ModelContainer`'s
Y–Z–Y proper-Euler scheme (`openautomaker-core`) — no `.rbxproj` predates this project's format
version (v2), so there was no prior `.rbxproj` transform math to match, and the new scheme was
chosen to give each rotation its own orthogonal axis rather than reusing `Y` for both turn and
twist.

**No reader remaps axes at read time.** `StlMeshReader` reads vertices completely verbatim, and
`ObjMeshReader` does the same — file `X`/`Y`/`Z` become mesh `X`/`Y`/`Z` with no manipulation,
leaving any reorientation to `MeshTransform`'s lean/twist/turn at placement time. This is a
deliberate, module-wide convention, not an oversight: it deliberately does **not** carry over the
legacy, non-rbxslicer `openautomaker-project`'s `ObjImporter`
(`org.openautomaker.project.importer.ObjImporter`), which applies `(x, y, z) -> (x, -z, y)` at
parse time, baking in an assumed Y-up OBJ authoring convention. STL and OBJ are conventionally
authored in different up-axes in the wild (STL de-facto Z-up, matching this reactor's own frame;
OBJ de-facto Y-up, needing a `rotationLean = 90` placement to stand upright) — special-casing one
format's reader to compensate would make the two behave inconsistently for no principled reason,
and a wrong-but-uniform orientation is one lean-rotation away from correct, whereas a baked-in
remap on a file that didn't follow the assumed convention is not recoverable without re-import. If
a future 3MF reader is added, it should follow this same rule.

## Testing

JUnit 5 + AssertJ. `StlMeshReaderTest` covers binary, ASCII, and stream-input cases via a small
in-test fixture builder (`StlFixtures`, hand-assembling the exact byte layout rather than
committing binary blobs to source control) — a single-triangle file of each kind, a
whitespace/case-variant ASCII fixture — and the failure modes (truncated binary, empty ASCII,
non-multiple-of-3 vertex count, content that is neither). `ObjMeshReaderTest`/`ObjFixtures` follow
the same in-code-fixture convention: fan triangulation of a quad/pentagon, negative vertex indices,
`v/vt/vn`-form face tokens, comments/materials/smoothing directives ignored, CRLF line endings,
`\`-continued lines, a leading UTF-8 BOM, and the failure modes (no vertex data, no faces, a face
with fewer than 3 vertices, an out-of-range or zero face index, a malformed vertex/face line). Two
tests there pin cross-cutting decisions rather than just OBJ mechanics:
`mergesEveryObjectAndGroupBlockIntoOneMesh` (every `o`/`g` block contributes to one merged mesh —
deliberately unlike the legacy loader's keep-only-the-first-object behaviour; the `readParts` cases cover the split by object/group and material, name persistence, revisited and face-less names, and that no triangle is lost or duplicated) and
`readsVerticesVerbatimWithoutAxisRemapping` (pins the no-remap rule above against ever being
"fixed" back to the legacy `ObjImporter`'s axis swap). `MeshTransformTest` hand-computes expected
output for translate-only, scale-only, and each of the three rotation axes in isolation (90°/180°
cases where `sin`/`cos` land on exact values), plus one case composing all three.
`ObjPartJoinerTest` covers painted, per-surface, touching-closed, mixed and partnerless cases. `MeshSeparatorTest` (two cubes → 2 pieces, one cube → same instance, vertex-only contact stays connected, `-0.0` welds, pieces reassemble to exactly the input triangles in first-triangle order) and `StlMeshWriterTest` (read-after-write identity, the byte layout, a zero normal for a degenerate triangle) cover the split/write pair. `arrange.BedArrangerTest` drives `BedArranger` only through its public API and replays every placement onto the item's polygons (turn about the origin, then move the bounding-box centre to the target) to measure exact polygon-to-polygon distances: nothing overlaps or comes closer than the spacing and everything stays on the bed (rectangles at 0/90°, and rotated ones at 15° steps); an L-shape holds a block that two bounding rectangles could not fit on the same bed (the reason the footprint is rastered); a quarter turn fits a bar the bed is too shallow for unturned; a non-rotatable item never turns; an oversize item is unplaced while the rest are arranged; the anchor moves the whole cluster without changing its layout; the result is deterministic; 20 items at 15° steps on a full bed run in well under the test's 20 s budget. `ProjectMeshLoaderTest` is the module's proof of concept that geometry loading never touches the
archive directly: `RbxprojWriter.write` then `RbxprojReader.read` (both from `rbxslicer-project`,
using its own `RbxProjectFactory`) produces a loaded leaf whose `sourcePath` is `null`, and
`ProjectMeshLoader.loadAll` still resolves its vertices correctly purely via `openContent()` for
both STL and OBJ leaves in the same project; other cases confirm an unsupported format (e.g.
`.3mf`) is skipped without failing the whole load, and that malformed content in an otherwise
supported format is caught and skipped the same way.

STEP: `StepMeshStreamTest` builds the helper's output by hand; `StepMeshReaderTest` runs a real child
process (`FakeStep2MeshMain`, launched by `FakeStep2Mesh`) and covers extraction from a synthetic
classpath (including the manifest's `libraries` landing beside the helper, a lost one being restored, and a listed one missing from the jar), pipe traffic larger than a pipe buffer, and a helper that exits without reading its input;
`StepMeshReaderIT` (`native` profile) runs the real helper over
`src/test/resources/step/*.step` (written by OpenCASCADE's own writers): closed outward-wound solid,
inch units, curve tolerance, a named and placed assembly, a surface model, non-STEP content.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, no Lombok in this module).
