package org.rbxslicer.workflow.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;

/**
 * Pins the material-derived settings: temperatures/flow, the part-cooling fan's precedence
 * (type default, then the material's override, then an explicit profile value), and the surviving
 * legacy ABS raft hack from {@code GCodeGeneratorTask.prepareSettingsForSlicing} (see the class
 * javadoc for line citations).
 */
class MaterialSettingsOverlayTest
{
	@Test
	void perExtruderCarriesDiameterFlowAndTemperatures()
	{
		RbxMaterial pla = material(MaterialType.PLA);

		Map<String, Object> settings = MaterialSettingsOverlay.perExtruder(pla);

		assertThat(settings.get("material_diameter")).isEqualTo(1.75);
		assertThat(settings.get("material_flow")).isEqualTo(100.0);
		assertThat(settings.get("material_print_temperature")).isEqualTo(210.0);
		assertThat(settings.get("material_bed_temperature")).isEqualTo(60.0);
	}

	@Test
	void coolingFollowsTheMaterialsTypeDefault()
	{
		Map<String, Object> pla = new LinkedHashMap<>();
		Map<String, Object> abs = new LinkedHashMap<>();

		MaterialSettingsOverlay.applyCooling(pla, Map.of(), Map.of(), material(MaterialType.PLA));
		MaterialSettingsOverlay.applyCooling(abs, Map.of(), Map.of(), material(MaterialType.ABS));

		// the old blanket profile value (min 60 / max 100) no longer applies to either
		assertThat(pla).containsEntry("cool_fan_enabled", true).containsEntry("cool_fan_speed_min", 100.0)
				.containsEntry("cool_fan_speed_max", 100.0).containsEntry("cool_fan_full_layer", 2);
		assertThat(abs).containsEntry("cool_fan_enabled", true).containsEntry("cool_fan_speed_min", 15.0)
				.containsEntry("cool_fan_speed_max", 40.0).containsEntry("cool_fan_full_layer", 3);
	}

	@Test
	void aMaterialsOwnCoolingOverrideBeatsItsTypeDefault()
	{
		Map<String, Object> perExtruder = new LinkedHashMap<>();
		RbxMaterial tuned = material(MaterialType.ABS).withCooling(false, null, 25, null, 5);

		MaterialSettingsOverlay.applyCooling(perExtruder, Map.of(), Map.of(), tuned);

		assertThat(perExtruder).containsEntry("cool_fan_enabled", false)
				.containsEntry("cool_fan_speed_min", 15.0)   // still inherited
				.containsEntry("cool_fan_speed_max", 25.0)   // overridden
				.containsEntry("cool_fan_full_layer", 5);
	}

	@Test
	void anExplicitProfileValueBeatsTheMaterial()
	{
		Map<String, Object> perExtruder = new LinkedHashMap<>();

		// a global profile setting and a per-extruder one, each for a different key
		MaterialSettingsOverlay.applyCooling(perExtruder, Map.of("cool_fan_speed_max", 20.0),
				Map.of("cool_fan_speed_min", 5.0), material(MaterialType.PLA));

		assertThat(perExtruder).doesNotContainKeys("cool_fan_speed_max", "cool_fan_speed_min")
				.containsEntry("cool_fan_enabled", true).containsEntry("cool_fan_full_layer", 2);
	}

	@Test
	void bridgeFanSpeedIsTheHighestAmongTheLoadedReels()
	{
		Map<String, Object> global = new LinkedHashMap<>();

		// ABS bridges at 60, PLA at 100; a PLA reel on either extruder wins, as legacy's PLA hack did
		MaterialSettingsOverlay.applyBridgeFanSpeed(global, Map.of(), material(MaterialType.ABS), material(MaterialType.PLA));

		assertThat(global).containsEntry("bridge_fan_speed", 100.0);
	}

	@Test
	void bridgeFanSpeedUsesTheOnlyLoadedReel()
	{
		Map<String, Object> global = new LinkedHashMap<>();

		MaterialSettingsOverlay.applyBridgeFanSpeed(global, Map.of(), material(MaterialType.ABS), null);

		assertThat(global).containsEntry("bridge_fan_speed", 60.0);
	}

	@Test
	void bridgeFanSpeedIsLeftAloneWhenTheProfileSetsItOrNoReelIsLoaded()
	{
		Map<String, Object> global = new LinkedHashMap<>();

		MaterialSettingsOverlay.applyBridgeFanSpeed(global, Map.of("bridge_fan_speed", 30.0), material(MaterialType.PLA), null);
		MaterialSettingsOverlay.applyBridgeFanSpeed(global, Map.of(), null, null);

		assertThat(global).isEmpty();
	}

	@Test
	void absOnDraftQualityOverridesRaftSettings()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		MaterialSettingsOverlay.applyAbsRaftHack(global, "draft", material(MaterialType.ABS), null);

		assertThat(global.get("raft_base_line_width")).isEqualTo(1.250);
		assertThat(global.get("raft_airgap")).isEqualTo(0.285);
		assertThat(global.get("raft_interface_layers")).isEqualTo(1);
	}

	@Test
	void absOnNormalQualityOnlyOverridesRaftAirgap()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		MaterialSettingsOverlay.applyAbsRaftHack(global, "normal", material(MaterialType.ABS), null);

		assertThat(global).containsOnly(Map.entry("raft_airgap", 0.4));
	}

	@Test
	void absHackChecksBothExtrudersUnlikeTheLegacyCopyPasteBug()
	{
		// Legacy's normal-quality branch re-checks extruder 0's material twice instead of
		// extruder 1's — see MaterialSettingsOverlay.applyAbsRaftHack's javadoc. This overlay
		// fixes that: ABS on extruder 1 alone must still trigger the hack.
		Map<String, Object> global = new LinkedHashMap<>();
		MaterialSettingsOverlay.applyAbsRaftHack(global, "normal", null, material(MaterialType.ABS));

		assertThat(global.get("raft_airgap")).isEqualTo(0.4);
	}

	@Test
	void fineQualityGetsNoRaftOverrideEvenWithAbs()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		MaterialSettingsOverlay.applyAbsRaftHack(global, "fine", material(MaterialType.ABS), null);

		assertThat(global).isEmpty();
	}

	@Test
	void unityScalarsLeaveSettingsUnchanged()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		Map<String, Object> perExtruder = new LinkedHashMap<>();
		perExtruder.put("speed_infill", 55.0);

		MaterialSettingsOverlay.applyMaterialScalars(global, perExtruder, material(MaterialType.PLA, 1.0f, 1.0f));

		assertThat(perExtruder).containsOnly(Map.entry("speed_infill", 55.0));
	}

	@Test
	void filamentMultiplierScalesEveryFlowLeafReadFromSchemaDefault()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		Map<String, Object> perExtruder = new LinkedHashMap<>();

		MaterialSettingsOverlay.applyMaterialScalars(global, perExtruder, material(MaterialType.ABS, 0.95f, 1.0f));

		// schema default for every flow leaf is 100 (%) — see cura-settings.json. float 0.95f
		// widened to double isn't exactly 0.95, so compare with a tight tolerance.
		assertThat((double) perExtruder.get("wall_0_material_flow")).isCloseTo(95.0, within(1e-4));
		assertThat((double) perExtruder.get("infill_material_flow")).isCloseTo(95.0, within(1e-4));
		assertThat((double) perExtruder.get("support_material_flow")).isCloseTo(95.0, within(1e-4));
		assertThat((double) perExtruder.get("prime_tower_flow")).isCloseTo(95.0, within(1e-4));
		assertThat((double) perExtruder.get("raft_base_flow")).isCloseTo(95.0, within(1e-4));
	}

	@Test
	void filamentMultiplierDoesNotTouchLayerZeroRelativesOrSpeeds()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		Map<String, Object> perExtruder = new LinkedHashMap<>();

		MaterialSettingsOverlay.applyMaterialScalars(global, perExtruder, material(MaterialType.ABS, 0.95f, 1.0f));

		assertThat(perExtruder).doesNotContainKeys("material_flow_layer_0", "wall_0_material_flow_layer_0",
				"speed_wall_0", "speed_infill");
	}

	@Test
	void feedRateMultiplierScalesPrintSpeedsOnlyNotTravelOrJerk()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		Map<String, Object> perExtruder = new LinkedHashMap<>();

		MaterialSettingsOverlay.applyMaterialScalars(global, perExtruder, material(MaterialType.PLA, 1.0f, 1.2f));

		// schema defaults: speed_wall_0=30, speed_infill=60 — see cura-settings.json
		assertThat((double) perExtruder.get("speed_wall_0")).isCloseTo(36.0, within(1e-4));
		assertThat((double) perExtruder.get("speed_infill")).isCloseTo(72.0, within(1e-4));
		assertThat(perExtruder).doesNotContainKeys("speed_travel", "speed_travel_layer_0", "speed_z_hop",
				"machine_max_feedrate_e", "wall_0_material_flow");
	}

	@Test
	void scalesFromAnExistingOverrideRatherThanTheSchemaDefault()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		Map<String, Object> perExtruder = new LinkedHashMap<>();
		perExtruder.put("speed_infill", 40.0); // profile already overrides the schema default of 60

		MaterialSettingsOverlay.applyMaterialScalars(global, perExtruder, material(MaterialType.PLA, 1.0f, 0.5f));

		assertThat(perExtruder.get("speed_infill")).isEqualTo(20.0);
	}

	@Test
	void fallsBackToGlobalWhenNoPerExtruderOverrideExists()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		global.put("speed_infill", 80.0); // e.g. from the resolved profile's own global settings
		Map<String, Object> perExtruder = new LinkedHashMap<>();

		MaterialSettingsOverlay.applyMaterialScalars(global, perExtruder, material(MaterialType.PLA, 1.0f, 0.5f));

		assertThat(perExtruder.get("speed_infill")).isEqualTo(40.0);
	}

	private static RbxMaterial material(MaterialType type)
	{
		return material(type, 1.0f, 1.0f);
	}

	private static RbxMaterial material(MaterialType type, float filamentMultiplier, float feedRateMultiplier)
	{
		return new RbxMaterial("id", "name", type, "brand", "category", 1.75f, filamentMultiplier, feedRateMultiplier,
				20, 60, 60, 210, 210, "FFFFFF", 20.0f, 240, false);
	}
}
