package org.rbxslicer.workflow.settings;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printprofile.CuraSettingSchema;

/**
 * Material-derived settings, plus the two legacy material hacks from
 * {@code GCodeGeneratorTask.prepareSettingsForSlicing}
 * ({@code openautomaker-base/.../gcodegenerator/GCodeGeneratorTask.java:186-217}) — each ported
 * against {@code RoboxKeyMapping}'s authoritative legacy-key-to-Cura-id table
 * ({@code rbxslicer-printprofile/.../migrate/RoboxKeyMapping.java}), not guessed.
 */
public final class MaterialSettingsOverlay
{
	private MaterialSettingsOverlay()
	{
	}

	/** Per-extruder material settings: diameter, flow, and print/bed temperatures. */
	public static Map<String, Object> perExtruder(RbxMaterial material)
	{
		Map<String, Object> settings = new LinkedHashMap<>();
		settings.put("material_diameter", (double) material.getDiameterMm());
		// material_flow is Cura's own canonical flow aggregate and documents intent, but CuraEngine
		// never actually reads this key — only the per-feature leaves applyMaterialScalars scales
		// below (confirmed against rbxslicer-curaengine's own source: every get<Ratio>("*flow*")
		// call site is one of those leaves). Kept for the same reason legacy carried it: readable
		// project/profile inspection, not engine behaviour.
		settings.put("material_flow", material.getFilamentMultiplier() * 100.0);
		settings.put("material_print_temperature", (double) material.getNozzleTemperatureC());
		settings.put("material_print_temperature_layer_0", (double) material.getFirstLayerNozzleTemperatureC());
		settings.put("material_bed_temperature", (double) material.getBedTemperatureC());
		settings.put("material_bed_temperature_layer_0", (double) material.getFirstLayerBedTemperatureC());
		return settings;
	}

	/**
	 * The per-feature Cura flow leaves CuraEngine actually reads (every {@code get<Ratio>(...)}
	 * call site under {@code material}/wall/skin/infill/support/raft/bridge/prime-tower categories
	 * in {@code rbxslicer-curaengine}'s vendored source — {@code MeshPathConfigs.cpp},
	 * {@code PathConfigStorage.cpp}). Deliberately excludes the {@code *_layer_0} relatives
	 * ({@code material_flow_layer_0}, {@code wall_0_material_flow_layer_0},
	 * {@code wall_x_material_flow_layer_0}, {@code skin_material_flow_layer_0}) — those multiply
	 * the base leaf rather than standing alone, so scaling them too would square the multiplier on
	 * the first layer — and {@code flow_rate_extrusion_offset_factor}/
	 * {@code speed_equalize_flow_width_factor}, which are not flow settings despite the name.
	 */
	private static final Set<String> FLOW_KEYS = Set.of(
			"wall_0_material_flow", "wall_x_material_flow",
			"wall_0_material_flow_roofing", "wall_x_material_flow_roofing",
			"wall_0_material_flow_flooring", "wall_x_material_flow_flooring",
			"skin_material_flow", "roofing_material_flow", "flooring_material_flow",
			"infill_material_flow", "skin_support_material_flow", "skirt_brim_material_flow",
			"support_material_flow", "support_roof_material_flow", "support_bottom_material_flow",
			"prime_tower_flow", "ironing_flow",
			"bridge_wall_material_flow", "bridge_skin_material_flow",
			"bridge_skin_material_flow_2", "bridge_skin_material_flow_3",
			"raft_base_flow", "raft_interface_flow", "raft_surface_flow");

	/**
	 * Print-speed leaves CuraEngine reads ({@code get<Velocity>(...)} call sites) that cover moves
	 * carrying both XYZ and extrusion — the same condition Robox firmware applies its own
	 * {@code feed_rate_multiplier} under ({@code Robox-Firmware/src/position.c:231-233}: only when
	 * an E/D word is present alongside X/Y/Z). Deliberately excludes travel
	 * ({@code speed_travel}, {@code speed_travel_layer_0}, {@code speed_z_hop},
	 * {@code wipe_hop_speed}), retraction/wipe/tool-change speeds, every {@code jerk_*}, and
	 * {@code machine_max_feedrate_*}/{@code machine_minimum_feedrate} — none of those moves carry
	 * extrusion, so the firmware's own scalar never touches them either.
	 */
	private static final Set<String> SPEED_KEYS = Set.of(
			"speed_wall_0", "speed_wall_x",
			"speed_wall_0_roofing", "speed_wall_x_roofing",
			"speed_wall_0_flooring", "speed_wall_x_flooring",
			"speed_roofing", "speed_flooring", "speed_topbottom", "speed_infill",
			"speed_print_layer_0", "speed_ironing", "speed_prime_tower",
			"speed_support_infill", "speed_support_roof", "speed_support_bottom",
			"skin_support_speed", "skirt_brim_speed",
			"bridge_wall_speed", "bridge_skin_speed", "bridge_skin_speed_2", "bridge_skin_speed_3",
			"raft_base_speed", "raft_interface_speed", "raft_surface_speed",
			"cool_min_speed");

	/**
	 * Applies {@code material}'s {@code filamentMultiplier}/{@code feedRateMultiplier} calibration
	 * scalars to every flow/speed leaf CuraEngine actually reads, writing the scaled result into
	 * {@code perExtruder} as an override. A scalar of exactly {@code 1.0} is a no-op for that
	 * scalar's key set, leaving the settings byte-identical to an unscaled slice.
	 *
	 * <p>Legacy never fed these into a slice at all — {@code HardwarePrinter.printProject}
	 * (openautomaker-base) pushed them straight to printer firmware over USB instead
	 * (SET_E/D_FILAMENT_INFO, SET_E/D_FEED_RATE_MULTIPLIER). Baking them into the gcode here means
	 * whatever prints this file must first neutralise the firmware's own reel-loaded scalars back
	 * to 1.0 (see {@code rbxslicer-printer}'s neutralisation contract) or the multiplier applies
	 * twice.
	 *
	 * @param global the assembled global settings map — consulted (after {@code perExtruder}) when
	 *        a leaf has no per-extruder override yet, so the value actually in effect gets scaled
	 * @param perExtruder this extruder's settings map so far — read for an existing override, then
	 *        written with the scaled result
	 * @param material the material assigned to this extruder
	 */
	public static void applyMaterialScalars(Map<String, Object> global, Map<String, Object> perExtruder,
			RbxMaterial material)
	{
		scaleKeys(global, perExtruder, FLOW_KEYS, material.getFilamentMultiplier());
		scaleKeys(global, perExtruder, SPEED_KEYS, material.getFeedRateMultiplier());
	}

	private static void scaleKeys(Map<String, Object> global, Map<String, Object> perExtruder,
			Set<String> keys, float scalar)
	{
		if (scalar == 1.0f)
			return;

		for (String key : keys)
		{
			double effective = effectiveValue(global, perExtruder, key);
			perExtruder.put(key, effective * scalar);
		}
	}

	/** Resolves the value that would actually be in effect for {@code key} right now: this
	 * extruder's own override, else the global map, else the distilled schema's literal default.
	 */
	private static double effectiveValue(Map<String, Object> global, Map<String, Object> perExtruder, String key)
	{
		Object value = perExtruder.containsKey(key) ? perExtruder.get(key) : global.get(key);
		if (value == null)
			value = CuraSettingSchema.get(key).map(def -> def.defaultValue()).orElse(null);
		if (value instanceof Number number)
			return number.doubleValue();
		throw new IllegalStateException("No numeric value resolvable for Cura setting '" + key + "'");
	}

	/**
	 * Legacy fan-speed hack ({@code GCodeGeneratorTask.java:186-203}): force cooling to 100% when
	 * either loaded reel is PLA. Applied to the global settings map — Cura's cooling settings are
	 * whole-print, not per-extruder, matching legacy's own {@code RoboxProfile}-level override.
	 *
	 * @param materials one entry per fitted extruder, in extruder order; a {@code null} slot means
	 *        that extruder has no reel loaded
	 */
	public static void applyPlaCoolingHack(Map<String, Object> global, RbxMaterial... materials)
	{
		for (RbxMaterial material : materials)
		{
			if (material != null && material.getMaterial() == MaterialType.PLA)
			{
				global.put("cool_fan_enabled", true);
				global.put("cool_fan_speed_min", 100.0);
				global.put("cool_fan_speed_max", 100.0);
				return;
			}
		}
	}

	/**
	 * Legacy raft hack ({@code GCodeGeneratorTask.java:205-217}): ABS on either reel overrides
	 * raft settings for {@code draft}/{@code normal} quality prints. <b>Fixed, not ported
	 * bug-compatibly:</b> legacy's normal-quality branch checks
	 * {@code effectiveFilamentsProperty().get(0)}'s material twice
	 * (line 214 re-reads extruder 0 instead of extruder 1) — an unintended copy-paste bug with no
	 * behavioural value worth preserving (unlike the documented bug-compatible quirks in
	 * {@code rbxslicer-postprocessor}'s ledger, which are pinned against real golden output); this
	 * overlay checks both extruders correctly.
	 *
	 * @param qualityId the selected profile's quality id ({@code "draft"}/{@code "normal"}/…) —
	 *        legacy gated on the UI's {@code PrintQualityEnumeration}, which this profile id
	 *        mirrors for the two quality tiers the hack ever fires on; {@code "fine"} and any
	 *        custom user profile id get no override, matching legacy (whose hack has no branch for
	 *        either)
	 */
	public static void applyAbsRaftHack(Map<String, Object> global, String qualityId, RbxMaterial... materials)
	{
		boolean anyAbs = false;
		for (RbxMaterial material : materials)
			if (material != null && material.getMaterial() == MaterialType.ABS)
				anyAbs = true;
		if (!anyAbs)
			return;

		if ("draft".equals(qualityId))
		{
			global.put("raft_base_line_width", 1.250);
			global.put("raft_airgap", 0.285);
			global.put("raft_interface_layers", 1);
		}
		else if ("normal".equals(qualityId))
		{
			global.put("raft_airgap", 0.4);
		}
	}
}
