package org.rbxslicer.workflow.settings;

import java.util.Map;

/**
 * Cura settings that Cura's own frontend computes from other settings by formula, but which
 * CuraEngine's {@code connect} mode only ever <em>reads</em> — and for which
 * {@link org.rbxslicer.printprofile.CuraSettingSchema} can only carry a literal default (the
 * formula is dropped when the schema is distilled). Left alone they would sit at that default
 * whatever the profile says: an {@code infill_sparse_density} of 20% and of 40% would both slice
 * with {@code infill_line_distance} 2 mm, and a {@code wall_line_width} of 0.6 would still print
 * 0.4 mm walls.
 *
 * <p>The legacy {@code slicermapping.dat} computed exactly these from the Robox profile keys; the
 * {@code .rbxprintprofile} format stores Cura's own ids instead (see
 * {@code RBXPRINTPROFILE_FORMAT.md}) and nothing took over the arithmetic. This class does, for
 * the three settings the profiles' own density and line-width keys feed. A profile that sets one
 * of these keys itself is left exactly as written — the profile wins over the formula, as it
 * would in Cura.
 */
final class DerivedProfileSettings
{
	private DerivedProfileSettings()
	{
	}

	/**
	 * @param global   the request's global map with the schema defaults and the resolved profile
	 *                 already merged in; derived values are written into it
	 * @param explicit the resolved profile's own global {@code settings} — which keys it sets itself
	 */
	static void apply(Map<String, Object> global, Map<String, Object> explicit)
	{
		Object wallLineWidth = global.get("wall_line_width");
		if (wallLineWidth != null)
		{
			putUnlessExplicit(global, explicit, "wall_line_width_0", wallLineWidth);
			putUnlessExplicit(global, explicit, "wall_line_width_x", wallLineWidth);
		}

		Double infillLineDistance = infillLineDistance(global);
		if (infillLineDistance != null)
			putUnlessExplicit(global, explicit, "infill_line_distance", infillLineDistance);
	}

	private static void putUnlessExplicit(Map<String, Object> global, Map<String, Object> explicit, String key, Object value)
	{
		if (explicit.get(key) == null)
			global.put(key, value);
	}

	/**
	 * Cura's {@code infill_line_distance} formula: no infill at 0% density, otherwise
	 * {@code line width * 100 / density} scaled by how many lines the pattern lays down per
	 * repeat. {@code null} when an input is missing or isn't a number.
	 */
	private static Double infillLineDistance(Map<String, Object> global)
	{
		if (!(global.get("infill_sparse_density") instanceof Number density)
				|| !(global.get("infill_line_width") instanceof Number lineWidth))
			return null;
		if (density.doubleValue() <= 0)
			return 0.0;
		return lineWidth.doubleValue() * 100 / density.doubleValue() * patternMultiplier(String.valueOf(global.get("infill_pattern")));
	}

	private static double patternMultiplier(String pattern)
	{
		return switch (pattern)
		{
			case "grid", "tetrahedral", "quarter_cubic" -> 2;
			case "triangles", "trihexagon", "cubic", "cubicsubdiv" -> 3;
			case "lightning" -> 1.6;
			default -> 1; // lines, zigzag, cross, cross_3d, concentric, gyroid, ...
		};
	}
}
