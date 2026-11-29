package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ObjMeshReaderTest
{
	private static final float[] TRIANGLE = { 0, 0, 0, 1, 0, 0, 0, 1, 0 };

	@Test
	void readsASingleTriangle() throws Exception
	{
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.singleTriangle());

		assertThat(mesh.triangleCount()).isEqualTo(1);
		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void fanTriangulatesAQuadIntoTwoTriangles() throws Exception
	{
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.quad());

		assertThat(mesh.triangleCount()).isEqualTo(2);
		assertThat(mesh.vertices()).containsExactly(
				0, 0, 0, 1, 0, 0, 1, 1, 0, // v0, v1, v2
				0, 0, 0, 1, 1, 0, 0, 1, 0); // v0, v2, v3
	}

	@Test
	void fanTriangulatesAPentagonIntoThreeTriangles() throws Exception
	{
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.pentagon());

		assertThat(mesh.triangleCount()).isEqualTo(3);
	}

	@Test
	void mergesEveryObjectAndGroupBlockIntoOneMesh() throws Exception
	{
		// Pins the multi-object merge decision — deliberately different from the legacy
		// ObjImporter, which split each o/g block into its own mesh and kept only the first.
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.twoObjectBlocks());

		assertThat(mesh.triangleCount()).isEqualTo(2);
		assertThat(mesh.vertices()).containsExactly(
				0, 0, 0, 1, 0, 0, 0, 1, 0, // "top" block's triangle
				0, 0, 1, 1, 0, 1, 0, 1, 1); // "bottom" block's triangle
	}

	@Test
	void resolvesNegativeVertexIndices() throws Exception
	{
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.withNegativeIndices());

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void ignoresTextureAndNormalIndicesInFaceTokens() throws Exception
	{
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.withFaceAttributes());

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void ignoresCommentsMaterialsAndSmoothingDirectivesAndHandlesCrlf() throws Exception
	{
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.withNoise());

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void handlesLineContinuations() throws Exception
	{
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.withLineContinuation());

		assertThat(mesh.triangleCount()).isEqualTo(2);
		assertThat(mesh.vertices()).containsExactly(
				0, 0, 0, 1, 0, 0, 1, 1, 0,
				0, 0, 0, 1, 1, 0, 0, 1, 0);
	}

	@Test
	void tabSeparatedDirectivesAreRecognised() throws Exception
	{
		// v/f detection must not depend on a literal single space after the directive letter.
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.withTabs());

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void skipsAUtf8Bom() throws Exception
	{
		TriangleMesh mesh = ObjMeshReader.read(ObjFixtures.withBom());

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void readsVerticesVerbatimWithoutAxisRemapping() throws Exception
	{
		// Pins the no-remap convention against ever being "fixed" back to legacy ObjImporter's
		// (x, y, z) -> (x, -z, y) swap — see this class's javadoc and rbxslicer-mesh's CLAUDE.md.
		byte[] obj = ObjFixtures.obj("v 1 2 3\nv 4 5 6\nv 7 8 9\nf 1 2 3\n");

		TriangleMesh mesh = ObjMeshReader.read(obj);

		assertThat(mesh.vertices()).containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9);
	}

	@Test
	void readsFromAPathToo(@TempDir Path tempDir) throws Exception
	{
		Path file = tempDir.resolve("part.obj");
		Files.write(file, ObjFixtures.singleTriangle());

		TriangleMesh mesh = ObjMeshReader.read(file);

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void readsFromAStreamToo() throws Exception
	{
		var in = new ByteArrayInputStream(ObjFixtures.singleTriangle());

		TriangleMesh mesh = ObjMeshReader.read(in);

		assertThat(mesh.vertices()).containsExactly(TRIANGLE);
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAFileWithNoVertexData()
	{
		assertThatThrownBy(() -> ObjMeshReader.read(ObjFixtures.noVertexData()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("no vertex data");
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAFileWithNoFaces()
	{
		assertThatThrownBy(() -> ObjMeshReader.read(ObjFixtures.noFaces()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("no faces");
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAFaceWithFewerThanThreeVertices()
	{
		assertThatThrownBy(() -> ObjMeshReader.read(ObjFixtures.faceWithTwoVertices()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("fewer than 3 vertices");
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAFaceIndexBeyondTheVertexTable()
	{
		assertThatThrownBy(() -> ObjMeshReader.read(ObjFixtures.faceIndexOutOfRange()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("references vertex 4");
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAZeroFaceIndex()
	{
		assertThatThrownBy(() -> ObjMeshReader.read(ObjFixtures.zeroFaceIndex()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("references vertex 0");
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAMalformedVertexLine()
	{
		assertThatThrownBy(() -> ObjMeshReader.read(ObjFixtures.malformedVertexLine()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("Malformed OBJ vertex line");
	}

	@SuppressWarnings("null")
	@Test
	void rejectsAMalformedFaceIndexToken()
	{
		assertThatThrownBy(() -> ObjMeshReader.read(ObjFixtures.malformedFaceIndexToken()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("Malformed OBJ face line");
	}

	/** Four one-vertex-apart triangles' worth of vertices; face {@code n} below is {@code f 1 2 n+2}. */
	private static final String VERTICES = "v 0 0 0\nv 1 0 0\nv 0 1 0\nv 0 2 0\nv 0 3 0\nv 0 4 0\n";

	private static float[] face(int n)
	{
		return new float[] { 0, 0, 0, 1, 0, 0, 0, n, 0 };
	}

	private static List<ObjPart> parts(String body) throws Exception
	{
		return ObjMeshReader.readParts(ObjFixtures.obj(VERTICES + body));
	}

	@Test
	void splitsByObjectName() throws Exception
	{
		List<ObjPart> parts = parts("o top\nf 1 2 3\no bottom part\nf 1 2 4\n");

		assertThat(parts).extracting(ObjPart::objectName).containsExactly("top", "bottom part");
		assertThat(parts).extracting(ObjPart::materialName).containsOnlyNulls();
		assertThat(parts.get(0).mesh().vertices()).containsExactly(face(1));
		assertThat(parts.get(1).mesh().vertices()).containsExactly(face(2));
	}

	@Test
	void splitsByGroupNameToo() throws Exception
	{
		assertThat(parts("g a\nf 1 2 3\ng b\nf 1 2 4\n")).extracting(ObjPart::objectName).containsExactly("a", "b");
	}

	@Test
	void aMaterialChangeWithinAnObjectStartsAnotherPart() throws Exception
	{
		List<ObjPart> parts = parts("o x\nusemtl red\nf 1 2 3\nusemtl blue\nf 1 2 4\n");

		assertThat(parts).extracting(ObjPart::objectName).containsExactly("x", "x");
		assertThat(parts).extracting(ObjPart::materialName).containsExactly("red", "blue");
	}

	@Test
	void aMaterialStaysInForceAcrossObjects() throws Exception
	{
		assertThat(parts("usemtl red\no a\nf 1 2 3\no b\nf 1 2 4\n"))
				.extracting(ObjPart::materialName).containsExactly("red", "red");
	}

	@Test
	void aRevisitedPartCollectsItsFacesInOneOrderedByFirstAppearance() throws Exception
	{
		List<ObjPart> parts = parts("o a\nf 1 2 3\no b\nf 1 2 4\no a\nf 1 2 5\n");

		assertThat(parts).extracting(ObjPart::objectName).containsExactly("a", "b");
		assertThat(parts.get(0).mesh().triangleCount()).isEqualTo(2);
		assertThat(parts.get(0).mesh().vertices()).startsWith(face(1)).endsWith(face(3));
	}

	@Test
	void aNameWithNoFacesIsNotAPart() throws Exception
	{
		assertThat(parts("o empty\no full\nf 1 2 3\n")).extracting(ObjPart::objectName).containsExactly("full");
	}

	@Test
	void aFileNamingNothingIsOnePartEqualToTheMergedMesh() throws Exception
	{
		List<ObjPart> parts = ObjMeshReader.readParts(ObjFixtures.quad());

		assertThat(parts).hasSize(1);
		assertThat(parts.get(0).objectName()).isNull();
		assertThat(parts.get(0).materialName()).isNull();
		assertThat(parts.get(0).mesh().vertices()).containsExactly(ObjMeshReader.read(ObjFixtures.quad()).vertices());
	}

	@Test
	void everyTriangleLandsInExactlyOnePartAcrossManyFaces() throws Exception
	{
		// 150 quads (300 triangles) alternating between two materials — past the reader's initial buffers
		StringBuilder body = new StringBuilder();
		for (int i = 0; i < 150; i++)
			body.append("usemtl m").append(i % 2).append("\nf 1 2 3 4\n");

		List<ObjPart> parts = parts(body.toString());

		assertThat(parts).extracting(p -> p.mesh().triangleCount()).containsExactly(150, 150);
		assertThat(ObjMeshReader.read(ObjFixtures.obj(VERTICES + body)).triangleCount()).isEqualTo(300);
	}

	@Test
	void faceIndicesStayFileGlobalAcrossParts() throws Exception
	{
		List<ObjPart> parts = ObjMeshReader.readParts(ObjFixtures.obj("o a\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\no b\nf -3 -2 -1\n"));

		assertThat(parts.get(1).mesh().vertices()).containsExactly(TRIANGLE);
	}

	@SuppressWarnings("null")
	@Test
	void readPartsRejectsWhatReadRejects()
	{
		assertThatThrownBy(() -> ObjMeshReader.readParts(ObjFixtures.noFaces()))
				.isInstanceOf(MeshFormatException.class)
				.hasMessageContaining("no faces");
	}
}
