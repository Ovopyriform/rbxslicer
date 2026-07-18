package org.rbxslicer.printer.protocol.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * Verifies {@link EnumStringConverter} round-trips the full valid range, including values that
 * encode to a byte &gt;= 0x80 — UTF-8 would previously mangle those into U+FFFD on decode.
 */
class EnumStringConverterTest
{
	@Test
	void roundTrips_lowValue()
	{
		assertThat(EnumStringConverter.stringToInt(EnumStringConverter.intToString(0))).isEqualTo(0);
	}

	@Test
	void roundTrips_valueAboveAsciiRange()
	{
		// 130 + 65 = 195 (0xC3) — a byte >= 0x80, which UTF-8 cannot decode back to a single byte.
		int value = 130;
		String encoded = EnumStringConverter.intToString(value);
		assertThat(EnumStringConverter.stringToInt(encoded)).isEqualTo(value);
	}

	@Test
	void roundTrips_maxValidValue()
	{
		int max = 255 - 65; // largest intVal whose encoded byte still fits in 0-255
		String encoded = EnumStringConverter.intToString(max);
		assertThat(EnumStringConverter.stringToInt(encoded)).isEqualTo(max);
	}

	@Test
	void intToString_outOfRange_throws()
	{
		assertThatThrownBy(() -> EnumStringConverter.intToString(256 - 65))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
