package org.rbxslicer.mesh;

import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Decodes {@code step2mesh}'s output, all little-endian: {@code "RBXM"}, u32 version, u32 part
 * count, then per part u32 name length, UTF-8 name, u32 triangle count and
 * {@code float32[9 * triangle count]}.
 */
final class StepMeshStream
{
	private static final byte[] MAGIC = "RBXM".getBytes(StandardCharsets.US_ASCII);
	private static final int VERSION = 1;
	private static final int BYTES_PER_TRIANGLE = 9 * Float.BYTES;

	private StepMeshStream()
	{
	}

	static List<StepPart> parse(byte[] bytes) throws MeshFormatException
	{
		ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
		try
		{
			for (byte expected : MAGIC)
				if (buffer.get() != expected)
					throw new MeshFormatException("STEP tessellator output is not a mesh stream");
			int version = buffer.getInt();
			if (version != VERSION)
				throw new MeshFormatException("STEP tessellator output is version " + version + ", expected " + VERSION);

			int partCount = buffer.getInt();
			if (partCount <= 0)
				throw new MeshFormatException("STEP file holds no geometry");

			List<StepPart> parts = new ArrayList<>();
			for (int p = 0; p < partCount; p++)
			{
				byte[] name = new byte[checkedLength(buffer, buffer.getInt(), 1)];
				buffer.get(name);

				int triangles = checkedLength(buffer, buffer.getInt(), BYTES_PER_TRIANGLE);
				float[] vertices = new float[triangles * 9];
				for (int i = 0; i < vertices.length; i++)
					vertices[i] = buffer.getFloat();

				String text = new String(name, StandardCharsets.UTF_8);
				parts.add(new StepPart(text.isBlank() ? null : text, new TriangleMesh(vertices)));
			}
			if (buffer.hasRemaining())
				throw new MeshFormatException("STEP tessellator output has trailing data");
			return parts;
		}
		catch (BufferUnderflowException ex)
		{
			throw new MeshFormatException("STEP tessellator output is truncated", ex);
		}
	}

	/** Rejects a count the remaining bytes cannot hold, before anything is allocated for it. */
	private static int checkedLength(ByteBuffer buffer, int count, int bytesEach) throws MeshFormatException
	{
		if (count < 0 || count > buffer.remaining() / bytesEach)
			throw new MeshFormatException("STEP tessellator output is truncated");
		return count;
	}
}
