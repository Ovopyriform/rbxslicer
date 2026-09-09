package org.rbxslicer.mesh;

/**
 * Axis-aligned bounding box of a {@link TriangleMesh}, in the same local (X = width, Y = depth,
 * Z = height, right-handed, Z-up) frame the mesh's own vertices are stored in — see
 * {@link TriangleMesh}'s javadoc for the axis convention.
 */
public record MeshBounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ)
{
	public float width()
	{
		return maxX - minX;
	}

	public float depth()
	{
		return maxY - minY;
	}

	public float height()
	{
		return maxZ - minZ;
	}

	/**
	 * Computes the bounding box of {@code vertices} (flat {@code x,y,z} triples).
	 *
	 * @throws IllegalArgumentException if {@code vertices} is empty, or any coordinate is NaN or
	 *         infinite — such a coordinate would otherwise silently drop out of the min/max
	 *         comparisons (NaN comparisons are always false, and infinities always "win") and
	 *         leave the box wrong with no diagnostic
	 */
	public static MeshBounds of(float[] vertices)
	{
		if (vertices.length == 0)
			throw new IllegalArgumentException("Cannot compute bounds of an empty vertex array");

		float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
		float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;

		for (int i = 0; i < vertices.length; i += 3)
		{
			float x = vertices[i];
			float y = vertices[i + 1];
			float z = vertices[i + 2];

			if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z))
				throw new IllegalArgumentException(
						"Non-finite vertex coordinate at index " + i + ": (" + x + ", " + y + ", " + z + ")");

			if (x < minX) minX = x;
			if (y < minY) minY = y;
			if (z < minZ) minZ = z;
			if (x > maxX) maxX = x;
			if (y > maxY) maxY = y;
			if (z > maxZ) maxZ = z;
		}

		return new MeshBounds(minX, minY, minZ, maxX, maxY, maxZ);
	}
}
