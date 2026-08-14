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
 * Pins {@link LegacyProfileMigrator}'s output against the real legacy {@code RBX01-DM} Cura 5
 * profile set (committed as a fixture under {@code src/test/resources/legacy/RBX01-DM} — the
 * one head whose base profile carries both live typos), including every defect fix agreed for
 * this migration. See {@code PORTING_LEDGER.md} for the rationale behind each assertion here.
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
	void migratesTheRealLegacyRbx01DmFixtureSet(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		Path legacyDir = Path.of(getClass().getResource("/legacy").toURI());

		LegacyProfileMigrator.Report report = LegacyProfileMigrator.migrate(legacyDir, outputDir);

		assertThat(report.headCount()).isEqualTo(1);
		assertThat(report.profileCount()).isEqualTo(4); // base, draft, normal, fine
		assertThat(report.droppedKeyOccurrences()).isEqualTo(6);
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
	void routesRoboxOnlyKeysAsideRatherThanTranslatingThem(@TempDir Path outputDir) throws IOException, URISyntaxException
	{
		RbxPrintProfile base = migrateAndRead(outputDir, "RBX01-DM", RbxPrintProfile.BASE_PROFILE_ID);

		assertThat(base.getRoboxSettings()).containsKeys(
				"ejectionVolume", "partialBMinimum", "firstLayerNozzle", "maxClosesBeforeNozzleReselect",
				"supportGapEnabled", "infillLayerThickness", "supportInfillLayerThickness");
		assertThat(base.getSettings()).doesNotContainKeys("ejectionVolume", "partialBMinimum");
	}

	private static RbxPrintProfile migrateAndRead(Path outputDir, String headType, String id) throws IOException, URISyntaxException
	{
		Path legacyDir = Path.of(LegacyProfileMigratorTest.class.getResource("/legacy").toURI());
		LegacyProfileMigrator.migrate(legacyDir, outputDir);
		return RbxPrintProfileCodec.read(outputDir.resolve(headType).resolve(id + ".rbxprintprofile"));
	}
}
