package org.rbxslicer.printprofile;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The legacy app layered Robox's own tuned print defaults (bridging on, no support towers, plain
 * travel motion, ...) under every profile; the distilled upstream Cura schema's defaults differ,
 * and a bundled profile that doesn't say otherwise silently inherits them. These pin that the
 * legacy values are what every head's effective profile carries — see {@code PORTING_LEDGER.md}
 * "Legacy default layers restored" for the per-key decisions.
 */
class RoboxPrintDefaultsTest
{
	private static final List<String> HEADS = List.of("RBX01-DM", "RBX01-S2", "RBX01-SM", "RBXDV-S1", "RBXDV-S3");
	private static final List<String> QUALITIES = List.of("draft", "normal", "fine");

	private final PrintProfileLibraryManager library = new PrintProfileLibraryManager(null);

	private Map<String, Object> effective(String head, String quality)
	{
		return library.resolveEffective(head, quality).orElseThrow().getSettings();
	}

	@Test
	void everyHeadAndQualityCarriesRoboxBridgingAndTravelDefaults()
	{
		for (String head : HEADS)
			for (String quality : QUALITIES)
			{
				Map<String, Object> settings = effective(head, quality);
				String where = head + "/" + quality;

				// bridging is on (the schema default is off) with legacy's flow ramp
				assertThat(settings).as(where).containsEntry("bridge_settings_enabled", true);
				assertThat(((Number) settings.get("bridge_skin_material_flow_3")).doubleValue()).as(where).isEqualTo(70.0);
				assertThat(((Number) settings.get("bridge_fan_speed_2")).doubleValue()).as(where).isEqualTo(100.0);
				// plain travel motion and wall ordering
				assertThat(settings).as(where).containsEntry("infill_before_walls", false)
						.containsEntry("acceleration_travel_enabled", false)
						.containsEntry("jerk_travel_enabled", false);
				assertThat(((Number) settings.get("retraction_min_travel")).doubleValue()).as(where).isEqualTo(0.5);
			}
	}

	/**
	 * Fan speed belongs to the material ({@code rbxslicer-material}'s {@code MaterialCooling}); a
	 * head profile that still carried it would beat the material, because a profile value wins.
	 */
	@Test
	void noBundledProfileCarriesAMaterialOwnedFanSetting()
	{
		List<String> materialOwned = List.of("cool_fan_enabled", "cool_fan_speed_min", "cool_fan_speed_max",
				"bridge_fan_speed", "cool_fan_full_layer");

		for (String head : HEADS)
			for (String quality : QUALITIES)
			{
				var profile = library.resolveEffective(head, quality).orElseThrow();
				String where = head + "/" + quality;

				assertThat(profile.getSettings()).as(where).doesNotContainKeys(materialOwned.toArray(String[]::new));
				for (Map<String, Object> extruder : profile.getExtruderSettings())
					assertThat(extruder).as(where + " extruder").doesNotContainKeys(materialOwned.toArray(String[]::new));
			}
	}

	@Test
	void supportDefaultsAreLegacysNotCurasWhenTheUserTurnsSupportOn()
	{
		for (String head : HEADS)
		{
			Map<String, Object> settings = effective(head, "normal");

			assertThat(settings).as(head).containsEntry("support_use_towers", false)
					.containsEntry("support_brim_enable", false)
					.containsEntry("support_interface_pattern", "grid");
			assertThat(((Number) settings.get("support_wall_count")).intValue()).as(head).isZero();
			assertThat(((Number) settings.get("support_offset")).doubleValue()).as(head).isEqualTo(0.2);
		}
	}

	/**
	 * Deliberate deviation from legacy: a one-element angle list points every layer's support lines
	 * the same way, and the {@code lines} pattern leaves each line a separate valve open/close.
	 * Support must alternate direction and be connected (see {@code PORTING_LEDGER.md} "Support
	 * pattern and angles").
	 */
	@Test
	void supportIsConnectedAndAlternatesDirectionEachLayer()
	{
		for (String head : HEADS)
		{
			Map<String, Object> settings = effective(head, "normal");

			assertThat(settings).as(head).containsEntry("support_pattern", "zigzag")
					.containsEntry("support_infill_angles", "[0, 90]");
		}
	}

	/**
	 * Legacy's UI defaults filled the gaps the migrated RBXDV profiles left, so they printed with
	 * legacy's speeds and wall order rather than the engine's. Brim defaults off everywhere (the
	 * profiles default to a skirt).
	 */
	@Test
	void profilesTheMigrationLeftSparseKeepLegacysGapFillers()
	{
		for (String head : List.of("RBXDV-S1", "RBXDV-S3"))
		{
			Map<String, Object> settings = effective(head, "normal");
			assertThat(((Number) settings.get("speed_print")).doubleValue()).as(head).isEqualTo(40.0);
			assertThat(((Number) settings.get("speed_wall_x")).doubleValue()).as(head).isEqualTo(30.0);
		}
		assertThat(effective("RBXDV-S1", "normal")).containsEntry("inset_direction", "outside_in");

		for (String head : HEADS)
		{
			Map<String, Object> settings = effective(head, "normal");
			assertThat(((Number) settings.get("brim_line_count")).intValue()).as(head).isZero();
			assertThat(((Number) settings.get("brim_width")).doubleValue()).as(head).isZero();
		}
	}
}
