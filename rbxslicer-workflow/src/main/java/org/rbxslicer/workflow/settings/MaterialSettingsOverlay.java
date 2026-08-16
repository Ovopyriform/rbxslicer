package org.rbxslicer.workflow.settings;

import java.util.LinkedHashMap;
import java.util.Map;

import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;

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
		settings.put("material_flow", material.getFilamentMultiplier() * 100.0);
		settings.put("material_print_temperature", (double) material.getNozzleTemperatureC());
		settings.put("material_print_temperature_layer_0", (double) material.getFirstLayerNozzleTemperatureC());
		settings.put("material_bed_temperature", (double) material.getBedTemperatureC());
		settings.put("material_bed_temperature_layer_0", (double) material.getFirstLayerBedTemperatureC());
		return settings;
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
