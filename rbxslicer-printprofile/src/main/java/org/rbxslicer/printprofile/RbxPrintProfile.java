package org.rbxslicer.printprofile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable value object for a single print profile — the in-memory and on-disk (JSON,
 * {@code .rbxprintprofile}) representation.
 *
 * <p>Settings are stored under their native Cura key (e.g. {@code "wall_line_width_0"}), not the
 * legacy Robox key vocabulary — see {@code rbxslicer-printprofile/RBXPRINTPROFILE_FORMAT.md}.
 * JSON field names are a stable wire contract; renaming one is a breaking change for every
 * bundled file and any user profile saved by an older build.
 *
 * <p>A profile is either a head's {@value #BASE_PROFILE_ID} profile (the full setting set for
 * that head type) or a quality delta on top of it ({@code draft}/{@code normal}/{@code fine}, or
 * a custom user id). {@link ProfileResolver} merges a delta onto its base; an explicit {@code
 * null} value in {@link #getSettings()} means "remove this key from the base" rather than "unset".
 *
 * <p>{@code mutable} is deliberately not a field here: whether a profile is user-editable is
 * derived from its load source (bundled classpath resource vs. user directory file) by
 * {@link PrintProfileLibraryManager}, not from any convention in {@link #getId()}.
 */
public final class RbxPrintProfile
{
	/** The id reserved for a head's full base profile — never a quality delta. */
	public static final String BASE_PROFILE_ID = "base";

	private final String id;
	private final String name;
	private final String headType;
	private final Map<String, Object> settings;
	private final List<Map<String, Object>> extruderSettings;
	private final Map<String, Object> roboxSettings;

	@JsonCreator
	public RbxPrintProfile(
			@JsonProperty("id") String id,
			@JsonProperty("name") String name,
			@JsonProperty("headType") String headType,
			@JsonProperty("settings") Map<String, Object> settings,
			@JsonProperty("extruderSettings") List<Map<String, Object>> extruderSettings,
			@JsonProperty("roboxSettings") Map<String, Object> roboxSettings)
	{
		this.id = id;
		this.name = name;
		this.headType = headType;
		this.settings = settings != null ? new LinkedHashMap<>(settings) : new LinkedHashMap<>();
		this.extruderSettings = extruderSettings != null ? copyExtruderSettings(extruderSettings) : new ArrayList<>();
		this.roboxSettings = roboxSettings != null ? new LinkedHashMap<>(roboxSettings) : new LinkedHashMap<>();
	}

	private static List<Map<String, Object>> copyExtruderSettings(List<Map<String, Object>> source)
	{
		List<Map<String, Object>> copy = new ArrayList<>(source.size());
		for (Map<String, Object> perExtruder : source)
			copy.add(perExtruder != null ? new LinkedHashMap<>(perExtruder) : new LinkedHashMap<>());
		return copy;
	}

	/** {@code "base"} for a head's full base profile, otherwise a quality id ({@code "draft"}, …) or a user id. */
	public String getId() { return id; }

	/** Human-friendly name, e.g. {@code "Draft"} or a user-chosen custom profile name. */
	public String getName() { return name; }

	/** The {@code org.rbxslicer.printhead.RbxPrintHead} id this profile applies to, e.g. {@code "RBX01-SM"}. */
	public String getHeadType() { return headType; }

	/**
	 * Global Cura settings by key, JSON-native typed ({@code Double}, {@code Integer}, {@code
	 * Boolean}, {@code String}). In a delta profile, an entry whose value is {@code null} means
	 * "remove this key from the base" when resolved by {@link ProfileResolver}.
	 */
	public Map<String, Object> getSettings() { return settings; }

	/** Per-extruder overrides, index-positional (extruder 0 first). Empty for single-extruder heads with no overrides. */
	public List<Map<String, Object>> getExtruderSettings() { return extruderSettings; }

	/**
	 * Settings with no Cura counterpart, consumed directly by {@code rbxslicer-postprocessor}
	 * (e.g. {@code ejectionVolume}, {@code partialBMinimum}). Never emitted into the Cura config.
	 */
	public Map<String, Object> getRoboxSettings() { return roboxSettings; }

	@JsonIgnore
	public boolean isBaseProfile()
	{
		return BASE_PROFILE_ID.equals(id);
	}

	/** A copy of this profile with a new id and name, all other fields unchanged. */
	public RbxPrintProfile copy(String newId, String newName)
	{
		return new RbxPrintProfile(newId, newName, headType, settings, extruderSettings, roboxSettings);
	}

	@Override
	public String toString()
	{
		return "RbxPrintProfile{"
				+ "id='" + id + '\''
				+ ", name='" + name + '\''
				+ ", headType='" + headType + '\''
				+ ", settings=" + settings.size()
				+ ", extruders=" + extruderSettings.size()
				+ '}';
	}

	/**
	 * Value equality over all six wire fields — used to compare a resolved profile against a
	 * previously cached one (e.g. gcode staleness detection), not as an object-identity substitute.
	 */
	@Override
	public boolean equals(Object o)
	{
		if (this == o)
			return true;
		if (!(o instanceof RbxPrintProfile other))
			return false;
		return Objects.equals(id, other.id)
				&& Objects.equals(name, other.name)
				&& Objects.equals(headType, other.headType)
				&& Objects.equals(settings, other.settings)
				&& Objects.equals(extruderSettings, other.extruderSettings)
				&& Objects.equals(roboxSettings, other.roboxSettings);
	}

	@Override
	public int hashCode()
	{
		return Objects.hash(id, name, headType, settings, extruderSettings, roboxSettings);
	}
}
