package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;
import org.rbxslicer.project.data.ModelTransformData;

/**
 * Pins {@link MeshTransform}'s composition order (scale, then turn/lean/twist rotation, then
 * translate) — see the class javadoc for why this is a freshly-authored convention with no prior
 * implementation to match, and {@code rbxslicer-mesh}'s CLAUDE.md "Axis Convention" section.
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
	void rotationTurn90DegreesRotatesXTowardNegativeZ()
	{
		// rotationTurn is about Y: (1,0,0) -> (0,0,-1)
		TriangleMesh mesh = new TriangleMesh(new float[] { 1, 0, 0, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 1, 1, 1, 90, 0, 0);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(-1f, within(TOLERANCE));
	}

	@Test
	void rotationLean90DegreesRotatesYTowardPositiveZ()
	{
		// rotationLean is about X: (0,1,0) -> (0,0,1)
		TriangleMesh mesh = new TriangleMesh(new float[] { 0, 1, 0, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 90, 0);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(1f, within(TOLERANCE));
	}

	@Test
	void rotationTwistAloneBehavesLikeTurnWhenLeanIsZero()
	{
		// With rotationLean == 0, turn and twist are both plain Y-axis rotations at different
		// points in the composition, so applied alone they produce the same result.
		TriangleMesh mesh = new TriangleMesh(new float[] { 1, 0, 0, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(0, 0, 0, 1, 1, 1, 0, 0, 90);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		assertThat(result.vertices()[0]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(0f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(-1f, within(TOLERANCE));
	}

	@Test
	void composesScaleTurnLeanTwistAndTranslateInDocumentedOrder()
	{
		TriangleMesh mesh = new TriangleMesh(new float[] { 1, 0, 0, 0, 0, 0, 0, 0, 0 });
		ModelTransformData transform = new ModelTransformData(5, 5, 5, 1, 1, 1, 90, 90, 90);

		TriangleMesh result = MeshTransform.apply(mesh, transform);

		// hand-traced in the test class javadoc / plan: (1,0,0) -> turn90 -> (0,0,-1)
		// -> lean90 -> (0,1,0) -> twist90 -> (0,1,0) -> + (5,5,5) -> (5,6,5)
		assertThat(result.vertices()[0]).isEqualTo(5f, within(TOLERANCE));
		assertThat(result.vertices()[1]).isEqualTo(6f, within(TOLERANCE));
		assertThat(result.vertices()[2]).isEqualTo(5f, within(TOLERANCE));
	}
}
