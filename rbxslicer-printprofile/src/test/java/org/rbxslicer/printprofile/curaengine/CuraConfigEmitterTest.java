package org.rbxslicer.printprofile.curaengine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.RbxPrintProfile;

class CuraConfigEmitterTest
{
	@Test
	void copiesSettingsVerbatimByDefault()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("wall_line_count", 3, "layer_height", 0.2), List.of(Map.of("cool_min_speed", 8.0)), Map.of());

		CuraConfig config = CuraConfigEmitter.emit(profile);

		assertThat(config.global()).containsEntry("wall_line_count", 3).containsEntry("layer_height", 0.2);
		assertThat(config.perExtruder()).containsExactly(Map.of("cool_min_speed", 8.0));
	}

	@Test
	void neverEmitsRoboxOnlySettings()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("layer_height", 0.2), List.of(), Map.of("ejectionVolume", List.of(0.8, 0.8)));

		CuraConfig config = CuraConfigEmitter.emit(profile);

		assertThat(config.global()).doesNotContainKey("ejectionVolume");
	}

	@Test
	void computesInfillSparseThicknessFromRoboxLayerCountAndLayerHeight()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("layer_height", 0.2), List.of(), Map.of("infillLayerThickness", 2));

		CuraConfig config = CuraConfigEmitter.emit(profile);

		assertThat(config.global()).containsEntry("infill_sparse_thickness", 0.4);
	}

	@Test
	void computesLayerZeroZOverlapAsHalfTheRaftAirgap()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("raft_airgap", 0.2, "adhesion_type", "skirt"), List.of(), Map.of());

		CuraConfig config = CuraConfigEmitter.emit(profile);

		assertThat(config.global()).containsEntry("layer_0_z_overlap", 0.1);
	}

	@Test
	void suppressesRaftAirgapWhenAdhesionTypeIsNone()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("raft_airgap", 0.2, "adhesion_type", "none"), List.of(), Map.of());

		CuraConfig config = CuraConfigEmitter.emit(profile);

		assertThat(config.global()).doesNotContainKey("raft_airgap");
		assertThat(config.global()).containsEntry("layer_0_z_overlap", 0.1); // still computed, unconditionally
	}

	@Test
	void zeroesSupportDistancesWhenSupportGapDisabled()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("support_z_distance", 0.15, "support_top_distance", 0.2, "support_bottom_distance", 0.2),
				List.of(), Map.of("supportGapEnabled", false));

		CuraConfig config = CuraConfigEmitter.emit(profile);

		assertThat(config.global()).containsEntry("support_z_distance", 0)
				.containsEntry("support_top_distance", 0)
				.containsEntry("support_bottom_distance", 0);
	}

	@Test
	void leavesSupportDistancesAloneWhenSupportGapEnabled()
	{
		RbxPrintProfile profile = new RbxPrintProfile("base", "Base", "RBX01-SM",
				Map.of("support_z_distance", 0.15), List.of(), Map.of("supportGapEnabled", true));

		CuraConfig config = CuraConfigEmitter.emit(profile);

		assertThat(config.global()).containsEntry("support_z_distance", 0.15);
	}

	@Test
	void emitsAConsistentConfigForEveryBundledEffectiveProfile()
	{
		PrintProfileLibraryManager manager = new PrintProfileLibraryManager(null);
		for (String head : List.of("RBX01-SM", "RBX01-DM", "RBX01-S2", "RBXDV-S1", "RBXDV-S3"))
			for (String quality : List.of("draft", "normal", "fine"))
			{
				RbxPrintProfile resolved = manager.resolveEffective(head, quality).orElseThrow();
				CuraConfig config = CuraConfigEmitter.emit(resolved);
				assertThat(config.global()).isNotEmpty();
			}
	}
}
