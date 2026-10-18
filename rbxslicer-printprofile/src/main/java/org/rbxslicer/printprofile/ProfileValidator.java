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
 *   <li>an {@code extruder}/{@code optional_extruder}-typed setting (e.g. {@code wall_extruder_nr})
 *       whose value is out of range for this profile's own {@code machine_extruder_count} — Cura's
 *       own extruder indices are 0-based, so for a 2-extruder machine only {@code 0}/{@code 1} (or
 *       {@code -1}, {@code optional_extruder}'s "use the mesh's own extruder" sentinel) are valid.
 *       Concretely caught a real migration bug: the legacy {@code RBX01-DM} profile shipped
 *       {@code 2} for several of these keys — see {@code checkExtruderRanges}.</li>
 *   <li>{@code roboxSettings.firstLayerNozzle} out of range for this profile's own nozzle count
 *       ({@code roboxSettings.ejectionVolume}'s length — a Robox nozzle index, distinct from a
 *       Cura extruder index and outside {@link CuraSettingSchema}'s vocabulary, so
 *       {@code checkExtruderRanges} can't see it). Caught the same class of legacy migration bug
 *       as above: the legacy {@code RBX01-DM} profile shipped a literal {@code 2} here for a
 *       two-nozzle head — see {@code checkNozzleIndexRange}.</li>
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

		int ejectionNozzles = nozzleCount(robox.get("ejectionVolume"));
		int partialBNozzles = nozzleCount(robox.get("partialBMinimum"));
		if (ejectionNozzles > 0 && partialBNozzles > 0 && ejectionNozzles != partialBNozzles)
			errors.add("roboxSettings.ejectionVolume has " + ejectionNozzles + " nozzles but partialBMinimum has " + partialBNozzles);

		checkUnknownKeys(settings, "settings", warnings);
		for (Map<String, Object> perExtruder : resolved.getExtruderSettings())
			checkUnknownKeys(perExtruder, "extruderSettings", warnings);

		checkExtruderRanges(settings, errors);
		checkNozzleIndexRange(robox, errors);

		return new ValidationResult(List.copyOf(errors), List.copyOf(warnings));
	}

	/**
	 * Every {@code extruder}/{@code optional_extruder}-typed setting present in {@code settings}
	 * must resolve to a valid extruder index for this profile's own declared extruder count
	 * ({@code machine_extruder_count}, or {@code extruders_enabled_count} if larger) — {@code 0} to
	 * {@code count - 1}, or
	 * {@code -1} ({@code optional_extruder}'s "unset — use the mesh's own extruder" sentinel,
	 * never valid for a plain {@code extruder}-typed key). Skipped entirely if
	 * {@code machine_extruder_count} itself isn't present as a number — that's already reported by
	 * {@link #REQUIRED_SETTINGS} today only for a handful of keys, not this one, so a profile
	 * missing it just isn't range-checked rather than producing a confusing secondary error.
	 */
	private static void checkExtruderRanges(Map<String, Object> settings, List<String> errors)
	{
		if (!(settings.get("machine_extruder_count") instanceof Number countNumber))
			return;
		// The single-material heads model their fine and coarse nozzle as two Cura extruders on one
		// physical extruder: machine_extruder_count is 1 but extruders_enabled_count is 2, and both
		// nozzles are addressable (rbxslicer-workflow sends the nozzle count as machine_extruder_count).
		int extruderCount = countNumber.intValue();
		if (settings.get("extruders_enabled_count") instanceof Number enabledNumber)
			extruderCount = Math.max(extruderCount, enabledNumber.intValue());

		for (String id : CuraSettingSchema.allSettingIds())
		{
			CuraSettingDefinition definition = CuraSettingSchema.get(id).orElseThrow();
			boolean isExtruderSetting = "extruder".equals(definition.type()) || "optional_extruder".equals(definition.type());
			if (!isExtruderSetting || !(settings.get(id) instanceof Number valueNumber))
				continue;

			int value = valueNumber.intValue();
			boolean validUnset = value == -1 && "optional_extruder".equals(definition.type());
			if (!validUnset && (value < 0 || value >= extruderCount))
				errors.add("settings." + id + " (" + value + ") is out of range for machine_extruder_count " + extruderCount);
		}
	}

	/**
	 * {@code roboxSettings.firstLayerNozzle} must resolve to a valid Robox nozzle index —
	 * {@code 0} to {@code nozzleCount - 1}, where {@code nozzleCount} comes from
	 * {@code roboxSettings.ejectionVolume}'s shape: a {@code List} on the two-nozzle valved heads
	 * ({@code size()}), a bare scalar {@code Number} on the single-nozzle unvalved heads
	 * ({@code 1}). Skipped if {@code ejectionVolume} is neither — {@link #checkNumberList} already
	 * reports that shape problem separately, and piling a confusing secondary error on top would
	 * only obscure it. Unlike {@link #checkExtruderRanges}, there is no valid "unset" sentinel here.
	 */
	private static void checkNozzleIndexRange(Map<String, Object> robox, List<String> errors)
	{
		Object ejectionVolume = robox.get("ejectionVolume");
		int nozzleCount;
		if (ejectionVolume instanceof List<?> list)
			nozzleCount = list.size();
		else if (ejectionVolume instanceof Number)
			nozzleCount = 1;
		else
			return;

		if (!(robox.get("firstLayerNozzle") instanceof Number nozzleNumber))
			return;

		int nozzle = nozzleNumber.intValue();
		if (nozzle < 0 || nozzle >= nozzleCount)
			errors.add("roboxSettings.firstLayerNozzle (" + nozzle + ") is out of range for nozzle count " + nozzleCount);
	}

	private static void checkNumberList(Map<String, Object> robox, String key, List<String> errors)
	{
		Object value = robox.get(key);
		if (value instanceof Number)
			return; // a single-nozzle unvalved head's bare scalar — one nozzle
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

	/** Nozzles a per-nozzle roboxSettings value describes: a list's size, 1 for a bare number, else 0. */
	private static int nozzleCount(Object value)
	{
		if (value instanceof List<?> list)
			return list.size();
		return value instanceof Number ? 1 : 0;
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
