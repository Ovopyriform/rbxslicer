package org.rbxslicer.printprofile.postprocessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.RbxPrintProfile;

class PostProcessorSettingsAdapterTest
{
	@Test
	void buildsPostProcessorSettingsFromAResolvedProfile()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);
		RbxPrintProfile resolved = manager.resolveEffective("RBX01-SM", "normal").orElseThrow();

		PostProcessorSettings settings = PostProcessorSettingsAdapter.toPostProcessorSettings(resolved);

		assertThat(settings.numberOfPerimeters()).isEqualTo(3);
		assertThat(settings.layerHeightMm()).isEqualTo(0.2f);
		assertThat(settings.maxClosesBeforeNozzleReselect()).isEqualTo(10);
		assertThat(settings.nozzles()).hasSize(2);
		assertThat(settings.spiralPrint()).isFalse();
	}

	/** RBXDV-S1/S3 are single-nozzle, unvalved: legacy stored one bare number, not a per-nozzle list. */
	@Test
	void buildsASingleNozzleSettingsFromTheBundledUnvalvedHeads()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);

		for (String head : List.of("RBXDV-S1", "RBXDV-S3"))
		{
			PostProcessorSettings settings = PostProcessorSettingsAdapter.toPostProcessorSettings(
					manager.resolveEffective(head, "normal").orElseThrow());

			assertThat(settings.nozzles()).as(head).hasSize(1);
			assertThat(settings.nozzle(0).ejectionVolumeMm3()).as(head).isGreaterThan(0f);
			assertThat(settings.nozzle(0).partialBMinimum()).as(head).isEqualTo(0.5f);
		}
	}

	@Test
	void readsSpiralPrintFromMagicSpiralizeSetting()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("wall_line_count", 3, "wall_line_width", 0.35, "infill_extruder_nr", 0,
						"wall_extruder_nr", 0, "support_extruder_nr", 0, "support_interface_extruder_nr", 0,
						"layer_height", 0.2, "magic_spiralize", true),
				List.of(),
				Map.of("firstLayerNozzle", 0, "maxClosesBeforeNozzleReselect", 10,
						"ejectionVolume", List.of(0.8), "partialBMinimum", List.of(50)));

		PostProcessorSettings settings = PostProcessorSettingsAdapter.toPostProcessorSettings(profile);

		assertThat(settings.spiralPrint()).isTrue();
	}

	@Test
	void convertsPartialBMinimumFromPercentToFraction()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("wall_line_count", 3, "wall_line_width", 0.35, "infill_extruder_nr", 0,
						"wall_extruder_nr", 0, "support_extruder_nr", 0, "support_interface_extruder_nr", 0,
						"layer_height", 0.2),
				List.of(),
				Map.of("firstLayerNozzle", 0, "maxClosesBeforeNozzleReselect", 10,
						"ejectionVolume", List.of(0.8, 0.6), "partialBMinimum", List.of(50, 25)));

		PostProcessorSettings settings = PostProcessorSettingsAdapter.toPostProcessorSettings(profile);

		assertThat(settings.nozzle(0).partialBMinimum()).isEqualTo(0.5f);
		assertThat(settings.nozzle(1).partialBMinimum()).isEqualTo(0.25f);
		assertThat(settings.nozzle(0).ejectionVolumeMm3()).isEqualTo(0.8f);
	}

	@Test
	void missingRequiredRoboxSettingFailsLoud()
	{
		RbxPrintProfile incomplete = new RbxPrintProfile("base", "Base", "RBX01-SM", Map.of(), List.of(), Map.of());

		assertThatThrownBy(() -> PostProcessorSettingsAdapter.toPostProcessorSettings(incomplete))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("ejectionVolume");
	}

	@Test
	void missingRequiredCuraSettingFailsLoud()
	{
		RbxPrintProfile incomplete = new RbxPrintProfile("base", "Base", "RBX01-SM", Map.of(), List.of(),
				Map.of("ejectionVolume", List.of(0.8), "partialBMinimum", List.of(50)));

		assertThatThrownBy(() -> PostProcessorSettingsAdapter.toPostProcessorSettings(incomplete))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("wall_line_count");
	}

	@Test
	void mismatchedNozzleVectorLengthsFailsLoud()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("wall_line_count", 3, "wall_line_width", 0.35, "infill_extruder_nr", 0,
						"wall_extruder_nr", 0, "support_extruder_nr", 0, "support_interface_extruder_nr", 0,
						"layer_height", 0.2),
				List.of(),
				Map.of("firstLayerNozzle", 0, "maxClosesBeforeNozzleReselect", 10,
						"ejectionVolume", List.of(0.8, 0.6), "partialBMinimum", List.of(50)));

		assertThatThrownBy(() -> PostProcessorSettingsAdapter.toPostProcessorSettings(profile))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("nozzles");
	}
}
