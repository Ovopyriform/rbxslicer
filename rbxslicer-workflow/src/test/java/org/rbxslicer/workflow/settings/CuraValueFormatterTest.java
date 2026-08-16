package org.rbxslicer.workflow.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class CuraValueFormatterTest
{
	@Test
	void formatsBooleansAsCanonicalLiterals()
	{
		assertThat(CuraValueFormatter.format("cool_fan_enabled", Boolean.TRUE)).isEqualTo("true");
		assertThat(CuraValueFormatter.format("cool_fan_enabled", Boolean.FALSE)).isEqualTo("false");
	}

	@Test
	void roundsFractionalValuesForIntegerTypedSettings()
	{
		// wall_line_count is schema type "int"
		assertThat(CuraValueFormatter.format("wall_line_count", 2.9)).isEqualTo("3");
		assertThat(CuraValueFormatter.format("wall_line_count", 2)).isEqualTo("2");
	}

	@Test
	void formatsExtruderTypedSettingsAsPlainIntegers()
	{
		// infill_extruder_nr is schema type "optional_extruder"
		assertThat(CuraValueFormatter.format("infill_extruder_nr", 1)).isEqualTo("1");
	}

	@Test
	void formatsFloatsWithoutForcingATrailingDecimalPoint()
	{
		// layer_height is schema type "float"
		assertThat(CuraValueFormatter.format("layer_height", 0.2)).isEqualTo("0.2");
		assertThat(CuraValueFormatter.format("layer_height", 100.0)).isEqualTo("100");
	}

	@Test
	void formatsListsAsCompactBracketedCsv()
	{
		// skirt_line_count-like [int] setting — id itself doesn't matter for list formatting
		assertThat(CuraValueFormatter.format("some_unknown_list_setting", List.of(1, 2, 3))).isEqualTo("[1,2,3]");
	}

	@Test
	void fallsBackToPlainStringForUnknownSettingIds()
	{
		assertThat(CuraValueFormatter.format("totally_unknown_setting", "brim")).isEqualTo("brim");
	}
}
