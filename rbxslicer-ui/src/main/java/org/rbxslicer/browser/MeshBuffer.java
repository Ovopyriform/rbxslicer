package org.rbxslicer.browser;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Packs a {@code rbxslicer-mesh} {@code TriangleMesh}'s flat {@code float[]} vertices into the
 * raw byte layout served by {@link ModelMeshResourceHandler} over {@code app://model-mesh/}.
 *
 * <p>Always little-endian: {@code Float32Array} on the JS side reads platform endianness, and
 * every platform Chromium actually ships on (x86-64, ARM64) is little-endian — so the wire format
 * is fixed at LE rather than negotiated.
 */
final class MeshBuffer
{
	private MeshBuffer() {}

	/** Packs {@code vertices} as consecutive little-endian 32-bit floats, 4 bytes each. */
	static byte[] toLittleEndianFloat32(float[] vertices)
	{
		ByteBuffer buffer = ByteBuffer.allocate(vertices.length * Float.BYTES)
			.order(ByteOrder.LITTLE_ENDIAN);
		for (float v : vertices)
			buffer.putFloat(v);
		return buffer.array();
	}
}
