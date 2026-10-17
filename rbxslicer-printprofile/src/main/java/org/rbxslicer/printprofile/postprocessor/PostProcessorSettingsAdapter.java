package org.rbxslicer.printprofile.postprocessor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.rbxslicer.postprocessor.settings.NozzleSettings;
import org.rbxslicer.postprocessor.settings.PostProcessorSettings;
import org.rbxslicer.printprofile.RbxPrintProfile;

/**
 * Builds the {@code rbxslicer-postprocessor} settings input ({@link PostProcessorSettings} /
 * {@link NozzleSettings}) from a resolved {@link RbxPrintProfile} (see {@code ProfileResolver}).
 * This is the one home for the percent→fraction conversion {@link NozzleSettings}'s own javadoc
 * requires of every caller: the legacy {@code .roboxprofile} stored {@code partialBMinimum} as a
 * percent (e.g. {@code 50}), {@link NozzleSettings#partialBMinimum()} wants a 0–1 fraction.
 *
 * <p>Nozzle count is the length of {@code roboxSettings.ejectionVolume}, not
 * {@code RbxPrintHead.getNozzles().size()} — see {@link PostProcessorSettings}'s own javadoc for
 * why that is the correct source (single-material heads report one nozzle per physical orifice,
 * but a dual-nozzle single-extruder head still counts as one "nozzle" here per the legacy
 * per-extruder colon-vector convention this format preserves in {@code roboxSettings}).
 *
 * <p>{@code infillLayerThicknessDisplay}/{@code fillExtrusionWidthMmDisplay} are best-effort:
 * the legacy record echoes the profile file's raw text verbatim into a GCode header comment;
 * this format stores typed values, so the display string is re-rendered from the typed value
 * and is not guaranteed byte-identical to what the legacy profile file's text would have printed
 * (e.g. a stored {@code 1.0} renders as {@code "1.0"}, not a preserved {@code "1"}).
 */
public final class PostProcessorSettingsAdapter
{
	private PostProcessorSettingsAdapter()
	{
	}

	public static PostProcessorSettings toPostProcessorSettings(RbxPrintProfile profile)
	{
		Map<String, Object> settings = profile.getSettings();
		Map<String, Object> robox = profile.getRoboxSettings();

		List<Number> ejectionVolume = requireNumberList(robox, "ejectionVolume", profile);
		List<Number> partialBMinimum = requireNumberList(robox, "partialBMinimum", profile);
		if (ejectionVolume.size() != partialBMinimum.size())
			throw new IllegalStateException("Profile '" + profile.getHeadType() + "/" + profile.getId()
					+ "': ejectionVolume has " + ejectionVolume.size() + " nozzles but partialBMinimum has "
					+ partialBMinimum.size());

		List<NozzleSettings> nozzles = new ArrayList<>(ejectionVolume.size());
		for (int i = 0; i < ejectionVolume.size(); i++)
			nozzles.add(new NozzleSettings(ejectionVolume.get(i).floatValue(), partialBMinimum.get(i).floatValue() / 100f));

		return new PostProcessorSettings(
				requireInt(settings, "wall_line_count", profile),
				requireFloat(settings, "wall_line_width", profile),
				requireRoboxInt(robox, "firstLayerNozzle", profile),
				requireInt(settings, "infill_extruder_nr", profile),
				requireInt(settings, "wall_extruder_nr", profile),
				requireInt(settings, "support_extruder_nr", profile),
				requireInt(settings, "support_interface_extruder_nr", profile),
				optionalBoolean(settings, "infill_before_walls", false),
				optionalBoolean(robox, "support_after_model", false),
				optionalBoolean(settings, "magic_spiralize", false),
				requireFloat(settings, "layer_height", profile),
				requireRoboxInt(robox, "maxClosesBeforeNozzleReselect", profile),
				nozzles,
				displayString(robox, "infillLayerThickness"),
				displayString(settings, "infill_line_width"));
	}

	private static Optional<String> displayString(Map<String, Object> map, String key)
	{
		Object value = map.get(key);
		return value == null ? Optional.empty() : Optional.of(String.valueOf(value));
	}

	private static int requireInt(Map<String, Object> settings, String key, RbxPrintProfile profile)
	{
		return requireNumber(settings, key, profile, "settings").intValue();
	}

	private static float requireFloat(Map<String, Object> settings, String key, RbxPrintProfile profile)
	{
		return requireNumber(settings, key, profile, "settings").floatValue();
	}

	private static int requireRoboxInt(Map<String, Object> robox, String key, RbxPrintProfile profile)
	{
		return requireNumber(robox, key, profile, "roboxSettings").intValue();
	}

	private static Number requireNumber(Map<String, Object> map, String key, RbxPrintProfile profile, String mapName)
	{
		Object value = map.get(key);
		if (!(value instanceof Number number))
			throw new IllegalStateException("Profile '" + profile.getHeadType() + "/" + profile.getId()
					+ "' is missing required " + mapName + "." + key);
		return number;
	}

	@SuppressWarnings("unchecked")
	private static List<Number> requireNumberList(Map<String, Object> robox, String key, RbxPrintProfile profile)
	{
		Object value = robox.get(key);
		if (value instanceof Number scalar)
			return List.of(scalar); // a single-nozzle unvalved head stores one bare number, not a list
		if (!(value instanceof List<?> list) || list.isEmpty())
			throw new IllegalStateException("Profile '" + profile.getHeadType() + "/" + profile.getId()
					+ "' is missing required roboxSettings." + key);
		for (Object element : list)
			if (!(element instanceof Number))
				throw new IllegalStateException("Profile '" + profile.getHeadType() + "/" + profile.getId()
						+ "' has a non-numeric entry in roboxSettings." + key);
		return (List<Number>) list;
	}

	private static boolean optionalBoolean(Map<String, Object> map, String key, boolean defaultValue)
	{
		Object value = map.get(key);
		return value instanceof Boolean bool ? bool : defaultValue;
	}
}
