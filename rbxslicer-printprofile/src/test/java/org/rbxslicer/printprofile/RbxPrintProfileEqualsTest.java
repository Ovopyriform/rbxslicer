package org.rbxslicer.printprofile;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * {@link RbxPrintProfile#equals(Object)}/{@link RbxPrintProfile#hashCode()} back gcode staleness
 * detection — comparing a freshly resolved profile against one cached on disk from a prior slice.
 */
class RbxPrintProfileEqualsTest
{
	private static RbxPrintProfile sample()
	{
		return new RbxPrintProfile("base", "RBX01-SM Base", "RBX01-SM",
				Map.of("wall_line_count", 3, "z_seam_type", "sharpest_corner"),
				List.of(Map.of("wall_line_width", 0.35)),
				Map.of("ejectionVolume", List.of(0.8, 0.8)));
	}

	@Test
	void equalWhenAllSixFieldsMatch()
	{
		assertThat(sample()).isEqualTo(sample());
		assertThat(sample()).hasSameHashCodeAs(sample());
	}

	@Test
	void unequalWhenASettingsValueDiffers()
	{
		RbxPrintProfile a = sample();
		RbxPrintProfile b = new RbxPrintProfile("base", "RBX01-SM Base", "RBX01-SM",
				Map.of("wall_line_count", 4, "z_seam_type", "sharpest_corner"),
				List.of(Map.of("wall_line_width", 0.35)),
				Map.of("ejectionVolume", List.of(0.8, 0.8)));

		assertThat(a).isNotEqualTo(b);
	}

	@Test
	void unequalWhenIdDiffers()
	{
		RbxPrintProfile a = sample();
		RbxPrintProfile b = a.copy("other", "Other");

		assertThat(a).isNotEqualTo(b);
	}
}
