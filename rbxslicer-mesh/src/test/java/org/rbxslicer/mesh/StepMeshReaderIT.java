package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * {@link StepMeshReader} against the real {@code step2mesh} helper from the classpath natives jar
 * ({@code mvn verify -Pnative}). The fixtures under {@code src/test/resources/step} were written by
 * OpenCASCADE's own STEP writers.
 */
class StepMeshReaderIT
{
	@Test
	void aCubeIsAClosedSolidWithItsNormalsFacingOut() throws IOException
	{
		TriangleMesh mesh = StepMeshReader.read(fixture("cube"));

		assertThat(mesh.triangleCount()).isEqualTo(12);
		assertThat(mesh.bounds()).isEqualTo(new MeshBounds(0, 0, 0, 10, 10, 10));
		// Positive only if every face is wound outward.
		assertThat(volume(mesh)).isCloseTo(1000, within(0.01));
		assertThat(MeshSeparator.separate(mesh)).hasSize(1);
	}

	@Test
	void aFileInInchesComesBackInMillimetres() throws IOException
	{
		// A 10 mm cube written with inch units: its file coordinates are 0.3937.
		assertThat(StepMeshReader.read(fixture("cube-inch")).bounds().maxX()).isCloseTo(10f, within(0.001f));
	}

	@Test
	void curvedSurfacesStayWithinTolerance() throws IOException
	{
		TriangleMesh mesh = StepMeshReader.read(fixture("cylinder"));

		assertThat(mesh.bounds().maxX()).isCloseTo(5f, within(0.02f));
		assertThat(mesh.bounds().maxZ()).isCloseTo(20f, within(0.001f));
		assertThat(volume(mesh)).isCloseTo(Math.PI * 25 * 20, within(10.0));
	}

	@Test
	void anAssemblyIsSplitIntoNamedSolidsWhereTheAssemblyPlacesThem() throws IOException
	{
		List<StepPart> parts = StepMeshReader.readParts(fixture("assembly"));

		assertThat(parts).extracting(StepPart::name).containsExactly("base", "lid");
		assertThat(parts.get(1).mesh().bounds()).isEqualTo(new MeshBounds(0, 0, 20, 10, 10, 22));
	}

	@Test
	void aSurfaceModelStillImports() throws IOException
	{
		assertThat(StepMeshReader.read(fixture("surface")).triangleCount()).isEqualTo(2);
	}

	@Test
	void rejectsContentThatIsNotStep()
	{
		assertThatThrownBy(() -> StepMeshReader.read("not step at all".getBytes()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("STEP");
	}

	private static byte[] fixture(String name) throws IOException
	{
		try (InputStream in = Objects.requireNonNull(StepMeshReaderIT.class.getResourceAsStream("/step/" + name + ".step")))
		{
			return in.readAllBytes();
		}
	}

	private static double volume(TriangleMesh mesh)
	{
		float[] v = mesh.vertices();
		double volume = 0;
		for (int i = 0; i < v.length; i += 9)
			volume += v[i] * ((double) v[i + 4] * v[i + 8] - (double) v[i + 5] * v[i + 7])
					- v[i + 1] * ((double) v[i + 3] * v[i + 8] - (double) v[i + 5] * v[i + 6])
					+ v[i + 2] * ((double) v[i + 3] * v[i + 7] - (double) v[i + 4] * v[i + 6]);
		return volume / 6;
	}
}
