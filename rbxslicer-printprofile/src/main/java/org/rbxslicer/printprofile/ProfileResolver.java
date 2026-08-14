package org.rbxslicer.printprofile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Merges a head's base profile with a quality delta into one effective profile.
 *
 * <p>This is a second, orthogonal inheritance axis on top of the bundled/user override the
 * {@link PrintProfileLibraryManager} already applies: that manager decides which base and which
 * delta are in effect (bundled default vs. user override); this class decides how those two
 * profiles combine into one.
 *
 * <p>Merge rule, applied independently to {@code settings}, each positional entry of {@code
 * extruderSettings}, and {@code roboxSettings}: start from the base map, then for every key in
 * the delta map — a present value overwrites (or adds) the key, an explicit {@code null} value
 * removes the key entirely. Keys the delta does not mention are left untouched. Applying an empty
 * delta (the legacy {@code Normal.roboxprofile} case) yields a profile equal to the base.
 */
public final class ProfileResolver
{
	private ProfileResolver()
	{
	}

	/**
	 * @param base  the head's {@value RbxPrintProfile#BASE_PROFILE_ID} profile
	 * @param delta a quality profile for the same head type, or {@code null}/the base itself to
	 *              resolve the base unchanged
	 * @return a new, fully merged {@link RbxPrintProfile} carrying the delta's id and name
	 */
	public static RbxPrintProfile resolve(RbxPrintProfile base, RbxPrintProfile delta)
	{
		if (base == null)
			throw new IllegalArgumentException("base must not be null");

		if (delta == null || delta == base)
			return base;

		if (base.getHeadType() != null && delta.getHeadType() != null
				&& !base.getHeadType().equals(delta.getHeadType()))
			throw new IllegalArgumentException("Cannot resolve a delta for head type '" + delta.getHeadType()
					+ "' against a base profile for head type '" + base.getHeadType() + "'");

		Map<String, Object> settings = mergeMap(base.getSettings(), delta.getSettings());
		Map<String, Object> roboxSettings = mergeMap(base.getRoboxSettings(), delta.getRoboxSettings());
		List<Map<String, Object>> extruderSettings = mergeExtruderSettings(base.getExtruderSettings(), delta.getExtruderSettings());

		return new RbxPrintProfile(delta.getId(), delta.getName(), base.getHeadType(), settings, extruderSettings, roboxSettings);
	}

	private static Map<String, Object> mergeMap(Map<String, Object> base, Map<String, Object> delta)
	{
		Map<String, Object> merged = new LinkedHashMap<>(base);
		for (Map.Entry<String, Object> entry : delta.entrySet())
		{
			if (entry.getValue() == null)
				merged.remove(entry.getKey());
			else
				merged.put(entry.getKey(), entry.getValue());
		}
		return merged;
	}

	private static List<Map<String, Object>> mergeExtruderSettings(
			List<Map<String, Object>> base, List<Map<String, Object>> delta)
	{
		int size = Math.max(base.size(), delta.size());
		List<Map<String, Object>> merged = new ArrayList<>(size);
		for (int i = 0; i < size; i++)
		{
			Map<String, Object> baseForExtruder = i < base.size() ? base.get(i) : Map.of();
			Map<String, Object> deltaForExtruder = i < delta.size() ? delta.get(i) : Map.of();
			merged.add(mergeMap(baseForExtruder, deltaForExtruder));
		}
		return merged;
	}
}
