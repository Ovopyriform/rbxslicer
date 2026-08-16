package org.rbxslicer.postprocessor.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/**
 * Confirms the settings-record boundary validates eagerly (§19 decision 4 of
 * {@code GCODE_POSTPROCESSING.md}) rather than deferring to a defensive check deep inside
 * tool-assignment logic — the fix for the legacy unguarded-unbox bug (ledger row B-07) starts
 * here.
 */
class PostProcessorSettingsTest
{
	@Test
	void nozzleCountIsImplicitlyTheListSize()
	{
		PostProcessorSettings settings = new PostProcessorSettings(
				2, 0.4f, 0, 0, 0, 1, 1, false, false, false, 0.2f, 5,
				List.of(new NozzleSettings(0.8f, 0.5f), new NozzleSettings(0.8f, 0.5f)),
				Optional.of("1"), Optional.of("0.5"));

		assertThat(settings.nozzles()).hasSize(2);
		assertThat(settings.nozzle(1).ejectionVolumeMm3()).isEqualTo(0.8f);
	}

	@Test
	void rejectsEmptyNozzleList()
	{
		assertThatThrownBy(() -> new PostProcessorSettings(
				1, 0.4f, 0, 0, 0, 0, 0, false, false, false, 0.2f, 5, List.of(),
				Optional.empty(), Optional.empty()))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
