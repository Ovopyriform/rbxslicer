package org.rbxslicer.printprofile.migrate;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.printprofile.RbxPrintProfileCodec;

/**
 * Pins {@link LegacyProfileMigrator}'s output against real legacy Cura 5 profile sets, committed
 * as fixtures under {@code src/test/resources/legacy}: {@code RBX01-DM} (the head whose base
 * profile carries both live typos and an out-of-range nozzle/extruder index) and {@code RBX01-SM}
 * (a single-extruder head, whose {@code Draft.roboxprofile} carries an out-of-range extruder
 * index of its own), including every defect fix agreed for this migration. See
 * {@code PORTING_LEDGER.md} for the rationale behind each assertion here.
 *
 * <p>This is a targeted regression test against real legacy input, not a byte-diff against the
 * legacy Java pipeline's own output — standing up {@code AbstractSlicerConfigWriter}'s Guice
 * wiring (and working around its unconditional {@code slicerType} NPE) was judged disproportionate
 * to what it would add over directly pinning the migrator's documented, hand-traced translation
 * table against the real source files.
 */
class LegacyProfileMigratorTest
{
	@Test
	void migratesTheRealLegacyFixtureSet(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		Path legacyDir = Path.of(getClass().getResource("/legacy").toURI());

		LegacyProfileMigrator.Report report = LegacyProfileMigrator.migrate(legacyDir, outputDir);

		assertThat(report.headCount()).isEqualTo(2); // RBX01-DM, RBX01-SM
		assertThat(report.profileCount()).isEqualTo(6); // DM: base, draft, normal, fine; SM: base, draft
		// 12 genuinely-dead keys, plus the 9 material-owned fan keys across the two fixture heads
		assertThat(report.droppedKeyOccurrences()).isEqualTo(21);
		assertThat(report.unmappedKeys()).isEmpty();
	}

	@Test
	void fixesTheTwoLiveTyposInTheRbx01DmBaseProfile(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		RbxPrintProfile base = migrateAndRead(outputDir, "RBX01-DM", RbxPrintProfile.BASE_PROFILE_ID);

		assertThat(base.getSettings()).containsEntry("speed_print", 30.0);    // was the typo "spped_print"
		assertThat(base.getSettings()).containsEntry("speed_wall_x", 20.0);  // was "innerPerimeterSpeed_mm_pers"
	}

	@Test
	void computesInitialLayerLineWidthFactorFromFirstLayerExtrusionWidth(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		RbxPrintProfile base = migrateAndRead(outputDir, "RBX01-DM", RbxPrintProfile.BASE_PROFILE_ID);

		// firstLayerExtrusionWidth_mm=0.6, perimeterExtrusionWidth_mm=0.4 -> wall_line_width=0.4
		// -> factor = round(0.6 / 0.4 * 100) = 150
		assertThat(base.getSettings()).containsEntry("initial_layer_line_width_factor", 150);
	}

	@Test
	void formatsSupportPatternAngleAsACuraAngleList(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		RbxPrintProfile base = migrateAndRead(outputDir, "RBX01-DM", RbxPrintProfile.BASE_PROFILE_ID);

		assertThat(base.getSettings()).containsEntry("support_infill_angles", "[0]");
	}

	@Test
	void dropsTheMaterialOwnedFanKeysRatherThanTranslatingThem(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		RbxPrintProfile base = migrateAndRead(outputDir, "RBX01-DM", RbxPrintProfile.BASE_PROFILE_ID);

		// the fan now follows the loaded material (rbxslicer-material's MaterialCooling), so a head's
		// base profile must not pin one value for every plastic
		assertThat(base.getSettings()).doesNotContainKeys("cool_fan_enabled", "cool_fan_speed_min",
				"cool_fan_speed_max", "bridge_fan_speed", "cool_fan_full_layer");
		// the layer-time / slow-down half of cooling stays with the profile
		assertThat(base.getSettings()).containsKey("cool_min_layer_time_fan_speed_max");
	}

	@Test
	void routesRoboxOnlyKeysAsideRatherThanTranslatingThem(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		RbxPrintProfile base = migrateAndRead(outputDir, "RBX01-DM", RbxPrintProfile.BASE_PROFILE_ID);

		assertThat(base.getRoboxSettings()).containsKeys(
				"ejectionVolume", "partialBMinimum", "firstLayerNozzle", "maxClosesBeforeNozzleReselect",
				"supportGapEnabled", "infillLayerThickness", "supportInfillLayerThickness");
		assertThat(base.getSettings()).doesNotContainKeys("ejectionVolume", "partialBMinimum");
	}

	@Test
	void clampsOutOfRangeFirstLayerNozzleToZero(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		// The real legacy RBX01-DM base profile carries firstLayerNozzle=2 on a two-nozzle head
		// (valid indices: 0, 1) — legacy's own runtime clamp resets an out-of-range value to 0
		// (NozzleAssignmentUtilities.java:304-312), so the migrator now reproduces that here
		// rather than carrying the out-of-range value through verbatim.
		RbxPrintProfile base = migrateAndRead(outputDir, "RBX01-DM", RbxPrintProfile.BASE_PROFILE_ID);

		assertThat(base.getRoboxSettings()).containsEntry("firstLayerNozzle", 0);
	}

	@Test
	void clampsModelMaterialExtruderIndicesIntoRange(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		// perimeterNozzle=2/fillNozzle=2/... map straight to wall_extruder_nr=2/infill_extruder_nr=2/...
		// on a machine_extruder_count=2 head (valid Cura extruder indices: 0, 1) — model material
		// is extruder 1, not 2.
		RbxPrintProfile base = migrateAndRead(outputDir, "RBX01-DM", RbxPrintProfile.BASE_PROFILE_ID);

		assertThat(base.getSettings()).containsEntry("wall_extruder_nr", 1);
		assertThat(base.getSettings()).containsEntry("infill_extruder_nr", 1);
		// support stays on extruder 0, untouched by the clamp
		assertThat(base.getSettings()).containsEntry("support_extruder_nr", 0);
	}

	@Test
	void clampsEveryExtruderIndexToZeroOnASingleExtruderHead(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		// RBX01-SM has a single Cura extruder (machine_extruder_count=1) despite two physical
		// nozzles, so every *_extruder_nr must be 0. Draft.roboxprofile's perimeterNozzle=1 maps
		// to wall_extruder_nr=1 before clamping — the delta has no machine_extruder_count of its
		// own, so this proves the clamp picks up the limit derived from the head's base.
		RbxPrintProfile draft = migrateAndRead(outputDir, "RBX01-SM", "draft");

		assertThat(draft.getSettings()).containsEntry("wall_extruder_nr", 0);
	}

	private static RbxPrintProfile migrateAndRead(Path outputDir, String headType, String id) throws IOException, URISyntaxException
	{
		Path legacyDir = Path.of(LegacyProfileMigratorTest.class.getResource("/legacy").toURI());
		LegacyProfileMigrator.migrate(legacyDir, outputDir);
		return RbxPrintProfileCodec.read(outputDir.resolve(headType).resolve(id + ".rbxprintprofile"));
	}
}
