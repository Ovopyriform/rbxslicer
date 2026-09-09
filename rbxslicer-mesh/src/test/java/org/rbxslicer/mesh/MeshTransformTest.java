package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * Pins {@link MeshTransform}'s composition order (scale, then lean/twist/turn rotation, then
 * translate) and each rotation's right-handed sense — see the class javadoc and
 * {@code rbxslicer-parent/COORDINATES.md}'s "Rotations" table.
 */
class MeshTransformTest
{
	private static final float TOLERANCE = 1e-5f;

	private static ModelTransformData identity()
	{
		return new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 0);
	}

	@Test
	void identityTransformLeavesVerticesUnchanged()
	{
		TriangleMesh mesh = new TriangleMesh(new float[] { 1, 2, 3, 4, 5, 6, 7, 8, 9 });

		TriangleMesh result = MeshTransform.apply(mesh, identity());

		assertThat(result.vertices()).containsExactly(mesh.vertices());
	}

	@Test
	void translationIsAddedAfterEverythingElse()
	{
		TriangleMesh mesh = new TriangleMesh(new float[] { 1, 2, 3, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(10, 20, 30, 1, 1, 1, 0, 0, 0);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(11f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(22f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(33f, within(TOLERANCE));
	}

	@Test
	void scaleIsPerAxisAboutTheLocalOrigin()
	{
		TriangleMesh mesh = new TriangleMesh(new float[] { 1, 1, 1, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 2, 3, 4, 0, 0, 0);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(2f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(3f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(4f, within(TOLERANCE));
	}

	@Test
	void rotationTurn90DegreesRotatesXTowardPositiveY()
	{
		// rotationTurn is about Z, right-handed: (1,0,0) -> (0,1,0)
		TriangleMesh mesh = new TriangleMesh(new float[] { 1, 0, 0, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 1, 1, 1, 90, 0, 0);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(1f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(0f, within(TOLERANCE));
	}

	@Test
	void rotationLean90DegreesRotatesYTowardPositiveZ()
	{
		// rotationLean is about X, right-handed: (0,1,0) -> (0,0,1)
		TriangleMesh mesh = new TriangleMesh(new float[] { 0, 1, 0, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 90, 0);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(1f, within(TOLERANCE));
	}

	@Test
	void rotationTwist90DegreesRotatesZTowardPositiveX()
	{
		// rotationTwist is about Y, right-handed: (0,0,1) -> (1,0,0)
		TriangleMesh mesh = new TriangleMesh(new float[] { 0, 0, 1, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 90);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(1f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(0f, within(TOLERANCE));
	}

	@Test
	void leanIsAppliedBeforeTwistNotAfter()
	{
		// (0,1,0) under lean90 -> twist90 lands at (1,0,0); the reverse order (twist90 -> lean90)
		// would land at (0,0,1) instead, since twist alone does nothing to a point with x=z=0.
		// This pins the composition order against ever being silently swapped.
		TriangleMesh mesh = new TriangleMesh(new float[] { 0, 1, 0, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 90, 90);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(1f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(0f, within(TOLERANCE));
	}

	@Test
	void turnAloneAlwaysSpinsAboutTheWorldVerticalRegardlessOfLeanAndTwist()
	{
		// Turn is outermost, so a pure Z-axis point is unaffected by turn no matter what lean and
		// twist are set to elsewhere in the same transform — this is what makes turn behave as a
		// flat spin on the build plate rather than a spin about the (possibly-tilted) object axis.
		TriangleMesh mesh = new TriangleMesh(new float[] { 0, 0, 5, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 1, 1, 1, 45, 0, 0);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(5f, within(TOLERANCE));
	}

	@Test
	void composesScaleLeanTwistTurnAndTranslateInDocumentedOrder()
	{
		TriangleMesh mesh = new TriangleMesh(new float[] { 1, 0, 0, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(5, 5, 5, 1, 1, 1, 90, 90, 90);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		// hand-traced: (1,0,0) -> lean90 -> (1,0,0) [x unaffected by lean]
		// -> twist90 -> (0,0,-1) -> turn90 -> (0,0,-1) [z unaffected by turn] -> + (5,5,5) -> (5,5,4)
		assertThat(result.vertices()[0]).isEqualTo(5f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(5f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(4f, within(TOLERANCE));
	}
}
