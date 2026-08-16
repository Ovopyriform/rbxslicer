package org.rbxslicer.printprofile;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ProfileValidatorTest
{
	private static Map<String, Object> completeSettings()
	{
		Map<String, Object> settings = new HashMap<>();
		settings.put("wall_line_count", 3);
		settings.put("wall_line_width", 0.4);
		settings.put("layer_height", 0.2);
		settings.put("infill_extruder_nr", 0);
		settings.put("wall_extruder_nr", 0);
		settings.put("support_extruder_nr", 0);
		settings.put("support_interface_extruder_nr", 0);
		return settings;
	}

	private static Map<String, Object> completeRoboxSettings()
	{
		Map<String, Object> robox = new HashMap<>();
		robox.put("firstLayerNozzle", 0);
		robox.put("maxClosesBeforeNozzleReselect", 10);
		robox.put("ejectionVolume", List.of(0.8, 0.8));
		robox.put("partialBMinimum", List.of(50, 50));
		return robox;
	}

	private static RbxPrintProfile profile(Map<String, Object> settings, Map<String, Object> robox)
	{
		return new RbxPrintProfile("base", "Base", "RBX01-SM", settings, List.of(), robox);
	}

	@Test
	void completeResolvedProfileIsValid()
	{
		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(completeSettings(), completeRoboxSettings()));

		assertThat(result.isValid()).isTrue();
		assertThat(result.errors()).isEmpty();
	}

	@Test
	void missingRequiredSettingsKeyIsAnError()
	{
		Map<String, Object> settings = completeSettings();
		settings.remove("layer_height");

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(settings, completeRoboxSettings()));

		assertThat(result.isValid()).isFalse();
		assertThat(result.errors()).anyMatch(e -> e.contains("layer_height"));
	}

	@Test
	void missingRequiredRoboxSettingsKeyIsAnError()
	{
		Map<String, Object> robox = completeRoboxSettings();
		robox.remove("firstLayerNozzle");

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(completeSettings(), robox));

		assertThat(result.isValid()).isFalse();
		assertThat(result.errors()).anyMatch(e -> e.contains("firstLayerNozzle"));
	}

	@Test
	void mismatchedNozzleListLengthsIsAnError()
	{
		Map<String, Object> robox = completeRoboxSettings();
		robox.put("partialBMinimum", List.of(50, 50, 50));

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(completeSettings(), robox));

		assertThat(result.isValid()).isFalse();
		assertThat(result.errors()).anyMatch(e -> e.contains("ejectionVolume") && e.contains("partialBMinimum"));
	}

	@Test
	void unknownCuraSettingKeyIsAWarningNotAnError()
	{
		Map<String, Object> settings = completeSettings();
		settings.put("not_a_real_cura_setting", 1);

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(settings, completeRoboxSettings()));

		assertThat(result.isValid()).isTrue();
		assertThat(result.warnings()).anyMatch(w -> w.contains("not_a_real_cura_setting"));
	}

	@Test
	void unknownKeyInRoboxSettingsIsNotFlagged()
	{
		// roboxSettings is deliberately outside Cura's vocabulary — every key in it is "unknown"
		// to CuraSettingSchema by design, so it must never be warned about.
		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(completeSettings(), completeRoboxSettings()));

		assertThat(result.warnings()).isEmpty();
	}
}
