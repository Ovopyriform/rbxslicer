package org.rbxslicer.browser;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MeshBufferTest
{
	@Test
	void encodesEmptyArrayAsEmptyBytes()
	{
		assertThat(MeshBuffer.toLittleEndianFloat32(new float[0])).isEmpty();
	}

	@Test
	void encodesAsLittleEndianFloat32ExactlyFourBytesPerValue()
	{
		float[] values = { 1.0f, -2.5f, 0.0f, 3.14159f };
		byte[] encoded = MeshBuffer.toLittleEndianFloat32(values);

		assertThat(encoded).hasSize(values.length * Float.BYTES);

		ByteBuffer readBack = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN);
		for (float expected : values)
			assertThat(readBack.getFloat()).isEqualTo(expected);
	}

	@Test
	void roundTripsThroughABigEndianReadFailsAsExpected()
	{
		// Confirms the encoding really is endianness-sensitive — a JS Float32Array on a
		// little-endian platform (every platform Chromium ships on) would misread a
		// big-endian encoding, which is exactly the bug this class exists to avoid.
		float[] values = { 12345.6789f };
		byte[] encoded = MeshBuffer.toLittleEndianFloat32(values);

		float misread = ByteBuffer.wrap(encoded).order(ByteOrder.BIG_ENDIAN).getFloat();
		assertThat(misread).isNotEqualTo(values[0]);
	}
}
