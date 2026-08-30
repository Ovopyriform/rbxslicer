package org.rbxslicer.workflow.settings;

import java.util.List;

import org.rbxslicer.printprofile.CuraSettingDefinition;
import org.rbxslicer.printprofile.CuraSettingSchema;

/**
 * Formats a resolved Cura setting value as the raw UTF-8 string
 * {@code org.rbxslicer.curaengine.arcus.SliceRequest}/{@code ArcusExtruderSettings}/
 * {@code ArcusMesh} want — CuraEngine's {@code connect} mode has no settings-default fallback
 * (see that module's CLAUDE.md "Arcus protocol client" section), so every value this module sends
 * must already be in the exact textual form CuraEngine's own {@code Settings::get<T>} parses.
 *
 * <p>Confirmed directly against the real CuraEngine source
 * ({@code Settings.cpp}, pulled locally post-build under {@code ~/.conan2/p/curae<hash>/s/} — see
 * {@code rbxslicer-curaengine}'s CLAUDE.md for why that source is available) rather than guessed:
 * <ul>
 *   <li>{@code bool} — parsed by a case/word list ({@code "true"}/{@code "True"}/{@code "yes"}/
 *       {@code "on"}); this formatter always emits the canonical {@code "true"}/{@code "false"}.</li>
 *   <li>{@code int}/{@code extruder}/{@code optional_extruder} — parsed with {@code atoi}, which
 *       stops at the first non-digit and silently truncates a fractional value; this formatter
 *       rounds to the nearest integer first so a stray {@code 0.9} in profile data doesn't
 *       truncate to {@code 0}.</li>
 *   <li>{@code float} and everything else numeric — parsed with {@code atof}, which accepts
 *       plain decimal and scientific notation (matching {@link Double#toString}'s output), so no
 *       special-casing is needed beyond avoiding {@code NaN}/{@code Infinity}.</li>
 *   <li>{@code [int]} (and by the same regex, any numeric list type) — parsed by a regex matching
 *       one or more comma-separated numbers inside brackets, tolerant of whitespace around each
 *       element; this formatter emits the compact {@code "[1,2,3]"} form.</li>
 * </ul>
 */
public final class CuraValueFormatter
{
	private CuraValueFormatter()
	{
	}

	/**
	 * @param settingId Cura setting id, used to look up {@link CuraSettingSchema} for the
	 *        {@code int}/{@code extruder}/{@code optional_extruder} vs. {@code float} distinction
	 *        — a plain {@code instanceof Integer} check on {@code value} isn't reliable, since
	 *        JSON-sourced settings may already carry an {@code Integer} or {@code Double} for the
	 *        same logical type depending on how the value was authored.
	 * @param value the resolved value (String/Number/Boolean/List from a profile map, or a schema
	 *        default) — never {@code null} (callers should omit a key rather than pass {@code null})
	 */
	public static String format(String settingId, Object value)
	{
		@SuppressWarnings("null")
		String type = CuraSettingSchema.get(settingId).map(CuraSettingDefinition::type).orElse(null);
		return formatTyped(type, value);
	}

	private static String formatTyped(String type, Object value)
	{
		if (value instanceof Boolean bool)
			return bool ? "true" : "false";

		if (value instanceof List<?> list)
		{
			StringBuilder result = new StringBuilder("[");
			for (int i = 0; i < list.size(); i++)
			{
				if (i > 0)
					result.append(',');
				result.append(formatTyped(null, list.get(i)));
			}
			return result.append(']').toString();
		}

		if (value instanceof Number number)
			return isIntegerType(type) ? Long.toString(Math.round(number.doubleValue())) : formatDecimal(number.doubleValue());

		return String.valueOf(value);
	}

	private static boolean isIntegerType(String type)
	{
		return "int".equals(type) || "extruder".equals(type) || "optional_extruder".equals(type);
	}

	private static String formatDecimal(double value)
	{
		if (Double.isNaN(value) || Double.isInfinite(value))
			throw new IllegalArgumentException("Cannot format non-finite value for CuraEngine: " + value);
		return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
	}
}
