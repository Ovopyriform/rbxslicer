package org.rbxslicer.mesh;

import org.rbxslicer.project.data.ModelTransformData;

/**
 * Applies a {@link ModelTransformData} bed placement to a {@link TriangleMesh}, staying in the
 * mesh's own local frame — see {@link TriangleMesh}'s javadoc for the {@code X}=width,
 * {@code Y}=height, {@code Z}=depth axis convention this shares with
 * {@code ModelTransformData} (per {@code RBXPROJ_FORMAT.md}'s "Transform fields" table).
 *
 * <p><b>Composition order</b> (freshly pinned here — no prior implementation of this format's
 * transform exists to match, since no {@code .rbxproj} predates this project's format version;
 * see {@code rbxslicer-project}'s CLAUDE.md): scale about the local origin, then rotate about the
 * local origin, then translate. Rotation itself composes in the order the three fields are named
 * — {@code rotationTurn} (about {@code Y}), then {@code rotationLean} (about {@code X}), then
 * {@code rotationTwist} (about {@code Y} again, post-lean) — each applied to the
 * already-transformed vertex, matching the turntable/lean/twist gizmo order the field names
 * describe. All three are right-handed rotations, angles in degrees.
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

		double turnRad = Math.toRadians(transform.rotationTurn);
		double leanRad = Math.toRadians(transform.rotationLean);
		double twistRad = Math.toRadians(transform.rotationTwist);

		double turnCos = Math.cos(turnRad), turnSin = Math.sin(turnRad);
		double leanCos = Math.cos(leanRad), leanSin = Math.sin(leanRad);
		double twistCos = Math.cos(twistRad), twistSin = Math.sin(twistRad);

		for (int i = 0; i < source.length; i += 3)
		{
			double x = source[i] * transform.xScale;
			double y = source[i + 1] * transform.yScale;
			double z = source[i + 2] * transform.zScale;

			// rotationTurn: about Y
			double x1 = x * turnCos + z * turnSin;
			double z1 = -x * turnSin + z * turnCos;
			double y1 = y;

			// rotationLean: about X
			double y2 = y1 * leanCos - z1 * leanSin;
			double z2 = y1 * leanSin + z1 * leanCos;
			double x2 = x1;

			// rotationTwist: about Y, post-lean
			double x3 = x2 * twistCos + z2 * twistSin;
			double z3 = -x2 * twistSin + z2 * twistCos;
			double y3 = y2;

			result[i] = (float) (x3 + transform.x);
			result[i + 1] = (float) (y3 + transform.y);
			result[i + 2] = (float) (z3 + transform.z);
		}

		return new TriangleMesh(result);
	}
}
