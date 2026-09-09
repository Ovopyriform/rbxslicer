package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StlMeshReaderTest
{
	private static final float[] TRIANGLE = { 0, 0, 0, 1, 0, 0, 0, 1, 0 };

	@Test
	void readsASingleTriangleBinaryStl() throws Exception
	{
		TriangleMesh mesh = StlMeshReader.read(StlFixtures.binary(TRIANGLE));

		assertThat(mesh.triangleCount()).isEqualTo(1);
		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void readsMultipleTrianglesBinaryStl() throws Exception
	{
		float[] second = { 1, 1, 1, 2, 1, 1, 1, 2, 1 };
		TriangleMesh mesh = StlMeshReader.read(StlFixtures.binary(TRIANGLE, second));

		assertThat(mesh.triangleCount()).isEqualTo(2);
		assertThat(mesh.vertices()).hasSize(18);
		assertThat(mesh.vertices()).startsWith(TRIANGLE);
	}

	@Test
	void readsASingleTriangleAsciiStl() throws Exception
	{
		TriangleMesh mesh = StlMeshReader.read(StlFixtures.ascii("cube", TRIANGLE));

		assertThat(mesh.triangleCount()).isEqualTo(1);
		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void skipsAUtf8BomOnAnAsciiFile() throws Exception
	{
		// A binary triangle-count-vs-length check never applies to this content, so the BOM must
		// survive into the ASCII path without breaking its "solid" prefix check.
		TriangleMesh mesh = StlMeshReader.read(StlFixtures.asciiWithUtf8Bom("cube", TRIANGLE));

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void asciiReadingIsCaseAndWhitespaceTolerant() throws Exception
	{
		String text = "SOLID Test\n  FACET NORMAL 0 0 0\n\t outer loop\n"
				+ "      VERTEX 0 0 0\n      vertex   1   0   0\n      vertex 0 1 0\n"
				+ "    endloop\n  endfacet\nendsolid Test\n";
		TriangleMesh mesh = StlMeshReader.read(text.getBytes(java.nio.charset.StandardCharsets.US_ASCII));

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void readsFromAPathTooViaTheBinaryPath(@TempDir Path tempDir) throws Exception
	{
		Path file = tempDir.resolve("cube.stl");
		java.nio.file.Files.write(file, StlFixtures.binary(TRIANGLE));

		TriangleMesh mesh = StlMeshReader.read(file);

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void readsFromAStreamTooViaTheBinaryPath() throws Exception
	{
		var in = new java.io.ByteArrayInputStream(StlFixtures.binary(TRIANGLE));

		TriangleMesh mesh = StlMeshReader.read(in);

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void computesBoundsOverAllVertices() throws Exception
	{
		float[] second = { -1, -2, -3, 4, 5, 6, 0, 0, 0 };
		TriangleMesh mesh = StlMeshReader.read(StlFixtures.binary(TRIANGLE, second));

		MeshBounds bounds = mesh.bounds();
		assertThat(bounds.minX()).isEqualTo(-1f, within(1e-6f));
		assertThat(bounds.minY()).isEqualTo(-2f, within(1e-6f));
		assertThat(bounds.minZ()).isEqualTo(-3f, within(1e-6f));
		assertThat(bounds.maxX()).isEqualTo(4f, within(1e-6f));
		assertThat(bounds.maxY()).isEqualTo(5f, within(1e-6f));
		assertThat(bounds.maxZ()).isEqualTo(6f, within(1e-6f));
	}

	@Test
	void rejectsATruncatedBinaryFile()
	{
		assertThatThrownBy(() -> StlMeshReader.read(StlFixtures.truncatedBinary()))
				.isInstanceOf(MeshFormatException.class);
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAnAsciiFileWithNoVertices()
	{
		assertThatThrownBy(() -> StlMeshReader.read(StlFixtures.emptyAscii()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("no vertex data");
	}

	@Test
	void rejectsContentThatIsNeitherBinaryNorAscii()
	{
		assertThatThrownBy(() -> StlMeshReader.read(StlFixtures.garbage()))
				.isInstanceOf(MeshFormatException.class);
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAnAsciiFileWithAnIncompleteTriangle()
	{
		byte[] withTwoLooseVertices = ("solid bad\n  facet normal 0 0 0\n    outer loop\n"
				+ "      vertex 0 0 0\n      vertex 1 0 0\n"
				+ "    endloop\n  endfacet\nendsolid bad\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII);

		assertThatThrownBy(() -> StlMeshReader.read(withTwoLooseVertices))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("not a multiple of 3");
	}
}
