package org.rbxslicer.mesh;

import org.rbxslicer.project.data.ModelTransformData;

/**
 * Applies a {@link ModelTransformData} bed placement to a {@link TriangleMesh}, staying in the
 * mesh's own local frame — see {@link TriangleMesh}'s javadoc for the {@code X}=width,
 * {@code Y}=height, {@code Z}=depth axis convention this shares with
 * {@code ModelTransformData} (per {@code RBXPROJ_FORMAT.md}'s "Transform fields" table).
 *
 * <p><b>Composition order</b> (freshly pinned here — no prior implementation of this
 * <em>file format</em>'s transform exists to match, since no {@code .rbxproj} predates this
 * project's format version; see {@code rbxslicer-project}'s CLAUDE.md): scale about the local
 * origin, then rotate about the local origin, then translate. Rotation itself composes in the
 * order the three fields are named — {@code rotationTurn} (about {@code Y}), then
 * {@code rotationLean} (about {@code X}), then {@code rotationTwist} (about {@code Y} again,
 * post-lean) — each applied to the already-transformed vertex, matching the turntable/lean/twist
 * gizmo order the field names describe. All three are right-handed rotations, angles in degrees.
 *
 * <p><b>Known divergence from the legacy gizmo:</b> although no prior implementation of this
 * *file format* exists, the turn/lean/twist *concept* itself is not new — it is ported from the
 * legacy, JavaFX-based {@code celtech.modelcontrol.ModelContainer}
 * ({@code updateTransformsFromLeanTwistTurnAngles}, in {@code openautomaker-core}), which applies
 * Turn and Twist about {@code Y} (matching this class) but applies **Lean about {@code Z}**, not
 * {@code X}. This class rotates {@code rotationLean} about {@code X} instead. The two frames agree
 * on axis meaning ({@code X}=width, {@code Y}=height, {@code Z}=depth — see {@link TriangleMesh}'s
 * javadoc), so this is a real behavioural divergence, not just a differently-labelled equivalent
 * rotation. Likely cause: the legacy code expresses each rotation as a
 * {@code javafx.scene.transform.Rotate} with an explicit {@code Point3D} axis field, which this
 * (deliberately JavaFX-free, per the root CLAUDE.md) module had no such object to port from —
 * the axis appears to have been re-derived from the "lean" name (intuitively a tilt about the
 * horizontal {@code X} axis) rather than checked against the legacy source. Not corrected here
 * pending a decision on which behaviour is authoritative going forward; see
 * {@code rbxslicer-mesh/CLAUDE.md}'s "Axis Convention" section for the same note.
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

			// rotationLean: about X — legacy ModelContainer rotates Lean about Z instead; see class javadoc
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
