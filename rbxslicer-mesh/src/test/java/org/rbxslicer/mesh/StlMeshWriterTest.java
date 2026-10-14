package org.rbxslicer.mesh;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StlMeshWriterTest
{
	private static final float[] TWO_TRIANGLES = {
			0, 0, 0, 1, 0, 0, 0, 1, 0,
			2.5f, -3f, 4f, 3.5f, -3f, 4f, 2.5f, -2f, 4.25f };

	@Test
	void readingWhatWasWrittenGivesTheSameVertices() throws IOException
	{
		byte[] stl = StlMeshWriter.toBinary(new TriangleMesh(TWO_TRIANGLES));

		assertThat(StlMeshReader.read(stl).vertices()).containsExactly(TWO_TRIANGLES);
	}

	@Test
	void writesTheDocumentedBinaryLayout()
	{
		byte[] stl = StlMeshWriter.toBinary(new TriangleMesh(TWO_TRIANGLES));

		ByteBuffer buffer = ByteBuffer.wrap(stl).order(ByteOrder.LITTLE_ENDIAN);
		assertThat(stl).hasSize(80 + 4 + 2 * 50);
		assertThat(buffer.getInt(80)).isEqualTo(2);
		// The first triangle lies in the XY plane, wound counter-clockwise: its normal is +Z.
		assertThat(buffer.getFloat(84 + 8)).isEqualTo(1f);
	}

	@Test
	void aDegenerateTriangleGetsAZeroNormal() throws IOException
	{
		byte[] stl = StlMeshWriter.toBinary(new TriangleMesh(new float[] { 0, 0, 0, 1, 1, 1, 2, 2, 2 }));

		ByteBuffer buffer = ByteBuffer.wrap(stl).order(ByteOrder.LITTLE_ENDIAN);
		assertThat(buffer.getFloat(84)).isZero();
		assertThat(buffer.getFloat(88)).isZero();
		assertThat(buffer.getFloat(92)).isZero();
	}

	@Test
	void streamAndPathOverloadsMatchTheByteArray(@TempDir Path dir) throws IOException
	{
		TriangleMesh mesh = new TriangleMesh(TWO_TRIANGLES);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		StlMeshWriter.writeBinary(mesh, out);
		Path file = dir.resolve("m.stl");
		StlMeshWriter.writeBinary(mesh, file);

		assertThat(out.toByteArray()).isEqualTo(StlMeshWriter.toBinary(mesh));
		assertThat(StlMeshReader.read(file).vertices()).containsExactly(TWO_TRIANGLES);
	}
}
