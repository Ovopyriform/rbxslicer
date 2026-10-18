package org.rbxslicer.browser;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.rbxslicer.printprofile.CuraSettingDefinition;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.RbxPrintProfile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The fixed set of Cura settings the Prepare view's Print settings panel can override on a
 * project ({@code IProject#getSettingOverrides}), with the type and range each accepts.
 *
 * <p>Deliberately a whitelist, not "any key in the schema": the panel only knows how to edit these
 * thirteen, and a value outside its sliders' range is a bug in the caller. Ranges are the design's
 * own slider ranges. Thickness controls store <em>counts</em> ({@code wall_line_count},
 * {@code bottom_layers}) because CuraEngine reads those, not {@code wall_thickness}/
 * {@code bottom_thickness}, which Cura's frontend derives them from — the UI does that
 * arithmetic.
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
		SPECS.put("support_structure", new Spec(Kind.ENUM, 0, 0, Set.of("normal", "tree")));
		SPECS.put("adhesion_type", new Spec(Kind.ENUM, 0, 0, Set.of("none", "skirt", "brim", "raft")));
		SPECS.put("ironing_enabled", new Spec(Kind.BOOL, 0, 0, null));
		SPECS.put("magic_spiralize", new Spec(Kind.BOOL, 0, 0, null));
		SPECS.put("wall_line_width", Spec.number(Kind.FLOAT, 0.1, 2.0));
		SPECS.put("bottom_layers", Spec.number(Kind.INT, 0, 60));
		SPECS.put("smooth_spiralized_contours", new Spec(Kind.BOOL, 0, 0, null));
		SPECS.put("brim_line_count", Spec.number(Kind.INT, 0, MAX_BRIM_LINES));
		// the nozzle a spiralised print on a single-material head prints with (0 = fine, 1 = coarse);
		// whether the fitted head has that nozzle is the profile validator's call
		SPECS.put("wall_extruder_nr", Spec.number(Kind.INT, 0, 1));
	}

	private PrintSettings()
	{
	}

	/** The overridable setting ids, in the order they are pushed. */
	static List<String> keys()
	{
		return List.copyOf(SPECS.keySet());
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

	/** {@code profile}'s value for {@code key}, else the schema's default — what Cura would use. */
	static Object valueOf(RbxPrintProfile profile, String key)
	{
		Object value = profile.getSettings().get(key);
		if (value != null)
			return value;
		return CuraSettingSchema.get(key).map(CuraSettingDefinition::defaultValue).orElse(null);
	}

	/** Numeric values compare by value ({@code 30} equals {@code 30.0}), everything else by {@code equals}. */
	static boolean sameValue(Object a, Object b)
	{
		if (a instanceof Number x && b instanceof Number y)
			return Math.abs(x.doubleValue() - y.doubleValue()) < 1e-9;
		return java.util.Objects.equals(a, b);
	}

	/**
	 * {@code { <key>: { value, profileValue } }} for every overridable setting — {@code value} is
	 * what the next slice would use, {@code profileValue} what the selected profile alone gives,
	 * i.e. what a reset returns to.
	 */
	static ObjectNode toJson(ObjectMapper mapper, RbxPrintProfile effective, RbxPrintProfile profileOnly)
	{
		ObjectNode json = mapper.createObjectNode();
		for (String key : SPECS.keySet())
		{
			ObjectNode entry = json.putObject(key);
			entry.set("value", mapper.valueToTree(normaliseForJson(key, valueOf(effective, key))));
			entry.set("profileValue", mapper.valueToTree(normaliseForJson(key, valueOf(profileOnly, key))));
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
