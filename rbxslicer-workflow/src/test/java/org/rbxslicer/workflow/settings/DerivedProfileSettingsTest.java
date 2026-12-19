package org.rbxslicer.workflow.settings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.RbxPrintProfile;

class DerivedProfileSettingsTest
{
	private static Map<String, Object> global(Object density, Object width, String pattern)
	{
		Map<String, Object> global = new HashMap<>();
		global.put("infill_sparse_density", density);
		global.put("infill_line_width", width);
		global.put("infill_pattern", pattern);
		global.put("wall_line_width", 0.6);
		global.put("wall_line_width_0", 0.4); // schema default
		global.put("wall_line_width_x", 0.4);
		global.put("infill_line_distance", 2.0); // schema default
		return global;
	}

	@Test
	void infillLineDistance_isLineWidthOverDensity_forTheLinesPattern()
	{
		Map<String, Object> global = global(25.0, 0.4, "lines");

		DerivedProfileSettings.apply(global, Map.of());

		assertThat((Double) global.get("infill_line_distance")).isEqualTo(1.6, org.assertj.core.api.Assertions.within(1e-9));
	}

	@Test
	void infillLineDistance_widensAsDensityFalls()
	{
		Map<String, Object> sparse = global(20.0, 0.4, "lines");
		Map<String, Object> dense = global(40.0, 0.4, "lines");

		DerivedProfileSettings.apply(sparse, Map.of());
		DerivedProfileSettings.apply(dense, Map.of());

		assertThat((Double) sparse.get("infill_line_distance")).isGreaterThan((Double) dense.get("infill_line_distance"));
	}

	@Test
	void infillLineDistance_isScaledByThePatternsLinesPerRepeat()
	{
		for (var expected : Map.of("grid", 2.0, "triangles", 3.0, "cubic", 3.0, "tetrahedral", 2.0, "lightning", 1.6, "lines", 1.0, "gyroid", 1.0).entrySet())
		{
			Map<String, Object> global = global(50.0, 0.5, expected.getKey());

			DerivedProfileSettings.apply(global, Map.of());

			assertThat((Double) global.get("infill_line_distance")).as(expected.getKey())
					.isEqualTo(1.0 * expected.getValue(), org.assertj.core.api.Assertions.within(1e-9));
		}
	}

	@Test
	void zeroDensity_meansNoInfill()
	{
		Map<String, Object> global = global(0, 0.4, "lines");

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global.get("infill_line_distance")).isEqualTo(0.0);
	}

	@Test
	void wallWidths_followWallLineWidth()
	{
		Map<String, Object> global = global(20.0, 0.4, "lines");

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global).containsEntry("wall_line_width_0", 0.6).containsEntry("wall_line_width_x", 0.6);
	}

	@Test
	void aProfileThatSetsADerivedKeyItselfWins()
	{
		Map<String, Object> global = global(20.0, 0.4, "lines");
		global.put("wall_line_width_0", 0.5);
		global.put("infill_line_distance", 3.0);

		DerivedProfileSettings.apply(global, Map.of("wall_line_width_0", 0.5, "infill_line_distance", 3.0));

		assertThat(global).containsEntry("wall_line_width_0", 0.5).containsEntry("infill_line_distance", 3.0);
		assertThat(global).containsEntry("wall_line_width_x", 0.6); // the one it didn't set is still derived
	}

	@Test
	void missingInputsLeaveTheDefaultsAlone()
	{
		Map<String, Object> global = new HashMap<>();
		global.put("infill_line_distance", 2.0);

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global).containsExactly(Map.entry("infill_line_distance", 2.0));
	}

	/** Support settings as the global map holds them before derivation: the thickness still at its schema default. */
	private static Map<String, Object> supportShape(Object count, Object width)
	{
		Map<String, Object> global = new HashMap<>();
		global.put("support_wall_count", count);
		global.put("support_line_width", width);
		global.put("support_wall_thickness", 0.4);
		global.put("support_enlarged_wall_thickness", 0.4);
		return global;
	}

	@Test
	void supportWallThicknessIsTheWallCountOfSupportLines()
	{
		Map<String, Object> global = supportShape(2, 0.35);

		DerivedProfileSettings.apply(global, Map.of());

		assertThat((Double) global.get("support_wall_thickness")).isEqualTo(0.7, within(1e-9));
		assertThat(global.get("support_enlarged_wall_thickness")).isEqualTo(global.get("support_wall_thickness"));
	}

	@Test
	void noSupportWallLinesMeansNoSupportWallThickness()
	{
		Map<String, Object> global = supportShape(0, 0.5);

		DerivedProfileSettings.apply(global, Map.of("support_wall_count", 0));

		assertThat(global).containsEntry("support_wall_thickness", 0.0).containsEntry("support_enlarged_wall_thickness", 0.0);
	}

	@Test
	void anOverrideOfTheSupportWallThicknessBeatsTheWallCount()
	{
		Map<String, Object> global = supportShape(1, 0.35);
		global.put("support_wall_thickness", 1.2);

		DerivedProfileSettings.apply(global, Map.of("support_wall_thickness", 1.2));

		assertThat(global).containsEntry("support_wall_thickness", 1.2).containsEntry("support_enlarged_wall_thickness", 1.2);
	}

	/** Every bundled profile leaves the count at Cura's default of one, so supports get one line of wall. */
	@Test
	void everyBundledProfileGivesSupportOneWallOfItsOwnLineWidth()
	{
		PrintProfileLibraryManager library = new PrintProfileLibraryManager(null);
		for (RbxPrintProfile profile : library.getProfiles())
		{
			RbxPrintProfile resolved = library.resolveEffective(profile.getHeadType(), profile.getId()).orElseThrow();
			Map<String, Object> effective = DerivedProfileSettings.effectiveSettings(resolved);

			assertThat(((Number) effective.get("support_wall_thickness")).doubleValue()).as(resolved.getHeadType() + "/" + resolved.getId())
					.isEqualTo(((Number) effective.get("support_line_width")).doubleValue(), within(1e-9));
		}
	}

	/** Support base settings as the global map holds them before derivation: heights and widths at their zero defaults. */
	private static Map<String, Object> supportBaseShape(boolean outerBase, double brimWidth)
	{
		Map<String, Object> global = new HashMap<>();
		global.put("layer_height", 0.15);
		global.put("support_brim_width", 1.2);
		global.put("brim_width", brimWidth);
		global.put("support_outer_brim_enable", outerBase);
		for (String key : new String[] {"support_base_height", "support_inside_base_height", "support_outside_base_height",
				"support_base_width", "support_base_inside_width", "support_base_outside_width"})
			global.put(key, 0);
		return global;
	}

	@Test
	void supportBaseIsOneLayerHigh()
	{
		Map<String, Object> global = supportBaseShape(false, 0.0);

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global).containsEntry("support_inside_base_height", 0.15).containsEntry("support_outside_base_height", 0.15);
	}

	@Test
	void outerSupportBaseFollowsTheAdhesionBrimWidth_butTheInnerOneStaysWithinTheSupportBrim()
	{
		Map<String, Object> global = supportBaseShape(true, 8.0);

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global).containsEntry("support_base_outside_width", 8.0).containsEntry("support_base_inside_width", 1.2);
	}

	@Test
	void theAdhesionBrimWidthDoesNotSizeTheSupportBaseWhileTheOuterBaseIsOff()
	{
		Map<String, Object> global = supportBaseShape(false, 8.0);

		DerivedProfileSettings.apply(global, Map.of());

		assertThat(global).containsEntry("support_base_inside_width", 1.2).containsEntry("support_base_outside_width", 1.2);
	}

	@Test
	void anOverrideOfASupportBaseSizeBeatsTheDerivation()
	{
		Map<String, Object> global = supportBaseShape(true, 0.0);
		global.put("support_outside_base_height", 2.0);
		global.put("support_base_outside_width", 5.0);

		DerivedProfileSettings.apply(global, Map.of("support_outside_base_height", 2.0, "support_base_outside_width", 5.0));

		assertThat(global).containsEntry("support_outside_base_height", 2.0).containsEntry("support_base_outside_width", 5.0);
	}

	/** Without this, switching either support base on in the dialog would print nothing. */
	@Test
	void everyBundledProfileSizesBothSupportBases()
	{
		PrintProfileLibraryManager library = new PrintProfileLibraryManager(null);
		for (RbxPrintProfile profile : library.getProfiles())
		{
			RbxPrintProfile resolved = library.resolveEffective(profile.getHeadType(), profile.getId()).orElseThrow();
			Map<String, Object> effective = new HashMap<>(DerivedProfileSettings.effectiveSettings(resolved));
			String where = resolved.getHeadType() + "/" + resolved.getId();
			// as the dialog's "Enable outer support base" does, then derived again from scratch
			Map<String, Object> explicit = new HashMap<>(resolved.getSettings());
			explicit.put("support_outer_brim_enable", true);
			effective.put("support_outer_brim_enable", true);
			DerivedProfileSettings.apply(effective, explicit);

			for (String side : new String[] {"inside", "outside"})
			{
				assertThat(((Number) effective.get("support_base_" + side + "_width")).doubleValue()).as(where + " " + side).isPositive();
				assertThat(effective.get("support_" + side + "_base_height")).as(where + " " + side).isEqualTo(effective.get("layer_height"));
			}
		}
	}

	/** What a bundled profile leaves in the global map: the parents it sets, the children still at their schema default. */
	private static Map<String, Object> bundledShape()
	{
		Map<String, Object> global = new HashMap<>();
		global.put("speed_print", 30.0);
		global.put("speed_support", 35.0);
		global.put("speed_topbottom", 25.0);
		global.put("speed_wall_0", 20.0);
		global.put("speed_wall_x", 22.0);
		global.put("speed_layer_0", 15.0);
		global.put("speed_travel", 120.0);
		global.put("support_z_distance", 0.15);
		global.put("support_interface_line_width", 0.42);
		global.put("support_interface_pattern", "grid");
		global.put("skin_preshrink", 0.0);
		global.put("expand_skins_expand_distance", 2.8);
		// the schema's literal defaults for the children, which the profile's parents must override
		global.put("speed_support_infill", 60.0);
		global.put("speed_flooring", 25.0);
		global.put("speed_wall_0_roofing", 30.0);
		global.put("speed_wall_x_flooring", 60.0);
		global.put("support_top_distance", 0.1);
		global.put("support_bottom_distance", 0.1);
		global.put("support_roof_pattern", "concentric");
		global.put("top_skin_preshrink", 1);
		global.put("top_skin_expand_distance", 1);
		global.put("speed_travel_layer_0", 60.0);
		return global;
	}

	/** The keys {@link #bundledShape} stands for as set by the profile itself — a derived parent would be recomputed, not kept. */
	private static Map<String, Object> bundledExplicit()
	{
		Map<String, Object> shape = bundledShape();
		Map<String, Object> explicit = new HashMap<>();
		for (String key : new String[] {"speed_print", "speed_support", "speed_topbottom", "speed_wall_0", "speed_wall_x", "speed_layer_0",
				"speed_travel", "support_z_distance", "support_interface_line_width", "support_interface_pattern", "skin_preshrink",
				"expand_skins_expand_distance"})
			explicit.put(key, shape.get(key));
		return explicit;
	}

	private static Map<String, Object> explicitWith(Map<String, Object> more)
	{
		Map<String, Object> explicit = bundledExplicit();
		explicit.putAll(more);
		return explicit;
	}

	@Test
	void childrenFollowTheParentsAProfileSets()
	{
		Map<String, Object> global = bundledShape();

		DerivedProfileSettings.apply(global, bundledExplicit());

		assertThat(global)
				.containsEntry("speed_support_infill", 35.0)
				.containsEntry("speed_wall_0_roofing", 20.0)
				.containsEntry("speed_wall_x_flooring", 22.0)
				.containsEntry("support_top_distance", 0.15)
				.containsEntry("support_roof_pattern", "grid")
				.containsEntry("top_skin_preshrink", 0.0)
				.containsEntry("top_skin_expand_distance", 2.8);
	}

	@Test
	void aChildTheProfileSetsItselfIsNotOverwrittenByItsParent()
	{
		Map<String, Object> global = bundledShape();
		global.put("speed_support_infill", 50.0);
		global.put("top_skin_expand_distance", 1.5);

		DerivedProfileSettings.apply(global, explicitWith(Map.of("speed_support_infill", 50.0, "top_skin_expand_distance", 1.5)));

		assertThat(global).containsEntry("speed_support_infill", 50.0).containsEntry("top_skin_expand_distance", 1.5);
		assertThat(global).containsEntry("speed_wall_0_roofing", 20.0); // the ones it didn't set still follow
	}

	@Test
	void anOverrideOfAParentCarriesToItsChildren()
	{
		Map<String, Object> global = bundledShape();
		global.put("speed_wall_0", 12.0); // e.g. the Advanced dialog's outer wall speed, merged into the profile

		DerivedProfileSettings.apply(global, bundledExplicit());

		assertThat(global).containsEntry("speed_wall_0_roofing", 12.0);
	}

	@Test
	void supportBottomDistanceIsTheZDistance_onlyWhereSupportMayRestOnTheModel()
	{
		Map<String, Object> everywhere = bundledShape();
		everywhere.put("support_type", "everywhere");
		Map<String, Object> plateOnly = bundledShape();
		plateOnly.put("support_type", "buildplate");

		DerivedProfileSettings.apply(everywhere, bundledExplicit());
		DerivedProfileSettings.apply(plateOnly, bundledExplicit());

		assertThat(everywhere).containsEntry("support_bottom_distance", 0.15);
		assertThat(plateOnly).containsEntry("support_bottom_distance", 0.0);
		assertThat(plateOnly).containsEntry("support_top_distance", 0.15); // the top is unaffected
	}

	@Test
	void travelSpeedOnTheFirstLayerKeepsTheTravelToPrintRatio()
	{
		Map<String, Object> global = bundledShape();

		DerivedProfileSettings.apply(global, bundledExplicit());

		// 15 mm/s first layer * 120 travel / 30 print
		assertThat((Double) global.get("speed_travel_layer_0")).isEqualTo(60.0, org.assertj.core.api.Assertions.within(1e-9));

		global.put("speed_print", 0.0);
		global.put("speed_travel_layer_0", 60.0);
		DerivedProfileSettings.apply(global, bundledExplicit());
		assertThat(global).containsEntry("speed_travel_layer_0", 60.0); // no division by zero
	}

	@Test
	void everySettingItWritesIsARealCuraSetting()
	{
		Map<String, Object> global = bundledShape();
		global.put("support_type", "everywhere");
		global.put("infill_sparse_density", 20.0);
		global.put("infill_line_width", 0.4);
		global.put("infill_pattern", "lines");
		global.put("wall_line_width", 0.4);
		Set<String> before = new HashSet<>(global.keySet());

		DerivedProfileSettings.apply(global, bundledExplicit());

		Set<String> written = new HashSet<>(global.keySet());
		written.removeAll(before);
		written.addAll(before);
		assertThat(written).allSatisfy(key -> assertThat(CuraSettingSchema.isKnown(key)).as(key).isTrue());
	}

	/** Stale schema defaults for the whole speed family, as the global map holds them before derivation. */
	private static Map<String, Object> speedDefaults(double print)
	{
		Map<String, Object> global = new HashMap<>();
		global.put("speed_print", print);
		for (String key : new String[] {"speed_infill", "speed_wall", "speed_wall_0", "speed_wall_x", "speed_wall_0_roofing",
				"speed_wall_0_flooring", "speed_wall_x_roofing", "speed_wall_x_flooring", "speed_roofing", "speed_flooring",
				"speed_topbottom", "speed_support", "speed_support_infill", "speed_support_interface", "speed_support_roof",
				"speed_support_bottom", "speed_prime_tower", "speed_layer_0", "speed_print_layer_0", "speed_travel_layer_0",
				"skirt_brim_speed", "speed_ironing", "raft_speed", "raft_base_speed", "raft_interface_speed", "raft_surface_speed"})
			global.put(key, 999.0);
		global.put("speed_travel", 120.0);
		return global;
	}

	@Test
	void theWholeSpeedTreeFollowsThePrintSpeed_asCuraDefinesIt()
	{
		Map<String, Object> global = speedDefaults(40.0);

		DerivedProfileSettings.apply(global, Map.of("speed_print", 40.0));

		assertThat(global)
				.containsEntry("speed_infill", 40.0).containsEntry("speed_support", 40.0).containsEntry("speed_prime_tower", 40.0)
				.containsEntry("speed_wall", 20.0).containsEntry("speed_topbottom", 20.0).containsEntry("speed_layer_0", 20.0)
				.containsEntry("speed_wall_0", 20.0).containsEntry("speed_wall_x", 40.0)
				.containsEntry("speed_wall_0_roofing", 20.0).containsEntry("speed_wall_0_flooring", 20.0)
				.containsEntry("speed_wall_x_roofing", 40.0).containsEntry("speed_wall_x_flooring", 40.0)
				.containsEntry("speed_roofing", 20.0).containsEntry("speed_flooring", 20.0)
				.containsEntry("speed_support_infill", 40.0)
				.containsEntry("speed_print_layer_0", 20.0).containsEntry("skirt_brim_speed", 20.0)
				.containsEntry("raft_speed", 20.0).containsEntry("raft_base_speed", 15.0)
				.containsEntry("raft_interface_speed", 15.0).containsEntry("raft_surface_speed", 20.0);
		assertThat((Double) global.get("speed_support_interface")).isEqualTo(40.0 / 1.5, within(1e-9));
		assertThat(global.get("speed_support_roof")).isEqualTo(global.get("speed_support_interface"));
		assertThat((Double) global.get("speed_ironing")).isEqualTo(20.0 * 20 / 30, within(1e-9));
		// 20 mm/s first layer * 120 travel / 40 print
		assertThat((Double) global.get("speed_travel_layer_0")).isEqualTo(60.0, within(1e-9));
	}

	@Test
	void aParentTheProfileSetsStopsTheChainAndFeedsItsOwnChildren()
	{
		Map<String, Object> global = speedDefaults(40.0);
		global.put("speed_wall", 24.0); // set by the profile, not half the print speed

		DerivedProfileSettings.apply(global, Map.of("speed_print", 40.0, "speed_wall", 24.0));

		assertThat(global).containsEntry("speed_wall", 24.0)
				.containsEntry("speed_wall_0", 24.0).containsEntry("speed_wall_x", 48.0)
				.containsEntry("speed_wall_0_roofing", 24.0).containsEntry("speed_wall_x_flooring", 48.0)
				.containsEntry("speed_topbottom", 20.0); // a sibling is still half the print speed
	}

	@Test
	void travelSpeedIsThePrintSpeedWhileSpiralizing_elseCurasFixed120()
	{
		Map<String, Object> plain = speedDefaults(30.0);
		Map<String, Object> spiral = speedDefaults(30.0);
		spiral.put("magic_spiralize", true);
		Map<String, Object> spiralWithOwnTravel = speedDefaults(30.0);
		spiralWithOwnTravel.put("magic_spiralize", true);
		spiralWithOwnTravel.put("speed_travel", 80.0);

		DerivedProfileSettings.apply(plain, Map.of("speed_print", 30.0));
		DerivedProfileSettings.apply(spiral, Map.of("speed_print", 30.0));
		DerivedProfileSettings.apply(spiralWithOwnTravel, Map.of("speed_print", 30.0, "speed_travel", 80.0));

		assertThat(plain).containsEntry("speed_travel", 120.0);
		assertThat(spiral).containsEntry("speed_travel", 30.0);
		assertThat(spiralWithOwnTravel).containsEntry("speed_travel", 80.0);
		// the first-layer travel keeps the same ratio, so a spiral's is its first-layer print speed
		assertThat((Double) spiral.get("speed_travel_layer_0")).isEqualTo(15.0, within(1e-9));
	}

	@Test
	void anOverrideOfASpeedBeatsTheChainAndFeedsItsOwnChildren()
	{
		Map<String, Object> global = speedDefaults(40.0);
		global.put("speed_wall_0", 12.0);

		DerivedProfileSettings.apply(global, Map.of("speed_print", 40.0, "speed_wall_0", 12.0));

		assertThat(global).containsEntry("speed_wall_0", 12.0).containsEntry("speed_wall_0_roofing", 12.0)
				.containsEntry("speed_wall_x", 40.0);
	}

	@Test
	void aBundledProfilesOwnSpeedsAreNeverOverwrittenByTheChain()
	{
		PrintProfileLibraryManager library = new PrintProfileLibraryManager(null);
		for (RbxPrintProfile profile : library.getProfiles())
		{
			RbxPrintProfile resolved = library.resolveEffective(profile.getHeadType(), profile.getId()).orElseThrow();
			Map<String, Object> effective = DerivedProfileSettings.effectiveSettings(resolved);
			resolved.getSettings().forEach((key, value) ->
			{
				if (key.startsWith("speed_") || key.equals("skirt_brim_speed"))
					assertThat(effective.get(key)).as(resolved.getHeadType() + "/" + resolved.getId() + " " + key).isEqualTo(value);
			});
		}
	}
}
