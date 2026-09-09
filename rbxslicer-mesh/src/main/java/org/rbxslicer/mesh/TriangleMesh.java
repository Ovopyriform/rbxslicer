package org.rbxslicer.mesh;

/**
 * A flat interleaved triangle soup — no index buffer, 3 vertices per triangle, {@code x,y,z} per
 * vertex — the exact shape {@code org.rbxslicer.curaengine.arcus.ArcusMesh#vertices()} wants, so
 * a {@link TriangleMesh#vertices()} array can be handed to an {@code ArcusMesh} constructor
 * directly with no conversion — this frame already <em>is</em> CuraEngine's own frame (see below).
 *
 * <p><b>Axis convention:</b> right-handed, {@code Z}-up. {@code X} = bed width, {@code Y} = bed
 * depth, {@code Z} = height (up) — the same frame
 * {@code org.rbxslicer.project.data.ModelTransformData} places objects in and CuraEngine expects
 * internally. See {@code rbxslicer-parent/COORDINATES.md} for the single authoritative statement
 * of this convention, including the rotation sign conventions {@link MeshTransform#apply} uses.
 *
 * <p><b>Aliasing contract:</b> this record does <em>not</em> defensively copy {@code vertices} —
 * neither in the compact constructor nor in the generated {@link #vertices()} accessor. That's
 * deliberate: it's what makes the zero-copy handoff to {@code ArcusMesh} above possible without an
 * extra full-mesh copy on the hot slice path. The cost is that this "immutable" record is only as
 * immutable as its callers make it — the constructing caller and every holder of an instance share
 * one backing array. A caller that retains the array it passed to the constructor, or mutates the
 * array returned by {@link #vertices()}, corrupts every other holder's view with no error raised
 * anywhere. Treat both the constructor argument and the accessor's return value as if they were
 * copied — don't keep a mutable reference to either — even though nothing enforces that.
 *
 * @param vertices flat {@code x,y,z} triples, one per triangle vertex; length is always a
 *        multiple of 9 (3 vertices per triangle, 3 floats per vertex). Not defensively copied —
 *        see "Aliasing contract" above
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
