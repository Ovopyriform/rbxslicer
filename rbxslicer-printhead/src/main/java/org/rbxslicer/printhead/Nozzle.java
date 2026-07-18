package org.rbxslicer.printhead;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A single nozzle on a print head: its diameter, its default/min/max travel offsets from the
 * head's reference position on each axis, and which extruder feeds it. {@code associatedExtruder}
 * is the extruder letter (e.g. {@code "D"}, {@code "E"}), matching
 * {@code org.openautomaker.base.printerControl.model.Extruder} in the legacy app.
 */
public final class Nozzle
{
	private final float diameterMm;

	private final float defaultXOffsetMm;
	private final float minXOffsetMm;
	private final float maxXOffsetMm;

	private final float defaultYOffsetMm;
	private final float minYOffsetMm;
	private final float maxYOffsetMm;

	private final float defaultZOffsetMm;
	private final float minZOffsetMm;
	private final float maxZOffsetMm;

	private final float defaultBOffsetMm;
	private final float minBOffsetMm;
	private final float maxBOffsetMm;

	private final float defaultExtrusionWidthMm;
	private final float minExtrusionWidthMm;
	private final float maxExtrusionWidthMm;

	private final String associatedExtruder;

	@JsonCreator
	public Nozzle(
			@JsonProperty("diameterMm") float diameterMm,
			@JsonProperty("defaultXOffsetMm") float defaultXOffsetMm,
			@JsonProperty("minXOffsetMm") float minXOffsetMm,
			@JsonProperty("maxXOffsetMm") float maxXOffsetMm,
			@JsonProperty("defaultYOffsetMm") float defaultYOffsetMm,
			@JsonProperty("minYOffsetMm") float minYOffsetMm,
			@JsonProperty("maxYOffsetMm") float maxYOffsetMm,
			@JsonProperty("defaultZOffsetMm") float defaultZOffsetMm,
			@JsonProperty("minZOffsetMm") float minZOffsetMm,
			@JsonProperty("maxZOffsetMm") float maxZOffsetMm,
			@JsonProperty("defaultBOffsetMm") float defaultBOffsetMm,
			@JsonProperty("minBOffsetMm") float minBOffsetMm,
			@JsonProperty("maxBOffsetMm") float maxBOffsetMm,
			@JsonProperty("defaultExtrusionWidthMm") float defaultExtrusionWidthMm,
			@JsonProperty("minExtrusionWidthMm") float minExtrusionWidthMm,
			@JsonProperty("maxExtrusionWidthMm") float maxExtrusionWidthMm,
			@JsonProperty("associatedExtruder") String associatedExtruder)
	{
		this.diameterMm = diameterMm;
		this.defaultXOffsetMm = defaultXOffsetMm;
		this.minXOffsetMm = minXOffsetMm;
		this.maxXOffsetMm = maxXOffsetMm;
		this.defaultYOffsetMm = defaultYOffsetMm;
		this.minYOffsetMm = minYOffsetMm;
		this.maxYOffsetMm = maxYOffsetMm;
		this.defaultZOffsetMm = defaultZOffsetMm;
		this.minZOffsetMm = minZOffsetMm;
		this.maxZOffsetMm = maxZOffsetMm;
		this.defaultBOffsetMm = defaultBOffsetMm;
		this.minBOffsetMm = minBOffsetMm;
		this.maxBOffsetMm = maxBOffsetMm;
		this.defaultExtrusionWidthMm = defaultExtrusionWidthMm;
		this.minExtrusionWidthMm = minExtrusionWidthMm;
		this.maxExtrusionWidthMm = maxExtrusionWidthMm;
		this.associatedExtruder = associatedExtruder;
	}

	public float getDiameterMm() { return diameterMm; }

	public float getDefaultXOffsetMm() { return defaultXOffsetMm; }
	public float getMinXOffsetMm() { return minXOffsetMm; }
	public float getMaxXOffsetMm() { return maxXOffsetMm; }

	public float getDefaultYOffsetMm() { return defaultYOffsetMm; }
	public float getMinYOffsetMm() { return minYOffsetMm; }
	public float getMaxYOffsetMm() { return maxYOffsetMm; }

	public float getDefaultZOffsetMm() { return defaultZOffsetMm; }
	public float getMinZOffsetMm() { return minZOffsetMm; }
	public float getMaxZOffsetMm() { return maxZOffsetMm; }

	public float getDefaultBOffsetMm() { return defaultBOffsetMm; }
	public float getMinBOffsetMm() { return minBOffsetMm; }
	public float getMaxBOffsetMm() { return maxBOffsetMm; }

	public float getDefaultExtrusionWidthMm() { return defaultExtrusionWidthMm; }
	public float getMinExtrusionWidthMm() { return minExtrusionWidthMm; }
	public float getMaxExtrusionWidthMm() { return maxExtrusionWidthMm; }

	/** Extruder letter feeding this nozzle, e.g. {@code "D"} or {@code "E"}. */
	public String getAssociatedExtruder() { return associatedExtruder; }

	@Override
	public String toString()
	{
		return "Nozzle{diameterMm=" + diameterMm + ", associatedExtruder='" + associatedExtruder + "'}";
	}
}
