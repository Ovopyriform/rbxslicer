package org.rbxslicer.workflow.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DerivedProfileSettingsTest
{
	private static Map<String, Object> global(Object density, Object width, String pattern)
	{
		Map<String, Object> global = new HashMap<>();
		global.put("infill_sparse_density", density);
		global.put("infill_line_width", width);
		global.put("infill_pattern", pattern);
		global.put("wall_line_width", 0.6);
		global.put("wall_line_width_0", 0.4); // schema default
		global.put("wall_line_width_x", 0.4);
		global.put("infill_line_distance", 2.0); // schema default
		return global;
	}

	@Test
	void infillLineDistance_isLineWidthOverDensity_forTheLinesPattern()
	{
		Map<String, Object> global = global(25.0, 0.4, "lines");

		DerivedProfileSettings.apply(global, Map.of());

		assertThat((Double) global.get("infill_line_distance")).isEqualTo(1.6, org.assertj.core.api.Assertions.within(1e-9));
	}

	@Test
	void infillLineDistance_widensAsDensityFalls()
	{
		Map<String, Object> sparse = global(20.0, 0.4, "lines");
		Map<String, Object> dense = global(40.0, 0.4, "lines");

		DerivedProfileSettings.apply(sparse, Map.of());
		DerivedProfileSettings.apply(dense, Map.of());

		assertThat((Double) sparse.get("infill_line_distance")).isGreaterThan((Double) dense.get("infill_line_distance"));
	}

	@Test
	void infillLineDistance_isScaledByThePatternsLinesPerRepeat()
	{
		for (var expected : Map.of("grid", 2.0, "triangles", 3.0, "cubic", 3.0, "tetrahedral", 2.0, "lightning", 1.6, "lines", 1.0, "gyroid", 1.0).entrySet())
		{
			Map<String, Object> global = global(50.0, 0.5, expected.getKey());

			DerivedProfileSettings.apply(global, Map.of());

			assertThat((Double) global.get("infill_line_distance")).as(expected.getKey())
					.isEqualTo(1.0 * expected.getValue(), org.assertj.core.api.Assertions.within(1e-9));
		}
	}

	@Test
	void zeroDensity_meansNoInfill()
	{
		Map<String, Object> global = global(0, 0.4, "lines");

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global.get("infill_line_distance")).isEqualTo(0.0);
	}

	@Test
	void wallWidths_followWallLineWidth()
	{
		Map<String, Object> global = global(20.0, 0.4, "lines");

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global).containsEntry("wall_line_width_0", 0.6).containsEntry("wall_line_width_x", 0.6);
	}

	@Test
	void aProfileThatSetsADerivedKeyItselfWins()
	{
		Map<String, Object> global = global(20.0, 0.4, "lines");
		global.put("wall_line_width_0", 0.5);
		global.put("infill_line_distance", 3.0);

		DerivedProfileSettings.apply(global, Map.of("wall_line_width_0", 0.5, "infill_line_distance", 3.0));

		assertThat(global).containsEntry("wall_line_width_0", 0.5).containsEntry("infill_line_distance", 3.0);
		assertThat(global).containsEntry("wall_line_width_x", 0.6); // the one it didn't set is still derived
	}

	@Test
	void missingInputsLeaveTheDefaultsAlone()
	{
		Map<String, Object> global = new HashMap<>();
		global.put("infill_line_distance", 2.0);

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global).containsExactly(Map.entry("infill_line_distance", 2.0));
	}
}
