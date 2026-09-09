package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class MeshBoundsTest
{
	@Test
	void computesBoundsOverAllVertices()
	{
		float[] vertices = { 0, 0, 0, -1, -2, -3, 4, 5, 6 };

		MeshBounds bounds = MeshBounds.of(vertices);

		assertThat(bounds.minX()).isEqualTo(-1f, within(1e-6f));
		assertThat(bounds.minY()).isEqualTo(-2f, within(1e-6f));
		assertThat(bounds.minZ()).isEqualTo(-3f, within(1e-6f));
		assertThat(bounds.maxX()).isEqualTo(4f, within(1e-6f));
		assertThat(bounds.maxY()).isEqualTo(5f, within(1e-6f));
		assertThat(bounds.maxZ()).isEqualTo(6f, within(1e-6f));
	}

	@Test
	void rejectsAnEmptyVertexArray()
	{
		assertThatThrownBy(() -> MeshBounds.of(new float[0]))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("empty");
	}

	@Test
	void rejectsANaNCoordinateInsteadOfSilentlyDroppingItFromTheBox()
	{
		// NaN comparisons are always false, so a plain min/max scan would silently exclude this
		// vertex from the box rather than surfacing the bad data.
		float[] vertices = { 0, 0, 0, Float.NaN, 1, 1 };

		assertThatThrownBy(() -> MeshBounds.of(vertices))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Non-finite");
	}

	@Test
	void rejectsAnInfiniteCoordinate()
	{
		float[] vertices = { 0, 0, 0, Float.POSITIVE_INFINITY, 1, 1 };

		assertThatThrownBy(() -> MeshBounds.of(vertices))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("Non-finite");
	}
}
