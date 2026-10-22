package org.rbxslicer.printprofile.migrate;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The curated legacy-Robox-key → Cura-key translation table used once by {@link
 * LegacyProfileMigrator}, derived from {@code slicermapping.dat}'s {@code CURA_5} block plus the
 * defect fixes agreed for this migration (see {@code PORTING_LEDGER.md} for the full rationale
 * per entry, and the investigation notes in the migration plan for how each was derived).
 *
 * <p>A hand-written translation table, not a port of {@code slicermapping.dat}'s own DSL
 * (the {@code : * / [ ? ->} mini-language) — that DSL is not carried forward at all; see
 * {@code RBXPRINTPROFILE_FORMAT.md} decision 3. This table is deliberately data, not logic, so
 * every entry is auditable at a glance against the ledger.
 */
final class RoboxKeyMapping
{
	private RoboxKeyMapping()
	{
	}

	/**
	 * Corrects two live typos, both confined to {@code Cura5/RBX01-DM/RBX01-DM.roboxprofile}:
	 * {@code spped_print} (meant {@code speed_print}) and {@code innerPerimeterSpeed_mm_pers}
	 * (meant {@code innerPerimeterSpeed_mm_per_s}). Applied before every other table below, so
	 * the corrected key is then picked up by the ordinary rename it should always have used.
	 */
	static final Map<String, String> TYPO_FIXES = Map.of(
			"spped_print", "speed_print",
			"innerPerimeterSpeed_mm_pers", "innerPerimeterSpeed_mm_per_s");

	/**
	 * Legacy keys with no Cura counterpart at all, confirmed absent from both {@code
	 * slicermapping.dat}'s {@code CURA_5} block and {@code fdmprinter.def.json}/{@code
	 * fdmextruder.def.json}'s setting ids — dropped entirely, not carried into {@code
	 * roboxSettings} as dead weight.
	 */
	static final Set<String> DROP_KEYS = Set.of(
			"smallPerimeterSpeed_mm_per_s",
			"gapFillSpeed_mm_per_s",
			"fillEveryNLayers",
			"forcedSupportForFirstNLayers",
			// slicermapping.dat's CURA_5 block maps this to itself as if it were a real Cura
			// key, but it is not — absent from both the genuine upstream fdmprinter.def.json
			// (rbxslicer-curaengine's cura_resources copy) and the openautomaker fork's own
			// Cura5/fdmprinter.def.json. A legacy authoring mistake, not a setting that exists
			// anywhere to translate to.
			"filter_out_tiny_gaps",
			// Part-cooling fan settings are material-owned now (rbxslicer-material's
			// MaterialType#getDefaultCooling / RbxMaterial overrides, applied by rbxslicer-workflow's
			// MaterialSettingsOverlay): the right fan speed follows the plastic, not the head, and a
			// head's base profile carrying one fixed value made PLA and ABS cool identically. The
			// profile keeps the layer-time/slow-down keys (cool_min_layer_time*, cool_min_speed,
			// cool_lift_head, bridge_fan_speed_2/_3) and may still set any of these explicitly,
			// which then wins over the material.
			"enableCooling",
			"minFanSpeed_percent",
			"maxFanSpeed_percent",
			"bridgeFanSpeed_percent",
			"disableFanFirstNLayers");

	/**
	 * Legacy keys with no Cura counterpart that the postprocessor (or a future consumer) still
	 * needs — routed to {@code roboxSettings} verbatim, never translated. {@code
	 * infillLayerThickness}/{@code supportInfillLayerThickness} are layer counts consumed by
	 * {@code CuraConfigEmitter} at resolve time (multiplied by {@code layer_height} to produce
	 * {@code infill_sparse_thickness}/{@code support_infill_sparse_thickness}); {@code
	 * supportGapEnabled} gates the support-distance zeroing there too.
	 */
	static final Set<String> ROBOX_ONLY_KEYS = Set.of(
			"ejectionVolume",
			"partialBMinimum",
			"firstLayerNozzle",
			"maxClosesBeforeNozzleReselect",
			"supportGapEnabled",
			"infillLayerThickness",
			"supportInfillLayerThickness");

	/**
	 * Every other legacy key that has a direct Cura counterpart — a straight rename to one Cura
	 * key, or a fan-out to several. Mechanically derived (source: {@code CURA_5}'s {@code
	 * mappingData}, inverted and grouped) except for the defect-fix subset noted per entry below.
	 */
	static final Map<String, List<String>> RENAMES = Map.<String, List<String>>ofEntries(
			// mechanical one-to-one / fan-out, from CURA_5's mappingData
			Map.entry("adhesion_type", List.of("adhesion_type")),
			Map.entry("brimWidth_mm", List.of("brim_line_count")),
			Map.entry("connect_skin_polygons", List.of("connect_skin_polygons")),
			Map.entry("externalPerimeterSpeed_mm_per_s", List.of("speed_wall_0")),
			Map.entry("fillDensity_normalised", List.of("infill_sparse_density")),
			Map.entry("fillExtrusionWidth_mm", List.of("infill_line_width")),
			Map.entry("fillNozzle", List.of("infill_extruder_nr")),
			Map.entry("fillPattern", List.of("infill_pattern")),
			Map.entry("fillSpeed_mm_per_s", List.of("speed_infill")),
			Map.entry("fill_outline_gaps", List.of("fill_outline_gaps")),
			Map.entry("firstLayerHeight_mm", List.of("layer_height_0")),
			Map.entry("firstLayerSpeed_mm_per_s", List.of("speed_layer_0", "speed_print_layer_0", "skirt_brim_speed")),
			Map.entry("initial_layer_line_width_factor", List.of("initial_layer_line_width_factor")),
			Map.entry("innerPerimeterNozzle", List.of("wall_x_extruder_nr")),
			Map.entry("innerPerimeterSpeed_mm_per_s", List.of("speed_wall_x")),
			Map.entry("inset_direction", List.of("inset_direction")),
			Map.entry("layerHeight_mm", List.of("layer_height")),
			Map.entry("machine_extruder_count", List.of("machine_extruder_count")),
			Map.entry("numberOfPerimeters", List.of("wall_line_count")),
			Map.entry("optimize_wall_printing_order", List.of("optimize_wall_printing_order")),
			Map.entry("outerPerimeterNozzle", List.of("wall_0_extruder_nr")),
			Map.entry("perimeterExtrusionWidth_mm", List.of("wall_line_width")),
			Map.entry("perimeterNozzle", List.of("wall_extruder_nr")),
			Map.entry("perimeterSpeed_mm_per_s", List.of("speed_wall")),
			Map.entry("raftBrimNozzle", List.of("adhesion_extruder_nr", "skirt_brim_extruder_nr",
					"raft_surface_extruder_nr", "raft_interface_extruder_nr", "raft_base_extruder_nr")),
			Map.entry("roofing_line_width", List.of("roofing_line_width")),
			Map.entry("roofing_pattern", List.of("roofing_pattern")),
			Map.entry("skinExtrusionWidth_mm", List.of("skin_line_width")),
			Map.entry("skinNozzle", List.of("top_bottom_extruder_nr", "roofing_extruder_nr")),
			Map.entry("skirt_gap", List.of("skirt_gap")),
			Map.entry("skirt_line_count", List.of("skirt_line_count")),
			Map.entry("slowDownIfLayerTimeLessThan_secs", List.of("cool_min_layer_time")),
			Map.entry("solidLayersAtBottom", List.of("bottom_layers", "initial_bottom_layers")),
			Map.entry("solidLayersAtTop", List.of("top_layers")),
			Map.entry("speed_print", List.of("speed_print")),
			Map.entry("speed_topbottom", List.of("speed_topbottom")),
			Map.entry("spiralPrint", List.of("magic_spiralize")),
			Map.entry("supportExtrusionWidth_mm", List.of("support_line_width")),
			Map.entry("supportInterfaceNozzle", List.of("support_interface_extruder_nr",
					"support_roof_extruder_nr", "support_bottom_extruder_nr")),
			Map.entry("supportNozzle", List.of("support_extruder_nr", "support_infill_extruder_nr",
					"support_extruder_nr_layer_0")),
			Map.entry("supportPattern", List.of("support_pattern")),
			Map.entry("supportXYDistance_mm", List.of("support_xy_distance")),
			Map.entry("top_bottom_pattern", List.of("top_bottom_pattern")),
			Map.entry("top_bottom_pattern_0", List.of("top_bottom_pattern_0")),
			Map.entry("z_seam_corner", List.of("z_seam_corner")),
			Map.entry("z_seam_type", List.of("z_seam_type")),

			// "only in expressions" in the legacy DSL (raft_airgap etc.) — all pure functions of a
			// single legacy value once the layer-count multiplications move to CuraConfigEmitter
			// (infillLayerThickness, supportInfillLayerThickness — see ROBOX_ONLY_KEYS above)
			Map.entry("raftAirGapLayer0_mm", List.of("raft_airgap")),
			Map.entry("raftBaseLinewidth_mm", List.of("raft_base_line_width")),
			Map.entry("raftBaseThickness_mm", List.of("raft_base_thickness")),
			Map.entry("raftInterfaceLayers", List.of("raft_surface_layers")),
			Map.entry("supportOverhangThreshold_degrees", List.of("support_angle")),
			Map.entry("supportPatternSpacing_mm", List.of("support_line_distance", "support_initial_layer_line_distance")),

			// already Cura-spelled in the legacy profile but orphaned (nothing in slicermapping.dat
			// read them back) purely because another legacy key also fans out to the same target —
			// kept as an identity rename so the direct assignment is honoured too
			Map.entry("adhesion_extruder_nr", List.of("adhesion_extruder_nr")),
			Map.entry("brim_line_count", List.of("brim_line_count")),
			Map.entry("roofing_extruder_nr", List.of("roofing_extruder_nr")),
			Map.entry("support_interface_line_width", List.of("support_interface_line_width")),

			// defect fixes: orphaned Robox-named keys re-expressed under their real Cura name
			// (see RBXPRINTPROFILE_FORMAT.md migration decisions / PORTING_LEDGER.md)
			Map.entry("bridgeSpeed_mm_per_s", List.of("bridge_skin_speed")),
			Map.entry("brimWidth", List.of("brim_width")), // was a dead mistype of "brim_width"
			Map.entry("coolIfLayerTimeLessThan_secs", List.of("cool_min_layer_time_fan_speed_max")),
			Map.entry("extruders_enable_count", List.of("extruders_enabled_count")), // spelling fix
			Map.entry("interfaceSpeed_mm_per_s", List.of("speed_support_interface", "speed_support_roof", "speed_support_bottom")),
			Map.entry("minPrintSpeed_mm_per_s", List.of("cool_min_speed")),
			Map.entry("solidFillExtrusionWidth_mm", List.of("skin_line_width")),
			Map.entry("solidFillSpeed_mm_per_s", List.of("speed_topbottom")),
			Map.entry("supportSpeed_mm_per_s", List.of("speed_support")),
			Map.entry("supportZDistance_mm", List.of("support_z_distance")),
			Map.entry("topSolidFillExtrusionWidth_mm", List.of("roofing_line_width")),
			Map.entry("topSolidFillSpeed_mm_per_s", List.of("speed_roofing")));

	/** Legacy key {@code "firstLayerExtrusionWidth_mm"} — handled specially, see {@link LegacyProfileMigrator}. */
	static final String FIRST_LAYER_EXTRUSION_WIDTH_KEY = "firstLayerExtrusionWidth_mm";
	static final String INITIAL_LAYER_LINE_WIDTH_FACTOR_KEY = "initial_layer_line_width_factor";
	static final String WALL_LINE_WIDTH_KEY = "wall_line_width";

	/** Legacy key {@code "supportPatternAngle_degrees"} — handled specially, see {@link LegacyProfileMigrator}. */
	static final String SUPPORT_PATTERN_ANGLE_KEY = "supportPatternAngle_degrees";
	static final String SUPPORT_INFILL_ANGLES_KEY = "support_infill_angles";
}
