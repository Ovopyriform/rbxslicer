package org.rbxslicer.mesh;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StepMeshStreamTest
{
	private static final float[] TRIANGLE = { 0, 0, 0, 1, 0, 0, 0, 1, 0 };

	@Test
	void readsEveryPartWithItsUtf8Name() throws Exception
	{
		List<StepPart> parts = StepMeshStream.parse(stream("RBXM", 1, "Gehäuse", ""));

		assertThat(parts).extracting(StepPart::name).containsExactly("Gehäuse", null);
		assertThat(parts.get(0).mesh().vertices()).containsExactly(TRIANGLE);
	}

	@Test
	void rejectsAnythingThatIsNotThisStream()
	{
		assertRejected(stream("NOPE", 1, "a"));
		assertRejected(stream("RBXM", 2, "a"));
		assertRejected(stream("RBXM", 1));
	}

	@Test
	void rejectsATruncatedOrOverlongStream()
	{
		byte[] whole = stream("RBXM", 1, "a");

		assertRejected(Arrays.copyOf(whole, whole.length - 1));
		assertRejected(Arrays.copyOf(whole, whole.length + 1));
		assertRejected(new byte[0]);
	}

	@Test
	void rejectsACountThatTheBytesCannotHoldWithoutAllocatingForIt()
	{
		byte[] huge = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
				.put("RBXM".getBytes(StandardCharsets.US_ASCII)).putInt(1).putInt(1).putInt(0).putInt(Integer.MAX_VALUE)
				.array();

		assertRejected(huge);
	}

	private static void assertRejected(byte[] bytes)
	{
		assertThatThrownBy(() -> StepMeshStream.parse(bytes)).isInstanceOf(MeshFormatException.class);
	}

	/** A stream of one-triangle parts with the given names. */
	private static byte[] stream(String magic, int version, String... names)
	{
		ByteBuffer out = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
		out.put(magic.getBytes(StandardCharsets.US_ASCII)).putInt(version).putInt(names.length);
		for (String name : names)
		{
			byte[] encoded = name.getBytes(StandardCharsets.UTF_8);
			out.putInt(encoded.length).put(encoded).putInt(1);
			for (float value : TRIANGLE)
				out.putFloat(value);
		}
		return Arrays.copyOf(out.array(), out.position());
	}
}
