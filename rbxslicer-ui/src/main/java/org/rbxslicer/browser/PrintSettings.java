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
 * nine, and a value outside its sliders' range is a bug in the caller. Ranges are the design's
 * own slider ranges. Thickness controls store <em>counts</em> ({@code wall_line_count},
 * {@code bottom_layers}) because CuraEngine reads those, not {@code wall_thickness}/
 * {@code bottom_thickness}, which Cura's frontend derives them from — the UI does that
 * arithmetic.
 */
final class PrintSettings
{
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
		SPECS.put("adhesion_type", new Spec(Kind.ENUM, 0, 0, Set.of("none", "skirt", "brim", "raft")));
		SPECS.put("magic_spiralize", new Spec(Kind.BOOL, 0, 0, null));
		SPECS.put("wall_line_width", Spec.number(Kind.FLOAT, 0.1, 2.0));
		SPECS.put("bottom_layers", Spec.number(Kind.INT, 0, 60));
		SPECS.put("smooth_spiralized_contours", new Spec(Kind.BOOL, 0, 0, null));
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
