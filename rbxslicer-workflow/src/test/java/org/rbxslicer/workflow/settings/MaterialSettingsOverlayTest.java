package org.rbxslicer.workflow.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;

/**
 * Pins the two legacy material hacks from
 * {@code GCodeGeneratorTask.prepareSettingsForSlicing} (see the class javadoc for line citations).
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
	void plaOnEitherExtruderForcesFanTo100Percent()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		MaterialSettingsOverlay.applyPlaCoolingHack(global, null, material(MaterialType.PLA));

		assertThat(global.get("cool_fan_enabled")).isEqualTo(true);
		assertThat(global.get("cool_fan_speed_min")).isEqualTo(100.0);
		assertThat(global.get("cool_fan_speed_max")).isEqualTo(100.0);
	}

	@Test
	void nonPlaMaterialsLeaveCoolingSettingsUntouched()
	{
		Map<String, Object> global = new LinkedHashMap<>();
		MaterialSettingsOverlay.applyPlaCoolingHack(global, material(MaterialType.ABS), null);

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

	private static RbxMaterial material(MaterialType type)
	{
		return new RbxMaterial("id", "name", type, "brand", "category", 1.75f, 1.0f, 1.0f,
				20, 60, 60, 210, 210, "FFFFFF", 20.0f, 240, false);
	}
}
