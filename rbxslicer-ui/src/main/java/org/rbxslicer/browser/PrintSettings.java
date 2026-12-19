package org.rbxslicer.browser;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.rbxslicer.printprofile.CuraSettingDefinition;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.workflow.settings.DerivedProfileSettings;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The fixed set of Cura settings the Prepare view's Print settings panel can override on a
 * project ({@code IProject#getSettingOverrides}), with the type and range each accepts.
 *
 * <p>Deliberately a whitelist, not "any key in the schema": the panel and its Advanced dialog only
 * know how to edit these, and a value outside the control's range is a bug in the caller. The first
 * thirteen are the side panel's own controls (ranges are the design's slider ranges); the rest are
 * the Advanced dialog's curated set, each a <em>leaf</em> Cura setting that CuraEngine reads
 * directly. The distilled schema drops Cura's formulas, so overriding a parent (e.g.
 * {@code speed_print}, {@code speed_wall}, {@code support_z_distance}) would not reach its children
 * — the only parents here are {@code wall_line_width} and {@code infill_sparse_density}, which
 * {@code rbxslicer-workflow}'s {@code DerivedProfileSettings} derives from. Deliberately absent:
 * cooling/fan settings (the material owns them), retraction (the valved nozzles and the post
 * processor own it), the support Z distances (Robox's "no support gap" forces them to 0), and every
 * {@code *_extruder_nr}/machine setting. Thickness controls store
 * <em>counts</em> ({@code wall_line_count}, {@code bottom_layers}) because CuraEngine reads those,
 * not {@code wall_thickness}/{@code bottom_thickness}, which Cura's frontend derives them from —
 * the UI does that arithmetic.
 *
 * <p>Ranges here are hand-set to what makes sense on a Robox bed and stay inside the schema's own
 * minimum/maximum; an enum's choices are the schema's own options.
 */
final class PrintSettings
{
	/**
	 * Brim lines applied when the user picks the {@code brim} adhesion. Legacy's brim slider ran
	 * 0 to {@link #MAX_BRIM_LINES} lines (its override was named {@code brimWidth_mm} but mapped to
	 * {@code brim_line_count}); Robox's profiles all carry 0, so a bare {@code adhesion_type=brim}
	 * prints no brim. 5 lines (about 1.8 mm) holds corners and small footprints without eating much
	 * of the 150 x 100 mm bed.
	 */
	static final int DEFAULT_BRIM_LINES = 5;
	static final int MAX_BRIM_LINES = 8;

	private enum Kind { FLOAT, INT, BOOL, ENUM }

	private record Spec(Kind kind, double min, double max, Set<String> choices)
	{
		static Spec number(Kind kind, double min, double max)
		{
			return new Spec(kind, min, max, null);
		}
	}

	private static final Map<String, Spec> SPECS = new LinkedHashMap<>();
	static
	{
		SPECS.put("layer_height", Spec.number(Kind.FLOAT, 0.05, 0.3));
		SPECS.put("infill_sparse_density", Spec.number(Kind.FLOAT, 0, 100));
		SPECS.put("wall_line_count", Spec.number(Kind.INT, 1, 20));
		SPECS.put("support_enable", new Spec(Kind.BOOL, 0, 0, null));
		SPECS.put("support_structure", new Spec(Kind.ENUM, 0, 0, new LinkedHashSet<>(List.of("normal", "tree"))));
		SPECS.put("adhesion_type", new Spec(Kind.ENUM, 0, 0, new LinkedHashSet<>(List.of("none", "skirt", "brim", "raft"))));
		SPECS.put("ironing_enabled", new Spec(Kind.BOOL, 0, 0, null));
		SPECS.put("magic_spiralize", new Spec(Kind.BOOL, 0, 0, null));
		SPECS.put("wall_line_width", Spec.number(Kind.FLOAT, 0.1, 2.0));
		SPECS.put("bottom_layers", Spec.number(Kind.INT, 0, 60));
		SPECS.put("smooth_spiralized_contours", new Spec(Kind.BOOL, 0, 0, null));
		SPECS.put("brim_line_count", Spec.number(Kind.INT, 0, MAX_BRIM_LINES));
		// the nozzle a spiralised print on a single-material head prints with (0 = fine, 1 = coarse);
		// whether the fitted head has that nozzle is the profile validator's call
		SPECS.put("wall_extruder_nr", Spec.number(Kind.INT, 0, 1));

		// ---- the Advanced dialog's curated set (leaf settings; see the class Javadoc) ----
		// Quality
		SPECS.put("layer_height_0", Spec.number(Kind.FLOAT, 0.05, 0.6));
		SPECS.put("initial_layer_line_width_factor", Spec.number(Kind.FLOAT, 50, 200));
		SPECS.put("skin_line_width", Spec.number(Kind.FLOAT, 0.1, 2.0));
		SPECS.put("infill_line_width", Spec.number(Kind.FLOAT, 0.1, 2.0));
		SPECS.put("support_line_width", Spec.number(Kind.FLOAT, 0.1, 2.0));
		// Walls
		SPECS.put("inset_direction", schemaEnum("inset_direction"));
		SPECS.put("optimize_wall_printing_order", bool());
		SPECS.put("fill_outline_gaps", bool());
		SPECS.put("z_seam_type", schemaEnum("z_seam_type"));
		SPECS.put("z_seam_corner", schemaEnum("z_seam_corner"));
		SPECS.put("wall_0_wipe_dist", Spec.number(Kind.FLOAT, 0, 5));
		SPECS.put("wall_x_inset", Spec.number(Kind.FLOAT, -0.5, 1));
		// Top/bottom
		SPECS.put("top_layers", Spec.number(Kind.INT, 0, 60));
		SPECS.put("initial_bottom_layers", Spec.number(Kind.INT, 0, 60));
		SPECS.put("top_bottom_skin_merge_distance", Spec.number(Kind.FLOAT, 0, 10));
		SPECS.put("top_bottom_pattern", schemaEnum("top_bottom_pattern"));
		SPECS.put("top_bottom_pattern_0", schemaEnum("top_bottom_pattern_0"));
		SPECS.put("roofing_pattern", schemaEnum("roofing_pattern"));
		SPECS.put("roofing_monotonic", bool());
		SPECS.put("skin_monotonic", bool());
		SPECS.put("ironing_only_highest_layer", bool());
		SPECS.put("ironing_pattern", schemaEnum("ironing_pattern"));
		SPECS.put("ironing_flow", Spec.number(Kind.FLOAT, 0, 100));
		SPECS.put("speed_ironing", Spec.number(Kind.FLOAT, 1, 200));
		// Infill
		SPECS.put("infill_pattern", schemaEnum("infill_pattern"));
		SPECS.put("gradual_infill_steps", Spec.number(Kind.INT, 0, 5));
		SPECS.put("gradual_infill_step_height", Spec.number(Kind.FLOAT, 0.1, 50));
		SPECS.put("infill_before_walls", bool());
		SPECS.put("zig_zaggify_infill", bool());
		// Speed
		for (String speed : List.of("speed_print_layer_0", "speed_travel_layer_0", "speed_wall_0", "speed_wall_x", "speed_topbottom",
				"speed_roofing", "speed_infill", "speed_support_infill", "skirt_brim_speed"))
			SPECS.put(speed, Spec.number(Kind.FLOAT, 1, 200));
		SPECS.put("speed_travel", Spec.number(Kind.FLOAT, 1, 300));
		// Travel
		SPECS.put("retraction_combing", schemaEnum("retraction_combing"));
		SPECS.put("travel_avoid_other_parts", bool());
		SPECS.put("travel_avoid_distance", Spec.number(Kind.FLOAT, 0, 10));
		// Support
		SPECS.put("support_type", schemaEnum("support_type"));
		SPECS.put("support_angle", Spec.number(Kind.FLOAT, 0, 90));
		SPECS.put("support_pattern", schemaEnum("support_pattern"));
		SPECS.put("support_line_distance", Spec.number(Kind.FLOAT, 0.1, 50));
		// no support_*_distance: every bundled profile has supportGapEnabled=false, which
		// CuraConfigEmitter applies by forcing support_z_distance/_top_/_bottom_distance to 0
		SPECS.put("support_xy_distance", Spec.number(Kind.FLOAT, 0, 10));
		SPECS.put("support_wall_thickness", Spec.number(Kind.FLOAT, 0, 5));
		SPECS.put("support_roof_enable", bool());
		SPECS.put("support_bottom_enable", bool());
		SPECS.put("support_brim_enable", bool());
		SPECS.put("support_brim_line_count", Spec.number(Kind.INT, 0, 50));
		SPECS.put("support_inside_base_height", Spec.number(Kind.FLOAT, 0, 10));
		SPECS.put("support_base_inside_width", Spec.number(Kind.FLOAT, 0, 20));
		SPECS.put("support_inside_base_curve_magnitude", Spec.number(Kind.FLOAT, 0, 10));
		SPECS.put("support_outer_brim_enable", bool());
		SPECS.put("support_outside_base_height", Spec.number(Kind.FLOAT, 0, 10));
		SPECS.put("support_base_outside_width", Spec.number(Kind.FLOAT, 0, 20));
		SPECS.put("support_outside_base_curve_magnitude", Spec.number(Kind.FLOAT, 0, 10));
		SPECS.put("support_tree_angle", Spec.number(Kind.FLOAT, 0, 89));
		SPECS.put("support_tree_branch_diameter", Spec.number(Kind.FLOAT, 0.5, 20));
		SPECS.put("support_tree_smooth_layers", Spec.number(Kind.INT, 0, 15));
		SPECS.put("support_enlarged_wall_thickness", Spec.number(Kind.FLOAT, 0, 5));
		SPECS.put("support_wall_thickness_bottom_layers", Spec.number(Kind.INT, 0, 200));
		SPECS.put("support_wall_thickness_top_layers", Spec.number(Kind.INT, 0, 200));
		SPECS.put("support_wall_thickness_layer_smooth", Spec.number(Kind.INT, 0, 100));
		SPECS.put("support_use_towers", bool());
		// Build plate adhesion
		SPECS.put("skirt_line_count", Spec.number(Kind.INT, 0, 20));
		SPECS.put("skirt_gap", Spec.number(Kind.FLOAT, 0, 20));
		SPECS.put("skirt_brim_minimal_length", Spec.number(Kind.FLOAT, 0, 2000));
		SPECS.put("brim_gap", Spec.number(Kind.FLOAT, 0, 10));
		SPECS.put("raft_airgap", Spec.number(Kind.FLOAT, 0, 5));
		SPECS.put("raft_surface_layers", Spec.number(Kind.INT, 0, 10));
		SPECS.put("raft_base_thickness", Spec.number(Kind.FLOAT, 0.05, 2));
		// Experimental
		SPECS.put("bridge_settings_enabled", bool());
		SPECS.put("bridge_wall_speed", Spec.number(Kind.FLOAT, 1, 200));
		SPECS.put("bridge_skin_speed", Spec.number(Kind.FLOAT, 1, 200));
		SPECS.put("bridge_wall_max_deviation", Spec.number(Kind.FLOAT, 0, 2));
		SPECS.put("minimum_infill_line_length", Spec.number(Kind.FLOAT, 0, 20));
	}

	private static Spec bool()
	{
		return new Spec(Kind.BOOL, 0, 0, null);
	}

	/** An enum whose choices are the distilled Cura schema's own options for {@code id}, in its order. */
	private static Spec schemaEnum(String id)
	{
		Map<String, String> options = CuraSettingSchema.get(id)
				.map(CuraSettingDefinition::options)
				.orElseThrow(() -> new IllegalStateException("'" + id + "' is not an enum in the Cura schema"));
		return new Spec(Kind.ENUM, 0, 0, new LinkedHashSet<>(options.keySet()));
	}

	private PrintSettings()
	{
	}

	/** The overridable setting ids, in the order they are pushed. */
	static List<String> keys()
	{
		return List.copyOf(SPECS.keySet());
	}

	/**
	 * {@code { <key>: { kind, min, max, choices, unit } }} for every overridable setting — what the
	 * Advanced dialog builds its controls from. {@code kind} is {@code float}, {@code int},
	 * {@code bool} or {@code enum}; {@code min}/{@code max} are set for the numeric kinds and
	 * {@code choices} for {@code enum}; {@code unit} is the schema's (e.g. {@code mm}, {@code mm/s})
	 * or absent. Static, so hydrated once rather than pushed.
	 */
	static ObjectNode specsJson(ObjectMapper mapper)
	{
		ObjectNode json = mapper.createObjectNode();
		for (Map.Entry<String, Spec> e : SPECS.entrySet())
		{
			Spec spec = e.getValue();
			ObjectNode entry = json.putObject(e.getKey());
			entry.put("kind", spec.kind().name().toLowerCase(java.util.Locale.ROOT));
			if (spec.kind() == Kind.FLOAT || spec.kind() == Kind.INT)
			{
				entry.put("min", spec.min());
				entry.put("max", spec.max());
			}
			if (spec.choices() != null)
				spec.choices().forEach(entry.putArray("choices")::add);
			CuraSettingSchema.get(e.getKey()).map(CuraSettingDefinition::unit).ifPresent(unit -> entry.put("unit", unit));
		}
		return json;
	}

	/** @throws IllegalArgumentException if {@code key} isn't an overridable setting */
	static void requireKnown(String key)
	{
		if (!SPECS.containsKey(key))
			throw new IllegalArgumentException("'" + key + "' is not an overridable print setting");
	}

	/**
	 * Checks {@code raw} against {@code key}'s type and range and returns it as the Java type a
	 * profile stores ({@code Double}, {@code Integer}, {@code Boolean} or {@code String}), so a
	 * JSON {@code 30} for a float setting still equals the bundled {@code 30.0}.
	 *
	 * @throws IllegalArgumentException for an unknown key, a wrong type, or an out-of-range value
	 */
	static Object normalise(String key, Object raw)
	{
		requireKnown(key);
		Spec spec = SPECS.get(key);

		switch (spec.kind())
		{
			case BOOL:
				if (!(raw instanceof Boolean))
					throw new IllegalArgumentException("'" + key + "' must be true or false");
				return raw;
			case ENUM:
				if (!(raw instanceof String choice) || !spec.choices().contains(choice))
					throw new IllegalArgumentException("'" + key + "' must be one of " + new java.util.TreeSet<>(spec.choices()));
				return raw;
			default:
				if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue()))
					throw new IllegalArgumentException("'" + key + "' must be a number");
				double value = number.doubleValue();
				if (value < spec.min() || value > spec.max())
					throw new IllegalArgumentException("'" + key + "' must be between " + spec.min() + " and " + spec.max());
				if (spec.kind() == Kind.INT)
				{
					if (value != Math.rint(value))
						throw new IllegalArgumentException("'" + key + "' must be a whole number");
					return (int) value;
				}
				return value;
		}
	}

	/**
	 * Keeps {@code brim_line_count} in step with a change of {@code adhesion_type}, so the one
	 * adhesion picker is enough: choosing {@code brim} on a profile with no brim lines overrides the
	 * count to {@link #DEFAULT_BRIM_LINES}; choosing anything else, or clearing the adhesion
	 * override, drops a count override that no longer applies. Does nothing when the caller set the
	 * count itself or didn't touch the adhesion.
	 *
	 * @param profile the selected profile alone, without overrides
	 * @param changes the caller's requested changes, as received
	 * @param updated the overrides after applying {@code changes}; edited in place
	 */
	static void syncBrimLines(RbxPrintProfile profile, Map<String, Object> changes, Map<String, Object> updated)
	{
		if (!changes.containsKey("adhesion_type") || changes.containsKey("brim_line_count"))
			return;

		Object adhesion = updated.containsKey("adhesion_type") ? updated.get("adhesion_type") : valueOf(profile, "adhesion_type");
		if (!"brim".equals(adhesion))
		{
			updated.remove("brim_line_count");
			return;
		}
		Object profileLines = valueOf(profile, "brim_line_count");
		boolean profileHasBrim = profileLines instanceof Number lines && lines.intValue() > 0;
		if (!profileHasBrim)
			updated.put("brim_line_count", DEFAULT_BRIM_LINES);
	}

	/**
	 * Drops a {@code wall_extruder_nr} override when spiralize is switched off. The nozzle choice
	 * only exists in the spiralised view, and nothing reroutes the rest of the print for a plain
	 * print, so a leftover override would put just the walls on the other nozzle. Does nothing when
	 * the caller set the nozzle itself or didn't touch spiralize.
	 *
	 * @param profile the selected profile alone, without overrides
	 * @param changes the caller's requested changes, as received
	 * @param updated the overrides after applying {@code changes}; edited in place
	 */
	static void syncWallNozzle(RbxPrintProfile profile, Map<String, Object> changes, Map<String, Object> updated)
	{
		if (!changes.containsKey("magic_spiralize") || changes.containsKey("wall_extruder_nr"))
			return;

		Object spiral = updated.containsKey("magic_spiralize") ? updated.get("magic_spiralize") : valueOf(profile, "magic_spiralize");
		if (Boolean.TRUE.equals(spiral))
			return;
		// the width override came with the nozzle choice (see syncWallLineWidth): it goes with it
		if (updated.remove("wall_extruder_nr") != null && !changes.containsKey("wall_line_width"))
			updated.remove("wall_line_width");
	}

	/**
	 * Gives the wall line width a default to suit a newly chosen wall nozzle: that nozzle's
	 * diameter, or the profile's own width when the nozzle is the one the profile prints walls
	 * with. Does nothing when the caller set the width itself or didn't choose a nozzle; an index
	 * the head doesn't have is left for validation to reject.
	 *
	 * @param profile   the selected profile alone, without overrides
	 * @param changes   the caller's requested changes, as received
	 * @param updated   the overrides after applying {@code changes}; edited in place
	 * @param nozzleMms the fitted head's nozzle diameters, in nozzle order
	 */
	static void syncWallLineWidth(RbxPrintProfile profile, Map<String, Object> changes, Map<String, Object> updated,
			List<Double> nozzleMms)
	{
		if (!(changes.get("wall_extruder_nr") instanceof Number chosen) || changes.containsKey("wall_line_width"))
			return;
		int nozzle = chosen.intValue();
		if (nozzle < 0 || nozzle >= nozzleMms.size())
			return;

		if (valueOf(profile, "wall_extruder_nr") instanceof Number own && own.intValue() == nozzle)
			updated.remove("wall_line_width");
		else
			updated.put("wall_line_width", Math.round(nozzleMms.get(nozzle) * 100) / 100.0);
	}

	/**
	 * What the engine would use for each setting of {@code profile} — its own value, else what Cura's
	 * formulas derive from its other settings, else the schema's default ({@link DerivedProfileSettings}).
	 * Computed once per profile: it layers the whole ~700-entry schema.
	 */
	static Map<String, Object> effectiveSettings(RbxPrintProfile profile)
	{
		return DerivedProfileSettings.effectiveSettings(profile);
	}

	/** {@code profile}'s effective value for {@code key} — see {@link #effectiveSettings}. */
	static Object valueOf(RbxPrintProfile profile, String key)
	{
		return effectiveSettings(profile).get(key);
	}

	/** Numeric values compare by value ({@code 30} equals {@code 30.0}), everything else by {@code equals}. */
	static boolean sameValue(Object a, Object b)
	{
		if (a instanceof Number x && b instanceof Number y)
			return Math.abs(x.doubleValue() - y.doubleValue()) < 1e-9;
		return java.util.Objects.equals(a, b);
	}

	/**
	 * {@code { <key>: { value, profileValue, overridden } }} for every overridable setting —
	 * {@code value} is what the next slice would use, {@code profileValue} what the selected profile
	 * alone gives, i.e. what a reset returns to, and {@code overridden} whether the project overrides
	 * this very setting. {@code overridden}, not {@code value != profileValue}, is what marks a setting
	 * as changed: a setting Cura derives from another follows an override of its parent without being
	 * overridden itself.
	 */
	static ObjectNode toJson(ObjectMapper mapper, RbxPrintProfile effective, RbxPrintProfile profileOnly, Map<String, Object> overrides)
	{
		ObjectNode json = mapper.createObjectNode();
		Map<String, Object> effectiveValues = effectiveSettings(effective);
		Map<String, Object> profileValues = effectiveSettings(profileOnly);
		for (String key : SPECS.keySet())
		{
			ObjectNode entry = json.putObject(key);
			entry.set("value", mapper.valueToTree(normaliseForJson(key, effectiveValues.get(key))));
			entry.set("profileValue", mapper.valueToTree(normaliseForJson(key, profileValues.get(key))));
			entry.put("overridden", overrides.containsKey(key));
		}
		return json;
	}

	/** Profile values may be an {@code Integer} where the schema says float (or vice versa) — emit the schema's type. */
	private static Object normaliseForJson(String key, Object value)
	{
		if (!(value instanceof Number number))
			return value;
		return SPECS.get(key).kind() == Kind.INT ? (Object) number.intValue() : (Object) number.doubleValue();
	}
}
