package org.rbxslicer.mesh;

import org.rbxslicer.project.data.ModelTransformData;

/**
 * Applies a {@link ModelTransformData} bed placement to a {@link TriangleMesh}, staying in the
 * mesh's own local frame — see {@link TriangleMesh}'s javadoc for the {@code X}=width,
 * {@code Y}=depth, {@code Z}=height (right-handed, {@code Z}-up) axis convention this shares with
 * {@code ModelTransformData}, and {@code rbxslicer-parent/COORDINATES.md} for the single
 * authoritative statement of it.
 *
 * <p><b>Composition order:</b> scale about the local origin, then rotate about the local origin,
 * then translate. Rotation composes as {@code rotationLean} (about {@code X}), then
 * {@code rotationTwist} (about {@code Y}), then {@code rotationTurn} (about {@code Z}) —
 * turn outermost, so it always behaves as a flat spin about the world vertical regardless of what
 * lean and twist hold. All three are right-handed rotations, angles in degrees. See
 * {@code COORDINATES.md}'s "Rotations" table for the exact per-axis sign convention.
 */
public final class MeshTransform
{
	private MeshTransform()
	{
	}

	public static TriangleMesh apply(TriangleMesh mesh, ModelTransformData transform)
	{
		float[] source = mesh.vertices();
		float[] result = new float[source.length];

		double leanRad = Math.toRadians(transform.rotationLean);
		double twistRad = Math.toRadians(transform.rotationTwist);
		double turnRad = Math.toRadians(transform.rotationTurn);

		double leanCos = Math.cos(leanRad), leanSin = Math.sin(leanRad);
		double twistCos = Math.cos(twistRad), twistSin = Math.sin(twistRad);
		double turnCos = Math.cos(turnRad), turnSin = Math.sin(turnRad);

		for (int i = 0; i < source.length; i += 3)
		{
			double x = source[i] * transform.xScale;
			double y = source[i + 1] * transform.yScale;
			double z = source[i + 2] * transform.zScale;

			// rotationLean: about X, +Y toward +Z
			double y1 = y * leanCos - z * leanSin;
			double z1 = y * leanSin + z * leanCos;
			double x1 = x;

			// rotationTwist: about Y, +Z toward +X
			double z2 = z1 * twistCos - x1 * twistSin;
			double x2 = z1 * twistSin + x1 * twistCos;
			double y2 = y1;

			// rotationTurn: about Z, +X toward +Y
			double x3 = x2 * turnCos - y2 * turnSin;
			double y3 = x2 * turnSin + y2 * turnCos;
			double z3 = z2;

			result[i] = (float) (x3 + transform.x);
			result[i + 1] = (float) (y3 + transform.y);
			result[i + 2] = (float) (z3 + transform.z);
		}

		return new TriangleMesh(result);
	}
}
