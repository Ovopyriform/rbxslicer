package org.rbxslicer.workflow.settings;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.rbxslicer.printprofile.CuraSettingDefinition;
import org.rbxslicer.printprofile.CuraSettingSchema;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.printprofile.curaengine.CuraConfigEmitter;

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
 * the three settings the profiles' own density and line-width keys feed, and the children of the
 * parent keys the bundled profiles set (speeds, support distance/width/pattern, skin pre-shrink and
 * expansion): the profiles set the parent, Cura's formulas hand its value down, and CuraEngine
 * reads the child — so a child left at its literal default silently ignores the profile. Legacy
 * sent each of these explicitly. A profile that sets one of these keys itself is left exactly as
 * written — the profile wins over the formula, as it would in Cura.
 *
 * <p>The whole speed family is here — Cura's {@code speed_print} tree (walls, top/bottom, support and
 * its interface, the roofing/flooring variants, first layer, skirt/brim, ironing, the raft speeds,
 * and {@code speed_travel}, which follows the print speed while spiralizing) — so a profile or an
 * override that sets any parent in it reaches every child, and a profile that sets none still gets
 * Cura's own proportions rather than 60 mm/s everywhere. Other formulas are only those the bundled
 * profiles feed: add more when a profile starts relying on their source keys. The one exception is the
 * support wall: CuraEngine 5.14 reads {@code support_wall_thickness} (and the enlarged one), no longer
 * {@code support_wall_count}, so both thicknesses follow the count × {@code support_line_width} whether
 * or not a profile sets a count. The support base's height and width are derived too, though no profile
 * sets their parents: at their literal default of zero, switching a support base on would print nothing.
 * Not derived on purpose:
 * {@code bridge_wall_speed}/{@code bridge_skin_speed} (they also depend on the per-extruder
 * {@code cool_min_speed}, which this global map does not carry) and the jerk family.
 */
public final class DerivedProfileSettings
{
	/** {@code child = parent * mul / div} — Cura's own operation order, so the doubles match its. */
	private record Derivation(String child, String parent, double mul, double div)
	{
		static Derivation copy(String child, String parent)
		{
			return new Derivation(child, parent, 1, 1);
		}
	}

	/**
	 * Child settings whose Cura formula is a plain copy of a parent, or a parent scaled by a constant,
	 * in dependency order (a parent is always listed before its children): the speed tree, the support
	 * roof/floor width and pattern that follow the interface's own, the support top distance, and the
	 * top/bottom skin pre-shrink and expansion.
	 */
	private static final List<Derivation> DERIVATIONS = List.of(
			// speed_print's direct children
			new Derivation("speed_wall", "speed_print", 1, 2),
			new Derivation("speed_topbottom", "speed_print", 1, 2),
			new Derivation("speed_layer_0", "speed_print", 30, 60),
			Derivation.copy("speed_infill", "speed_print"),
			Derivation.copy("speed_support", "speed_print"),
			Derivation.copy("speed_prime_tower", "speed_print"),
			// walls
			Derivation.copy("speed_wall_0", "speed_wall"),
			new Derivation("speed_wall_x", "speed_wall", 2, 1),
			Derivation.copy("speed_wall_0_roofing", "speed_wall_0"),
			Derivation.copy("speed_wall_0_flooring", "speed_wall_0"),
			Derivation.copy("speed_wall_x_roofing", "speed_wall_x"),
			Derivation.copy("speed_wall_x_flooring", "speed_wall_x"),
			// top/bottom
			Derivation.copy("speed_roofing", "speed_topbottom"),
			Derivation.copy("speed_flooring", "speed_topbottom"),
			new Derivation("speed_ironing", "speed_topbottom", 20, 30),
			// support
			Derivation.copy("speed_support_infill", "speed_support"),
			new Derivation("speed_support_interface", "speed_support", 1, 1.5),
			Derivation.copy("speed_support_roof", "speed_support_interface"),
			Derivation.copy("speed_support_bottom", "speed_support_interface"),
			// first layer, skirt and brim
			Derivation.copy("speed_print_layer_0", "speed_layer_0"),
			Derivation.copy("skirt_brim_speed", "speed_layer_0"),
			// raft
			new Derivation("raft_speed", "speed_print", 30, 60),
			new Derivation("raft_base_speed", "raft_speed", 0.75, 1),
			new Derivation("raft_interface_speed", "raft_speed", 0.75, 1),
			Derivation.copy("raft_surface_speed", "raft_speed"),
			// not speeds
			Derivation.copy("support_top_distance", "support_z_distance"),
			Derivation.copy("support_roof_line_width", "support_interface_line_width"),
			Derivation.copy("support_bottom_line_width", "support_interface_line_width"),
			Derivation.copy("support_roof_pattern", "support_interface_pattern"),
			Derivation.copy("support_bottom_pattern", "support_interface_pattern"),
			Derivation.copy("top_skin_preshrink", "skin_preshrink"),
			Derivation.copy("bottom_skin_preshrink", "skin_preshrink"),
			Derivation.copy("top_skin_expand_distance", "expand_skins_expand_distance"),
			Derivation.copy("bottom_skin_expand_distance", "expand_skins_expand_distance"),
			Derivation.copy("support_enlarged_wall_thickness", "support_wall_thickness"),
			Derivation.copy("support_base_height", "layer_height"),
			Derivation.copy("support_inside_base_height", "support_base_height"),
			Derivation.copy("support_outside_base_height", "support_base_height"));

	private DerivedProfileSettings()
	{
	}

	/**
	 * What the engine will use for every setting of {@code resolved}: the schema's literal defaults,
	 * the profile's own settings (as {@link CuraConfigEmitter} resolves them), then the derived ones —
	 * the same layering {@link CuraSettingsAssembler} gives the global map, minus the printer's own
	 * Cura settings, the machine geometry and the material. For showing a profile's effective values
	 * (the Advanced print settings dialog), where a child nothing set would otherwise read as its
	 * schema default.
	 *
	 * @param resolved a resolved (base + delta, overrides applied) profile
	 * @return a new, mutable map
	 */
	public static Map<String, Object> effectiveSettings(RbxPrintProfile resolved)
	{
		Map<String, Object> global = new LinkedHashMap<>();
		for (String id : CuraSettingSchema.allSettingIds())
		{
			Object defaultValue = CuraSettingSchema.get(id).map(CuraSettingDefinition::defaultValue).orElse(null);
			if (defaultValue != null)
				global.put(id, defaultValue);
		}
		global.putAll(CuraConfigEmitter.emit(resolved).global());
		apply(global, resolved.getSettings());
		return global;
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

		// Cura's speed_travel is the print speed while spiralizing (a spiral has no real travel moves), else 120
		if (Boolean.TRUE.equals(global.get("magic_spiralize")) && global.get("speed_print") != null)
			putUnlessExplicit(global, explicit, "speed_travel", global.get("speed_print"));

		// before the derivations, so support_enlarged_wall_thickness copies the derived value
		if (global.get("support_wall_count") instanceof Number count && global.get("support_line_width") instanceof Number width)
			putUnlessExplicit(global, explicit, "support_wall_thickness", count.doubleValue() * width.doubleValue());

		for (Derivation derivation : DERIVATIONS)
		{
			Object parent = global.get(derivation.parent());
			if (parent == null)
				continue;
			if (derivation.mul() == 1 && derivation.div() == 1)
				putUnlessExplicit(global, explicit, derivation.child(), parent);
			else if (parent instanceof Number number)
				putUnlessExplicit(global, explicit, derivation.child(), number.doubleValue() * derivation.mul() / derivation.div());
		}

		Double supportBaseWidth = supportBaseWidth(global);
		if (supportBaseWidth != null)
			putUnlessExplicit(global, explicit, "support_base_width", supportBaseWidth);
		if (global.get("support_base_width") instanceof Number base && global.get("support_brim_width") instanceof Number brim)
		{
			putUnlessExplicit(global, explicit, "support_base_inside_width", Math.min(brim.doubleValue(), base.doubleValue()));
			putUnlessExplicit(global, explicit, "support_base_outside_width", base);
		}

		Double supportBottomDistance = supportBottomDistance(global);
		if (supportBottomDistance != null)
			putUnlessExplicit(global, explicit, "support_bottom_distance", supportBottomDistance);

		Double travelSpeedLayer0 = travelSpeedLayer0(global);
		if (travelSpeedLayer0 != null)
			putUnlessExplicit(global, explicit, "speed_travel_layer_0", travelSpeedLayer0);
	}

	/**
	 * Cura's {@code support_base_width}: the adhesion {@code brim_width} while the outer support base is
	 * on, else the support's own {@code support_brim_width}. {@code null} when there is no support brim
	 * width.
	 */
	private static Double supportBaseWidth(Map<String, Object> global)
	{
		if (!(global.get("support_brim_width") instanceof Number supportBrimWidth))
			return null;
		if (Boolean.TRUE.equals(global.get("support_outer_brim_enable")) && global.get("brim_width") instanceof Number brimWidth)
			return brimWidth.doubleValue();
		return supportBrimWidth.doubleValue();
	}

	/**
	 * Cura's {@code support_bottom_distance}: the support Z distance, but none at all unless the
	 * support may rest on the model ({@code support_type == everywhere}) — a plate-only support has
	 * no model underneath to leave a gap to. {@code null} when the Z distance isn't a number.
	 */
	private static Double supportBottomDistance(Map<String, Object> global)
	{
		if (!(global.get("support_z_distance") instanceof Number distance))
			return null;
		return "everywhere".equals(String.valueOf(global.get("support_type"))) ? distance.doubleValue() : 0.0;
	}

	/**
	 * Cura's {@code speed_travel_layer_0}: the first-layer print speed scaled by the same ratio as
	 * travel to print speed, {@code speed_layer_0 * speed_travel / speed_print}. {@code null} when
	 * an input is missing, isn't a number, or the print speed is zero.
	 */
	private static Double travelSpeedLayer0(Map<String, Object> global)
	{
		if (!(global.get("speed_layer_0") instanceof Number layer0)
				|| !(global.get("speed_travel") instanceof Number travel)
				|| !(global.get("speed_print") instanceof Number print)
				|| print.doubleValue() == 0)
			return null;
		return layer0.doubleValue() * travel.doubleValue() / print.doubleValue();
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
