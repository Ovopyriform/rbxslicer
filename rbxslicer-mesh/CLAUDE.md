# CLAUDE.md

Guidance for Claude Code when working in `rbxslicer-mesh`.

## What This Is

Standalone mesh library. Part of the `rbxslicer-*` reimplementation (see root
`/Users/chris.henson/Workspaces/openautomaker/CLAUDE.md`). Reads binary/ASCII STL files into a
flat interleaved triangle-soup `TriangleMesh`, applies a `ModelTransformData` bed placement to
one, and — the first implementation anywhere in `rbxslicer` — implements `rbxslicer-project`'s
`IProject`/`IProjectModel`/`IProjectFactory`/`IModelLoader` seams, which until this module existed
had zero implementations, meaning no `.rbxproj` could actually be read or written. Not part of the
`openautomaker-parent` reactor. Inherits version/plugin management from `rbxslicer-parent` (a
sibling module — see root CLAUDE.md) and still builds standalone from this directory, Java 25.

`rbxslicer-project`'s own CLAUDE.md notes mesh importers were deliberately left unported
("rbxslicer handles model display differently") — this module is that consumer, built for
`rbxslicer-workflow`'s slice pipeline rather than for interactive UI editing. It has no debug app
and no dependency on `rbxslicer-model` (whose `.rbxmlib` library stores mesh bytes opaquely, with
no geometry parsing anywhere) — this module is the one place in `rbxslicer` that actually parses
triangle geometry.

**JPMS status:** `src/main/java/module-info.java` (module `org.rbxslicer.mesh`) exports
`org.rbxslicer.mesh` and `org.rbxslicer.mesh.project`. `requires org.rbxslicer.project`
(non-transitive — implementing `IProject`/`IProjectModel`/`IProjectFactory`/`IModelLoader` needs
readability to those types, but nothing in this module's own public API forces a downstream
consumer to get it for free; a caller assembling `MeshProjectFactory` alongside
`RbxprojReader`/`RbxprojWriter` already depends on `rbxslicer-project` directly). `requires
org.apache.logging.log4j`. No `opens` — nothing here is `@JsonCreator`-based; `MeshProjectModel`
implements `IProjectModel` directly with plain getters/setters, and `TriangleMesh`/`MeshBounds`
are records with no Jackson binding. When adding a new package or a dependency on a JDK/
third-party module, update this file and verify with a real `mvn -o compile` — IDE diagnostics
can disagree with the actual build.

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
| `org.rbxslicer.mesh` | `TriangleMesh` (flat `x,y,z` triangle-soup record — see its javadoc for the axis convention), `MeshBounds`, `StlMeshReader` (binary + ASCII STL, the standard triangle-count-vs-file-length detection heuristic), `MeshTransform` (applies a `ModelTransformData` bed placement, staying in the mesh's own local frame), `MeshFormatException` |
| `org.rbxslicer.mesh.project` | `MeshProject implements IProject`, `MeshProjectModel implements IProjectModel` (serves both leaf and group — empty `getChildren()` means leaf), `MeshProjectFactory implements IProjectFactory`, `StlModelLoader implements IModelLoader` (`supports("stl")`), `MeshAccess` (narrows an `IProjectModel` back to its `TriangleMesh` — `IProjectModel` is deliberately geometry-free, so this is the sanctioned way back to the mesh instead of an `instanceof MeshProjectModel` at every call site) |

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

JUnit 5 + AssertJ. `StlMeshReaderTest` covers binary and ASCII cases via a small in-test fixture
builder (`StlFixtures`, hand-assembling the exact byte layout rather than committing binary
blobs to source control) — a single-triangle file of each kind, a whitespace/case-variant ASCII
fixture — and the failure modes (truncated binary, empty ASCII, non-multiple-of-3 vertex count,
content that is neither). `MeshTransformTest` hand-computes
expected output for translate-only, scale-only, and each of the three rotation axes in isolation
(90°/180° cases where `sin`/`cos` land on exact values), plus one case composing all three.
`MeshProjectRoundTripTest` is the module's proof of concept: `RbxprojWriter.write` then
`RbxprojReader.read` (both from `rbxslicer-project`) through `MeshProjectFactory` +
`StlModelLoader`, with real models, a nested group, and content-hash dedup (the same source file
imported twice under two placements resolves to one stored archive entry) — the first time this
round trip has ever been exercised anywhere in `rbxslicer`.

## Style

Follows the conventions in the root CLAUDE.md (tabs, Allman braces, guard clauses, `LOGGER`
field, no Lombok in this module).
