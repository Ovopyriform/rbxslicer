# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-mesh`.

## What This Is

Standalone mesh library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Reads binary/ASCII STL and Wavefront
OBJ files into a flat interleaved triangle-soup `TriangleMesh`, applies a `ModelTransformData` bed
placement to one, and — via `ProjectMeshLoader` — loads geometry for every leaf model in an
`rbxslicer-project` `IProject`. Not part of the `openautomaker-parent` reactor. Inherits
version/plugin management from `rbxslicer-parent` (a sibling module — see root CLAUDE.md) and
still builds standalone from this directory, Java 25.

**3MF is not supported** — deferred; not part of this module's scope yet. **OBJ material files
(`.mtl`) are not supported** — `mtllib`/`usemtl` directives are recognised and discarded, same as
`vn`/`vt`. `TriangleMesh` has no material field, and this pipeline's only material-routing concept
is `IProjectModel.getExtruder()` (one int per whole leaf model) — MTL would only become useful
once a multi-material OBJ gets split into several leaf models at import time, and no "import a
model into a project" orchestrator exists anywhere in rbxslicer yet. Adding that later needs no
`rbxslicer-project` schema change: a per-material split can be written out as ordinary temp `.obj`
files and turned into leaves via the existing `IProjectFactory.createModel(Path, String)`.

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

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.mesh`) exports only
`org.rbxslicer.mesh`. `requires transitive org.rbxslicer.project` — `IProject`/`IProjectModel`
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
```

No debug app — not requested when this module was created.

## Package Structure

| Package | Purpose |
|---|---|
| `org.rbxslicer.mesh` | `TriangleMesh` (flat `x,y,z` triangle-soup record — see its javadoc for the axis convention), `MeshBounds`, `StlMeshReader` (binary + ASCII STL, the standard triangle-count-vs-file-length detection heuristic), `ObjMeshReader` (Wavefront OBJ — `v`/`f` only, fan-triangulated, every other directive recognised-and-discarded; see "Axis Convention" below for what it deliberately does not do), `MeshTransform` (applies a `ModelTransformData` bed placement, staying in the mesh's own local frame), `MeshFormatException`, `ProjectMeshLoader` (`loadAll(IProject)` — walks every leaf model, reading each one's content via `IProjectModel#openContent()` and dispatching to a reader by (lowercased) extension via a small internal switch — no `IModelLoader`-style registry, matching `rbxslicer-project`'s own removal of that seam; unsupported formats or unreachable content are logged at WARN and skipped, keyed by identity in an `IdentityHashMap` since `IProjectModel` has no `equals()`). Both readers share one API shape: `read(Path)`/`read(byte[])`/`read(InputStream)`, all `throws IOException`, failures as `MeshFormatException` — see `StlMeshReader`'s javadoc for the shape `ObjMeshReader` matches. |

## Axis Convention

`TriangleMesh` and `MeshTransform` stay in the same local frame `ModelTransformData` places
objects in: `X` = bed width, `Y` = height ("drop-to-bed" axis), `Z` = bed depth — see
`rbxslicer-project/RBXPROJ_FORMAT.md`'s "Transform fields" table. This is **not** CuraEngine's own
`Z`-up coordinate frame; converting into that frame (and applying the `mesh_position_x`/`y`
machine-center offset) is `rbxslicer-workflow`'s job, alongside its other engine-specific
adapters — see that module's CLAUDE.md.

`MeshTransform.apply`'s rotation composition order (`rotationTurn` about `Y`, then
`rotationLean` about `X`, then `rotationTwist` about `Y` again) is freshly pinned in this module,
not inherited from a legacy implementation of *this file format* — no `.rbxproj` predates this
project's format version (v2), so there was no prior `.rbxproj` transform math to match. See the
class javadoc for the exact composition and `MeshTransformTest` for the pinning cases.

**Known divergence:** the turn/lean/twist *concept*, unlike the file format, does have a legacy
precedent — `celtech.modelcontrol.ModelContainer.updateTransformsFromLeanTwistTurnAngles`
(`openautomaker-core`), which rotates Turn and Twist about `Y` (matching this module) but rotates
**Lean about `Z`**, not `X`. This module rotates `rotationLean` about `X` instead — a real
behavioural divergence in the same axis-meaning frame, not a differently-labelled equivalent.
Suspected cause: the legacy code carries the axis as a JavaFX `Rotate`'s `Point3D` field, and this
module (deliberately JavaFX-free) had nothing to port that value from, so the axis was re-derived
from the "lean" name rather than checked against the legacy source. Not yet corrected — see
`MeshTransform`'s class javadoc for the same note, pending a decision on which behaviour is
authoritative going forward.

**No reader remaps axes at read time.** `StlMeshReader` reads vertices completely verbatim, and
`ObjMeshReader` does the same — file `X`/`Y`/`Z` become mesh `X`/`Y`/`Z` with no manipulation,
leaving any reorientation to `MeshTransform`'s turn/lean/twist at placement time. This is a
deliberate, module-wide convention, not an oversight: it deliberately does **not** carry over the
legacy, non-rbxslicer `openautomaker-project`'s `ObjImporter`
(`org.openautomaker.project.importer.ObjImporter`), which applies `(x, y, z) -> (x, -z, y)` at
parse time, baking in an assumed Y-up OBJ authoring convention. STL and OBJ are conventionally
authored in different up-axes in the wild (STL de-facto Z-up, OBJ de-facto Y-up) — special-casing
one format's reader to compensate would make the two behave inconsistently for no principled
reason, and a wrong-but-uniform orientation is one lean-rotation away from correct, whereas a
baked-in remap on a file that didn't follow the assumed convention is not recoverable without
re-import. If a future 3MF reader is added, it should follow this same rule.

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
deliberately unlike the legacy loader's keep-only-the-first-object behaviour) and
`readsVerticesVerbatimWithoutAxisRemapping` (pins the no-remap rule above against ever being
"fixed" back to the legacy `ObjImporter`'s axis swap). `MeshTransformTest` hand-computes expected
output for translate-only, scale-only, and each of the three rotation axes in isolation (90°/180°
cases where `sin`/`cos` land on exact values), plus one case composing all three.
`ProjectMeshLoaderTest` is the module's proof of concept that geometry loading never touches the
archive directly: `RbxprojWriter.write` then `RbxprojReader.read` (both from `rbxslicer-project`,
using its own `RbxProjectFactory`) produces a loaded leaf whose `sourcePath` is `null`, and
`ProjectMeshLoader.loadAll` still resolves its vertices correctly purely via `openContent()` for
both STL and OBJ leaves in the same project; other cases confirm an unsupported format (e.g.
`.step`) is skipped without failing the whole load, and that malformed content in an otherwise
supported format is caught and skipped the same way.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, no Lombok in this module).
