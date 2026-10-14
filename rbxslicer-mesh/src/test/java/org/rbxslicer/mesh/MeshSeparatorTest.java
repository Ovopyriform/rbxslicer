package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class MeshSeparatorTest
{
	/** A unit cube from {@code (ox,oy,oz)}: 12 triangles, vertices shared by position like a real shell. */
	private static float[] cube(float ox, float oy, float oz)
	{
		float[][] c = {
				{ ox, oy, oz }, { ox + 1, oy, oz }, { ox + 1, oy + 1, oz }, { ox, oy + 1, oz },
				{ ox, oy, oz + 1 }, { ox + 1, oy, oz + 1 }, { ox + 1, oy + 1, oz + 1 }, { ox, oy + 1, oz + 1 } };
		int[][] faces = {
				{ 0, 2, 1 }, { 0, 3, 2 }, { 4, 5, 6 }, { 4, 6, 7 }, { 0, 1, 5 }, { 0, 5, 4 },
				{ 1, 2, 6 }, { 1, 6, 5 }, { 2, 3, 7 }, { 2, 7, 6 }, { 3, 0, 4 }, { 3, 4, 7 } };
		float[] out = new float[faces.length * 9];
		int i = 0;
		for (int[] face : faces)
			for (int corner : face)
				for (float value : c[corner])
					out[i++] = value;
		return out;
	}

	private static float[] concat(float[]... parts)
	{
		int length = 0;
		for (float[] part : parts)
			length += part.length;
		float[] out = new float[length];
		int at = 0;
		for (float[] part : parts)
		{
			System.arraycopy(part, 0, out, at, part.length);
			at += part.length;
		}
		return out;
	}

	@Test
	void splitsTwoSeparateCubesIntoTwoPieces()
	{
		TriangleMesh mesh = new TriangleMesh(concat(cube(0, 0, 0), cube(5, 0, 0)));

		List<TriangleMesh> pieces = MeshSeparator.separate(mesh);

		assertThat(pieces).hasSize(2);
		assertThat(pieces.get(0).triangleCount()).isEqualTo(12);
		assertThat(pieces.get(0).bounds().maxX()).isEqualTo(1f);
		assertThat(pieces.get(1).bounds().minX()).isEqualTo(5f);
	}

	@Test
	void aSingleShellComesBackAsTheSameInstance()
	{
		TriangleMesh mesh = new TriangleMesh(cube(0, 0, 0));

		List<TriangleMesh> pieces = MeshSeparator.separate(mesh);

		assertThat(pieces).hasSize(1);
		assertThat(pieces.get(0)).isSameAs(mesh);
	}

	@Test
	void trianglesMeetingAtOnlyOneVertexAreOnePiece()
	{
		TriangleMesh mesh = new TriangleMesh(new float[] {
				0, 0, 0, 1, 0, 0, 0, 1, 0,
				0, 0, 0, -1, 0, 0, 0, -1, 0 });

		assertThat(MeshSeparator.separate(mesh)).hasSize(1);
	}

	@Test
	void negativeZeroWeldsToZero()
	{
		TriangleMesh mesh = new TriangleMesh(new float[] {
				0f, 0f, 0f, 1, 0, 0, 0, 1, 0,
				-0f, -0f, -0f, -1, 0, 0, 0, -1, 0 });

		assertThat(MeshSeparator.separate(mesh)).hasSize(1);
	}

	@Test
	void thePiecesTogetherAreExactlyTheInputTriangles()
	{
		float[] a = cube(0, 0, 0);
		float[] b = cube(5, 0, 0);
		float[] c = cube(0, 7, 0);
		// Interleave so the pieces' triangles aren't contiguous in the input.
		float[] soup = new float[a.length * 3];
		for (int t = 0; t < 12; t++)
		{
			System.arraycopy(a, t * 9, soup, (t * 3) * 9, 9);
			System.arraycopy(b, t * 9, soup, (t * 3 + 1) * 9, 9);
			System.arraycopy(c, t * 9, soup, (t * 3 + 2) * 9, 9);
		}

		List<TriangleMesh> pieces = MeshSeparator.separate(new TriangleMesh(soup));

		assertThat(pieces).hasSize(3);
		assertThat(triangles(pieces)).containsExactlyInAnyOrderElementsOf(triangles(List.of(new TriangleMesh(soup))));
		// Ordered by each piece's first triangle in the input: a, then b, then c.
		assertThat(pieces.get(0).vertices()).isEqualTo(a);
		assertThat(pieces.get(1).vertices()).isEqualTo(b);
		assertThat(pieces.get(2).vertices()).isEqualTo(c);
	}

	@Test
	void everyTriangleLooseGivesOnePiecePerTriangle()
	{
		TriangleMesh mesh = new TriangleMesh(new float[] {
				0, 0, 0, 1, 0, 0, 0, 1, 0,
				10, 0, 0, 11, 0, 0, 10, 1, 0 });

		assertThat(MeshSeparator.separate(mesh)).hasSize(2);
	}

	private static List<String> triangles(List<TriangleMesh> meshes)
	{
		List<String> out = new ArrayList<>();
		for (TriangleMesh mesh : meshes)
			for (int t = 0; t < mesh.triangleCount(); t++)
				out.add(Arrays.toString(Arrays.copyOfRange(mesh.vertices(), t * 9, t * 9 + 9)));
		return out;
	}
}
