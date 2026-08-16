package org.rbxslicer.project.data;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Every input that determined a cached slice — written to {@code gcode/settings.json} alongside
 * {@code output.gcode} and the resolved {@code gcode/profile.rbxprintprofile}. A project holds at
 * most one slice at a time (it is defined against a single printer); re-slicing replaces this
 * record and the gcode together.
 *
 * <p>A {@code record} rather than a plain class specifically so {@link #equals(Object)} is
 * available for free — staleness detection is "does a freshly built record equal this one",
 * excluding {@link #slicedAt}. {@code profileId} plus the resolved profile document stored
 * alongside is what determines equality of the settings that actually matter; {@code slicedAt} is
 * a timestamp, not an input.
 */
public record GcodeSettingsData(
		int version,
		String slicedAt,
		String printerModelId,
		String headTypeCode,
		String profileId,
		String geometryHash,
		List<GcodeMaterialRecord> materials,
		boolean safetyFeaturesRequired,
		EngineInfo engine)
{
	@JsonCreator
	public GcodeSettingsData(
			@JsonProperty("version") int version,
			@JsonProperty("slicedAt") String slicedAt,
			@JsonProperty("printerModelId") String printerModelId,
			@JsonProperty("headTypeCode") String headTypeCode,
			@JsonProperty("profileId") String profileId,
			@JsonProperty("geometryHash") String geometryHash,
			@JsonProperty("materials") List<GcodeMaterialRecord> materials,
			@JsonProperty("safetyFeaturesRequired") boolean safetyFeaturesRequired,
			@JsonProperty("engine") EngineInfo engine)
	{
		this.version = version;
		this.slicedAt = slicedAt;
		this.printerModelId = printerModelId;
		this.headTypeCode = headTypeCode;
		this.profileId = profileId;
		this.geometryHash = geometryHash;
		this.materials = materials != null ? materials : new ArrayList<>();
		this.safetyFeaturesRequired = safetyFeaturesRequired;
		this.engine = engine;
	}

	/**
	 * Whether {@code current} (freshly built from the project's live state) differs from this
	 * cached record in anything that would change the sliced output. Ignores {@link #slicedAt}.
	 */
	public boolean isStaleAgainst(GcodeSettingsData current)
	{
		return !this.withoutTimestamp().equals(current.withoutTimestamp());
	}

	private GcodeSettingsData withoutTimestamp()
	{
		return new GcodeSettingsData(version, null, printerModelId, headTypeCode, profileId,
				geometryHash, materials, safetyFeaturesRequired, engine);
	}
}
