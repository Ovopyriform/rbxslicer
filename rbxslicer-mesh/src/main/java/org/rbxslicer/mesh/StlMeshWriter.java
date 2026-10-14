package org.rbxslicer.mesh;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes a {@link TriangleMesh} as a binary STL — the inverse of {@link StlMeshReader}: an 80-byte
 * header, a little-endian {@code uint32} triangle count, then 50 bytes per triangle (a facet
 * normal, 3 vertices, a zero attribute byte count). Vertices and winding are written exactly as
 * held, no axis remapping, so {@code StlMeshReader.read(write(m))} gives back {@code m}.
 *
 * <p>The facet normal is computed from the winding (zero for a degenerate triangle) — readers,
 * including this module's, ignore it, but other tools may not.
 */
public final class StlMeshWriter
{
	private static final int HEADER_BYTES = 80;
	private static final int TRIANGLE_BYTES = 50;

	private StlMeshWriter()
	{
	}

	public static void writeBinary(TriangleMesh mesh, Path path) throws IOException
	{
		Files.write(path, toBinary(mesh));
	}

	/** @param out not closed by this method */
	public static void writeBinary(TriangleMesh mesh, OutputStream out) throws IOException
	{
		out.write(toBinary(mesh));
	}

	public static byte[] toBinary(TriangleMesh mesh)
	{
		float[] v = mesh.vertices();
		int triangleCount = mesh.triangleCount();
		ByteBuffer buffer = ByteBuffer.allocate(HEADER_BYTES + 4 + triangleCount * TRIANGLE_BYTES)
				.order(ByteOrder.LITTLE_ENDIAN);
		buffer.position(HEADER_BYTES); // header, left zero-filled
		buffer.putInt(triangleCount);
		for (int t = 0; t < triangleCount; t++)
		{
			int o = t * 9;
			double ux = v[o + 3] - v[o], uy = v[o + 4] - v[o + 1], uz = v[o + 5] - v[o + 2];
			double wx = v[o + 6] - v[o], wy = v[o + 7] - v[o + 1], wz = v[o + 8] - v[o + 2];
			double nx = uy * wz - uz * wy, ny = uz * wx - ux * wz, nz = ux * wy - uy * wx;
			double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
			if (length > 0)
			{
				nx /= length;
				ny /= length;
				nz /= length;
			}
			else
			{
				nx = ny = nz = 0;
			}
			buffer.putFloat((float) nx).putFloat((float) ny).putFloat((float) nz);
			for (int i = 0; i < 9; i++)
				buffer.putFloat(v[o + i]);
			buffer.putShort((short) 0);
		}
		return buffer.array();
	}
}
