package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class ObjPartJoinerTest
{
	/** The six faces of a unit cube, as quads of corner numbers 0..7. */
	private static final int[][] FACES = { { 0, 3, 2, 1 }, { 4, 5, 6, 7 }, { 0, 1, 5, 4 }, { 1, 2, 6, 5 },
			{ 2, 3, 7, 6 }, { 3, 0, 4, 7 } };

	/** Faces {@code from} (inclusive) to {@code to} (exclusive) of a unit cube whose low corner is at {@code x}. */
	private static ObjPart faces(String object, String material, float x, int from, int to)
	{
		float[][] c = { { x, 0, 0 }, { x + 1, 0, 0 }, { x + 1, 1, 0 }, { x, 1, 0 },
				{ x, 0, 1 }, { x + 1, 0, 1 }, { x + 1, 1, 1 }, { x, 1, 1 } };
		float[] out = new float[(to - from) * 18];
		int at = 0;
		for (int f = from; f < to; f++)
			for (int corner : new int[] { 0, 1, 2, 0, 2, 3 })
				for (float v : c[FACES[f][corner]])
					out[at++] = v;
		return new ObjPart(object, material, new TriangleMesh(out));
	}

	private static ObjPart cube(String object, String material, float x)
	{
		return faces(object, material, x, 0, 6);
	}

	@Test
	void aSolidPaintedInTwoMaterialsBecomesOnePartInItsMainMaterial()
	{
		ObjPart lid = faces("box", "red", 0, 0, 1);
		ObjPart rest = faces("box", "blue", 0, 1, 6);

		List<ObjPart> joined = ObjPartJoiner.joinOpenSurfaces(List.of(lid, rest));

		assertThat(joined).hasSize(1);
		assertThat(joined.get(0).objectName()).isEqualTo("box");
		assertThat(joined.get(0).materialName()).isEqualTo("blue");
		assertThat(joined.get(0).mesh().triangleCount()).isEqualTo(12);
	}

	@Test
	void aSolidNamedSurfaceBySurfaceBecomesOneUnnamedPart()
	{
		List<ObjPart> surfaces = new ArrayList<>();
		for (int f = 0; f < 6; f++)
			surfaces.add(faces("face" + f, null, 0, f, f + 1));

		List<ObjPart> joined = ObjPartJoiner.joinOpenSurfaces(surfaces);

		assertThat(joined).hasSize(1);
		assertThat(joined.get(0).objectName()).isNull();
		assertThat(joined.get(0).mesh().triangleCount()).isEqualTo(12);
	}

	@Test
	void closedSolidsStaySeparateEvenWhenTheyTouch()
	{
		List<ObjPart> cubes = List.of(cube("a", "red", 0), cube("b", "blue", 1));

		assertThat(ObjPartJoiner.joinOpenSurfaces(cubes)).containsExactlyElementsOf(cubes);
	}

	@Test
	void onlyThePaintedSolidIsRejoinedAndOrderIsKept()
	{
		ObjPart painted1 = faces("p", "red", 0, 0, 3);
		ObjPart solid = cube("s", "green", 5);
		ObjPart painted2 = faces("p", "blue", 0, 3, 6);

		List<ObjPart> joined = ObjPartJoiner.joinOpenSurfaces(List.of(painted1, solid, painted2));

		assertThat(joined).extracting(ObjPart::objectName).containsExactly("p", "s");
		assertThat(joined.get(0).materialName()).isEqualTo("red"); // equal halves: the first wins
		assertThat(joined.get(1)).isSameAs(solid);
	}

	@Test
	void anOpenSurfaceWithNoPartnerIsLeftAlone()
	{
		List<ObjPart> parts = List.of(faces("sheet", null, 0, 0, 1), cube("c", null, 5));

		assertThat(ObjPartJoiner.joinOpenSurfaces(parts)).containsExactlyElementsOf(parts);
	}
}
