package org.rbxslicer.workflow.settings;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.ProjectProfileCatalog;

class WholePrintNozzleTest
{
	private final PrintHeadLibraryManager heads = new PrintHeadLibraryManager(null);
	private final PrintProfileLibraryManager profiles = new PrintProfileLibraryManager(null);

	private RbxPrintProfile profile(String headType, Map<String, Object> overrides)
	{
		return ProjectProfileCatalog.applyOverrides(profiles.resolveEffective(headType, "normal").orElseThrow(), overrides);
	}

	private RbxPrintHead head(String id)
	{
		return heads.findById(id).orElseThrow();
	}

	@Test
	void aSpiralisedPrintOnASingleMaterialHeadUsesTheChosenWallNozzle()
	{
		RbxPrintProfile coarse = profile("RBX01-SM", Map.of("magic_spiralize", true, "wall_extruder_nr", 1));

		assertThat(WholePrintNozzle.of(coarse, head("RBX01-SM"))).isEqualTo(OptionalInt.of(1));
		assertThat(WholePrintNozzle.of(profile("RBX01-S2", Map.of("magic_spiralize", true, "wall_extruder_nr", 0)),
				head("RBX01-S2"))).isEqualTo(OptionalInt.of(0));
	}

	@Test
	void routingPointsEveryFeatureAndTheFirstLayerAtThatNozzle()
	{
		RbxPrintProfile routed = WholePrintNozzle.route(
				profile("RBX01-SM", Map.of("magic_spiralize", true, "wall_extruder_nr", 1)), head("RBX01-SM"));

		// the profile keeps these at 0 (the fine nozzle) — a bare wall_extruder_nr would print only the wall coarse
		for (String key : new String[] { "wall_extruder_nr", "wall_0_extruder_nr", "wall_x_extruder_nr", "infill_extruder_nr",
				"top_bottom_extruder_nr", "roofing_extruder_nr", "adhesion_extruder_nr", "skirt_brim_extruder_nr",
				"support_extruder_nr", "support_interface_extruder_nr" })
			assertThat(routed.getSettings()).as(key).containsEntry(key, 1);
		assertThat(routed.getRoboxSettings()).containsEntry("firstLayerNozzle", 1);
		// everything else is untouched
		assertThat(routed.getSettings()).containsEntry("magic_spiralize", true);
		assertThat(routed.getRoboxSettings().get("ejectionVolume"))
				.isEqualTo(profiles.resolveEffective("RBX01-SM", "normal").orElseThrow().getRoboxSettings().get("ejectionVolume"));
	}

	@Test
	void aPrintThatIsNotSpiralisedKeepsTheProfilesOwnRouting()
	{
		RbxPrintProfile profile = profile("RBX01-SM", Map.of("wall_extruder_nr", 1));

		assertThat(WholePrintNozzle.of(profile, head("RBX01-SM"))).isEmpty();
		assertThat(WholePrintNozzle.route(profile, head("RBX01-SM"))).isSameAs(profile);
	}

	@Test
	void headsWithoutTwoNozzlesOnOneExtruderAreNeverRerouted()
	{
		// dual material: two nozzles but two extruders, so features follow each model's reel instead
		RbxPrintProfile dual = profile("RBX01-DM", Map.of("magic_spiralize", true, "wall_extruder_nr", 1));
		assertThat(WholePrintNozzle.of(dual, head("RBX01-DM"))).isEmpty();

		RbxPrintProfile single = profile("RBXDV-S3", Map.of("magic_spiralize", true));
		assertThat(WholePrintNozzle.of(single, head("RBXDV-S3"))).isEmpty();
	}

	@Test
	void aNozzleTheHeadDoesNotHaveIsNotRouted()
	{
		RbxPrintProfile profile = profile("RBX01-SM", Map.of("magic_spiralize", true, "wall_extruder_nr", 2));

		assertThat(WholePrintNozzle.of(profile, head("RBX01-SM"))).isEmpty();
	}
}
