package org.rbxslicer.mesh.arrange;

import java.util.List;

import org.rbxslicer.mesh.TriangleMesh;

/**
 * One thing to place on the bed: the shadow it casts on the build plate, as it is placed now.
 *
 * <p>Like {@link TriangleMesh}, this record does not defensively copy {@code xy}.
 *
 * @param id        the caller's own key for the item, echoed back on its {@link ArrangeResult.Placement}
 * @param xy        the item's triangles projected onto the bed, flat {@code x,y} per vertex, 6 floats
 *                  per triangle, in bed millimetres (see {@link #of})
 * @param rotatable whether the item may be turned; {@code false} keeps its turn whatever
 *                  {@link ArrangeOptions#rotation()} says
 */
public record ArrangeItem(String id, float[] xy, boolean rotatable)
{
	public ArrangeItem
	{
		if (xy.length == 0 || xy.length % 6 != 0)
			throw new IllegalArgumentException("xy must hold whole triangles (6 floats each), got " + xy.length);
	}

	/**
	 * An item shadowed by the union of {@code placedMeshes} — meshes already carrying their full world
	 * placement, so a group passes each of its parts.
	 *
	 * @throws IllegalArgumentException if there are no triangles, or a coordinate is NaN or infinite
	 */
	public static ArrangeItem of(String id, boolean rotatable, List<TriangleMesh> placedMeshes)
	{
		int triangles = 0;
		for (TriangleMesh mesh : placedMeshes)
			triangles += mesh.triangleCount();
		float[] xy = new float[triangles * 6];
		int at = 0;
		for (TriangleMesh mesh : placedMeshes)
		{
			float[] v = mesh.vertices();
			for (int i = 0; i < v.length; i += 3)
			{
				if (!Float.isFinite(v[i]) || !Float.isFinite(v[i + 1]))
					throw new IllegalArgumentException("Non-finite vertex coordinate in item '" + id + "'");
				xy[at++] = v[i];
				xy[at++] = v[i + 1];
			}
		}
		return new ArrangeItem(id, xy, rotatable);
	}
}
