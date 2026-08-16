package org.rbxslicer.mesh;

/**
 * A flat interleaved triangle soup — no index buffer, 3 vertices per triangle, {@code x,y,z} per
 * vertex — the exact shape {@code org.rbxslicer.curaengine.arcus.ArcusMesh#vertices()} wants, so
 * a {@link TriangleMesh#vertices()} array can be handed to an {@code ArcusMesh} constructor
 * directly once translated into the engine's own coordinate frame (a workflow-level concern, not
 * this module's — see {@code rbxslicer-workflow}'s settings-assembly package).
 *
 * <p><b>Axis convention:</b> vertices are stored in the same local frame
 * {@code org.rbxslicer.project.data.ModelTransformData} places objects in — {@code X} = bed
 * width, {@code Y} = height ("drop-to-bed" axis), {@code Z} = bed depth (see
 * {@code RBXPROJ_FORMAT.md}'s "Transform fields" table). This is <em>not</em> CuraEngine's own
 * coordinate frame (which is {@code Z}-up) — {@link MeshTransform#apply} stays in this local
 * frame; converting to the engine's frame is the workflow module's job, alongside its other
 * engine-specific adapters.
 *
 * @param vertices flat {@code x,y,z} triples, one per triangle vertex; length is always a
 *        multiple of 9 (3 vertices per triangle, 3 floats per vertex)
 */
public record TriangleMesh(float[] vertices)
{
	public TriangleMesh
	{
		if (vertices.length % 9 != 0)
			throw new IllegalArgumentException(
					"vertices.length must be a multiple of 9 (3 vertices x 3 floats per triangle), got " + vertices.length);
	}

	public int triangleCount()
	{
		return vertices.length / 9;
	}

	public MeshBounds bounds()
	{
		return MeshBounds.of(vertices);
	}
}
