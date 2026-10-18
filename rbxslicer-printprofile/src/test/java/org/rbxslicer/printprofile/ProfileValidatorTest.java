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

	@Test
	void outOfRangeExtruderNrIsAnError()
	{
		// A real migration bug this guard now catches: the legacy RBX01-DM profile shipped a
		// 1-indexed nozzle number (2) straight into a 0-indexed Cura extruder_nr field for a
		// 2-extruder machine (valid indices: 0, 1) — see RBXPRINTPROFILE_FORMAT.md/PORTING_LEDGER.md.
		Map<String, Object> settings = completeSettings();
		settings.put("machine_extruder_count", 2);
		settings.put("wall_extruder_nr", 2);

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(settings, completeRoboxSettings()));

		assertThat(result.isValid()).isFalse();
		assertThat(result.errors()).anyMatch(e -> e.contains("wall_extruder_nr") && e.contains("machine_extruder_count"));
	}

	@Test
	void extrudersEnabledCountWidensTheValidRange()
	{
		// The single-material heads ship machine_extruder_count 1 with extruders_enabled_count 2: the
		// coarse nozzle is a second Cura extruder on the one physical extruder, so index 1 is reachable.
		Map<String, Object> settings = completeSettings();
		settings.put("machine_extruder_count", 1);
		settings.put("extruders_enabled_count", 2);
		settings.put("wall_extruder_nr", 1);

		assertThat(ProfileValidator.validate(profile(settings, completeRoboxSettings())).isValid()).isTrue();

		settings.put("wall_extruder_nr", 2);
		assertThat(ProfileValidator.validate(profile(settings, completeRoboxSettings())).errors())
				.anyMatch(e -> e.contains("wall_extruder_nr"));
	}

	@Test
	void negativeExtruderNrIsAnErrorUnlessOptionalExtruderMinusOne()
	{
		// support_extruder_nr is schema type "extruder" (not "optional_extruder") — -1 is only a
		// valid "unset" sentinel for optional_extruder-typed keys, e.g. infill_extruder_nr.
		Map<String, Object> settings = completeSettings();
		settings.put("machine_extruder_count", 1);
		settings.put("support_extruder_nr", -1);

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(settings, completeRoboxSettings()));

		assertThat(result.isValid()).isFalse();
		assertThat(result.errors()).anyMatch(e -> e.contains("support_extruder_nr"));
	}

	@Test
	void optionalExtruderMinusOneIsValid()
	{
		Map<String, Object> settings = completeSettings();
		settings.put("machine_extruder_count", 1);
		settings.put("infill_extruder_nr", -1);

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(settings, completeRoboxSettings()));

		assertThat(result.isValid()).isTrue();
	}

	@Test
	void firstLayerNozzleOutOfNozzleRangeIsAnError()
	{
		// Real migration bug this guard now catches: the legacy RBX01-DM profile shipped a
		// literal 2 for firstLayerNozzle on a two-nozzle head (valid indices: 0, 1) — see
		// RBXPRINTPROFILE_FORMAT.md/PORTING_LEDGER.md.
		Map<String, Object> robox = completeRoboxSettings();
		robox.put("firstLayerNozzle", 2);

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(completeSettings(), robox));

		assertThat(result.isValid()).isFalse();
		assertThat(result.errors()).anyMatch(e -> e.contains("firstLayerNozzle") && e.contains("nozzle count 2"));
	}

	@Test
	void firstLayerNozzleIsRangeCheckedAgainstAScalarEjectionVolume()
	{
		// Single-nozzle unvalved heads (RBXDV-S1/RBXDV-S3) store ejectionVolume as a bare scalar,
		// not a List — only firstLayerNozzle 0 is valid there.
		Map<String, Object> robox = completeRoboxSettings();
		robox.put("ejectionVolume", 24.6);
		robox.put("partialBMinimum", 50);
		robox.put("firstLayerNozzle", 1);

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(completeSettings(), robox));

		assertThat(result.isValid()).isFalse();
		assertThat(result.errors()).anyMatch(e -> e.contains("firstLayerNozzle") && e.contains("nozzle count 1"));
	}

	/** The old range-check test above passes even if a scalar is wholly rejected — this one can't. */
	@Test
	void aBareScalarEjectionVolumeIsValidForASingleNozzleHead()
	{
		Map<String, Object> robox = completeRoboxSettings();
		robox.put("ejectionVolume", 24.6);
		robox.put("partialBMinimum", 50);
		robox.put("firstLayerNozzle", 0);

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(completeSettings(), robox));

		assertThat(result.errors()).isEmpty();
	}

	@Test
	void aScalarAndAListDisagreeingOnNozzleCountIsRejected()
	{
		Map<String, Object> robox = completeRoboxSettings();
		robox.put("ejectionVolume", 24.6);
		robox.put("partialBMinimum", List.of(50, 50));

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(completeSettings(), robox));

		assertThat(result.errors()).anyMatch(e -> e.contains("1 nozzles but partialBMinimum has 2"));
	}

	@Test
	void everyBundledProfileValidates()
	{
		PrintProfileLibraryManager library = new PrintProfileLibraryManager(null);
		for (String head : List.of("RBX01-DM", "RBX01-S2", "RBX01-SM", "RBXDV-S1", "RBXDV-S3"))
			for (String quality : List.of("draft", "normal", "fine"))
				assertThat(ProfileValidator.validate(library.resolveEffective(head, quality).orElseThrow()).errors())
						.as("%s/%s", head, quality).isEmpty();
	}

	@Test
	void missingMachineExtruderCountSkipsTheRangeCheckEntirely()
	{
		// completeSettings() never sets machine_extruder_count — confirms the existing tests above
		// (all built from it) aren't accidentally exercising this guard.
		Map<String, Object> settings = completeSettings();
		settings.put("wall_extruder_nr", 99);

		ProfileValidator.ValidationResult result = ProfileValidator.validate(profile(settings, completeRoboxSettings()));

		assertThat(result.isValid()).isTrue();
	}

	@Test
	void everyBundledProfilePassesTheExtruderRangeCheck()
	{
		// Regression pin for the RBX01-DM data fix itself: every bundled (headType, id) profile,
		// fully resolved (base + quality delta, matching what a real slice actually validates —
		// see SliceWorkflow.runOrThrow), must pass with no extruder-range errors.
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);
		for (PrintProfileEntry entry : manager.getEntries())
		{
			RbxPrintProfile resolved = manager.resolveEffective(entry.getProfile().getHeadType(), entry.getProfile().getId())
					.orElseThrow();
			ProfileValidator.ValidationResult result = ProfileValidator.validate(resolved);
			assertThat(result.errors())
					.as("profile %s/%s", entry.getProfile().getHeadType(), entry.getProfile().getId())
					.filteredOn(e -> e.contains("extruder_nr"))
					.isEmpty();
		}
	}

	@Test
	void everyBundledProfilePassesTheFirstLayerNozzleRangeCheck()
	{
		// Regression pin for the RBX01-DM firstLayerNozzle data fix: every bundled (headType, id)
		// profile, fully resolved, must pass with no firstLayerNozzle-range errors.
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);
		for (PrintProfileEntry entry : manager.getEntries())
		{
			RbxPrintProfile resolved = manager.resolveEffective(entry.getProfile().getHeadType(), entry.getProfile().getId())
					.orElseThrow();
			ProfileValidator.ValidationResult result = ProfileValidator.validate(resolved);
			assertThat(result.errors())
					.as("profile %s/%s", entry.getProfile().getHeadType(), entry.getProfile().getId())
					.filteredOn(e -> e.contains("firstLayerNozzle"))
					.isEmpty();
		}
	}
}
