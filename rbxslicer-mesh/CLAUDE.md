# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-mesh`.

## What This Is

Standalone mesh library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Reads binary/ASCII STL files into a
flat interleaved triangle-soup `TriangleMesh`, applies a `ModelTransformData` bed placement to
one, and — via `ProjectMeshLoader` — loads geometry for every leaf model in an `rbxslicer-project`
`IProject`. Not part of the `openautomaker-parent` reactor. Inherits version/plugin management
from `rbxslicer-parent` (a sibling module — see root CLAUDE.md) and still builds standalone from
this directory, Java 25.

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
| `org.rbxslicer.mesh` | `TriangleMesh` (flat `x,y,z` triangle-soup record — see its javadoc for the axis convention), `MeshBounds`, `StlMeshReader` (binary + ASCII STL, the standard triangle-count-vs-file-length detection heuristic, reads from a `Path`, a `byte[]`, or an `InputStream`), `MeshTransform` (applies a `ModelTransformData` bed placement, staying in the mesh's own local frame), `MeshFormatException`, `ProjectMeshLoader` (`loadAll(IProject)` — walks every leaf model, reading each one's content via `IProjectModel#openContent()` and parsing it by extension; unsupported formats or unreachable content are logged at WARN and skipped, keyed by identity in an `IdentityHashMap` since `IProjectModel` has no `equals()`) |

## Axis Convention

`TriangleMesh` and `MeshTransform` stay in the same local frame `ModelTransformData` places
objects in: `X` = bed width, `Y` = height ("drop-to-bed" axis), `Z` = bed depth — see
`rbxslicer-project/RBXPROJ_FORMAT.md`'s "Transform fields" table. This is **not** CuraEngine's own
`Z`-up coordinate frame; converting into that frame (and applying the `mesh_position_x`/`y`
machine-center offset) is `rbxslicer-workflow`'s job, alongside its other engine-specific
adapters — see that module's CLAUDE.md.

`MeshTransform.apply`'s rotation composition order (`rotationTurn` about `Y`, then
`rotationLean` about `X`, then `rotationTwist` about `Y` again) is freshly pinned in this module,
not inherited from a legacy implementation — no `.rbxproj` predates this project's format version
(v2), so there was no prior transform math to match. See the class javadoc for the exact
composition and `MeshTransformTest` for the pinning cases.

## Testing

JUnit 5 + AssertJ. `StlMeshReaderTest` covers binary, ASCII, and stream-input cases via a small
in-test fixture builder (`StlFixtures`, hand-assembling the exact byte layout rather than
committing binary blobs to source control) — a single-triangle file of each kind, a
whitespace/case-variant ASCII fixture — and the failure modes (truncated binary, empty ASCII,
non-multiple-of-3 vertex count, content that is neither). `MeshTransformTest` hand-computes
expected output for translate-only, scale-only, and each of the three rotation axes in isolation
(90°/180° cases where `sin`/`cos` land on exact values), plus one case composing all three.
`ProjectMeshLoaderTest` is the module's proof of concept that geometry loading never touches the
archive directly: `RbxprojWriter.write` then `RbxprojReader.read` (both from `rbxslicer-project`,
using its own `RbxProjectFactory`) produces a loaded leaf whose `sourcePath` is `null`, and
`ProjectMeshLoader.loadAll` still resolves its vertices correctly purely via `openContent()`; a
second case confirms an unsupported format is skipped rather than failing the whole load.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, no Lombok in this module).
