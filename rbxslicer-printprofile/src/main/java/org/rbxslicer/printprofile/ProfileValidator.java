package org.rbxslicer.printprofile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Validates a <em>resolved</em> {@link RbxPrintProfile} (see {@link ProfileResolver}) against the
 * two things that can go wrong with a profile assembled from a base plus a caller-editable delta:
 *
 * <ul>
 *   <li>a required key — one {@code org.rbxslicer.printprofile.postprocessor.PostProcessorSettingsAdapter}
 *       demands unconditionally — has been removed by an explicit {@code null} in a delta. Left
 *       unchecked, this surfaces as {@link IllegalStateException} at slice time, far from the
 *       edit that caused it.</li>
 *   <li>a key in {@code settings}/{@code extruderSettings} that {@link CuraSettingSchema} does not
 *       recognise — inert in CuraEngine, so this is a warning, not an error: rejecting it would
 *       make a profile written by a newer build unopenable on an older one.</li>
 * </ul>
 *
 * <p>Deliberately does not depend on {@code rbxslicer-postprocessor} — the required-key list below
 * is a hand-kept mirror of {@code PostProcessorSettingsAdapter}'s requirements, not a call into it,
 * so that a caller validating a profile (e.g. {@code rbxslicer-project} on save) never needs
 * postprocessor types on its classpath. If the adapter's requirements change, update both.
 */
public final class ProfileValidator
{
	private static final String[] REQUIRED_SETTINGS = {
			"wall_line_count", "wall_line_width", "layer_height",
			"infill_extruder_nr", "wall_extruder_nr",
			"support_extruder_nr", "support_interface_extruder_nr"
	};

	private static final String[] REQUIRED_ROBOX_SETTINGS = {
			"firstLayerNozzle", "maxClosesBeforeNozzleReselect"
	};

	private ProfileValidator()
	{
	}

	/**
	 * @param resolved a profile already merged via {@link ProfileResolver} — validating an
	 *                 unresolved delta in isolation would flag every key the base supplies as missing
	 */
	public static ValidationResult validate(RbxPrintProfile resolved)
	{
		List<String> errors = new ArrayList<>();
		List<String> warnings = new ArrayList<>();

		Map<String, Object> settings = resolved.getSettings();
		Map<String, Object> robox = resolved.getRoboxSettings();

		for (String key : REQUIRED_SETTINGS)
			if (!(settings.get(key) instanceof Number))
				errors.add("settings." + key + " is missing or not numeric");

		for (String key : REQUIRED_ROBOX_SETTINGS)
			if (!(robox.get(key) instanceof Number))
				errors.add("roboxSettings." + key + " is missing or not numeric");

		checkNumberList(robox, "ejectionVolume", errors);
		checkNumberList(robox, "partialBMinimum", errors);

		Object ejectionVolume = robox.get("ejectionVolume");
		Object partialBMinimum = robox.get("partialBMinimum");
		if (ejectionVolume instanceof List<?> ev && partialBMinimum instanceof List<?> pb && ev.size() != pb.size())
			errors.add("roboxSettings.ejectionVolume has " + ev.size() + " nozzles but partialBMinimum has " + pb.size());

		checkUnknownKeys(settings, "settings", warnings);
		for (Map<String, Object> perExtruder : resolved.getExtruderSettings())
			checkUnknownKeys(perExtruder, "extruderSettings", warnings);

		return new ValidationResult(List.copyOf(errors), List.copyOf(warnings));
	}

	private static void checkNumberList(Map<String, Object> robox, String key, List<String> errors)
	{
		Object value = robox.get(key);
		if (!(value instanceof List<?> list) || list.isEmpty())
		{
			errors.add("roboxSettings." + key + " is missing or empty");
			return;
		}
		for (Object element : list)
			if (!(element instanceof Number))
			{
				errors.add("roboxSettings." + key + " has a non-numeric entry");
				return;
			}
	}

	private static void checkUnknownKeys(Map<String, Object> map, String mapName, List<String> warnings)
	{
		for (String key : map.keySet())
			if (!CuraSettingSchema.isKnown(key))
				warnings.add(mapName + "." + key + " is not a known Cura setting");
	}

	/**
	 * @param errors   required-key/value failures — a profile with any of these will throw at
	 *                 slice time; callers should reject the save
	 * @param warnings unrecognised keys — inert, safe to persist, worth surfacing to the user
	 */
	public record ValidationResult(List<String> errors, List<String> warnings)
	{
		public boolean isValid()
		{
			return errors.isEmpty();
		}
	}
}
