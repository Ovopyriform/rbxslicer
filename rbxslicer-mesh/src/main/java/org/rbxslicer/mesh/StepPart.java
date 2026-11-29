package org.rbxslicer.mesh;

/**
 * One solid (or, in a surface model, one shell) of a STEP file, as {@link StepMeshReader#readParts}
 * splits it.
 *
 * @param name the product or instance name the file gives it, or {@code null} when it gives none;
 *        several parts may share a name
 * @param mesh that part's triangles, placed where the assembly puts them
 */
public record StepPart(String name, TriangleMesh mesh)
{
}
