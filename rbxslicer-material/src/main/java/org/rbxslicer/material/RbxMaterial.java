package org.rbxslicer.material;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable value object for a single material (filament) definition — the in-memory and
 * on-disk (JSON, {@code .rbxmaterial}) representation.
 *
 * <p>JSON field names are a stable wire contract for {@link RbxMaterialCodec} and the bundled
 * default set under {@code src/main/resources/materials}; renaming a field is a breaking change.
 *
 * <p>{@code mutable} is deliberately not a field here: whether a material is user-editable is
 * derived from its load source (bundled classpath resource vs. user directory file) by
 * {@link MaterialLibraryManager}, not from any convention in {@link #getId()}.
 */
public final class RbxMaterial
{
	private final String id;
	private final String name;
	private final MaterialType material;
	private final String brand;
	private final String category;
	private final float diameterMm;
	private final float filamentMultiplier;
	private final float feedRateMultiplier;
	private final int ambientTemperatureC;
	private final int firstLayerBedTemperatureC;
	private final int bedTemperatureC;
	private final int firstLayerNozzleTemperatureC;
	private final int nozzleTemperatureC;

	/** Display colour as a bare "RRGGBB" hex string (no leading '#'). */
	private final String displayColourHex;

	private final float costGbpPerKg;
	private final int defaultLengthM;
	private final boolean filled;

	/**
	 * Part-cooling overrides. {@code null} means "inherit {@link MaterialType#getDefaultCooling()}",
	 * and a null field is left out of the JSON entirely so a material that overrides nothing
	 * serialises byte-identically to one written before these fields existed.
	 */
	private final Boolean fanEnabled;
	private final Integer fanSpeedMinPct;
	private final Integer fanSpeedMaxPct;
	private final Integer bridgeFanSpeedPct;
	private final Integer fanFullLayer;

	/** A material with no cooling overrides — every cooling field inherits its type default. */
	public RbxMaterial(
			String id, String name, MaterialType material, String brand, String category,
			float diameterMm, float filamentMultiplier, float feedRateMultiplier,
			int ambientTemperatureC, int firstLayerBedTemperatureC, int bedTemperatureC,
			int firstLayerNozzleTemperatureC, int nozzleTemperatureC, String displayColourHex,
			float costGbpPerKg, int defaultLengthM, boolean filled)
	{
		this(id, name, material, brand, category, diameterMm, filamentMultiplier, feedRateMultiplier,
				ambientTemperatureC, firstLayerBedTemperatureC, bedTemperatureC,
				firstLayerNozzleTemperatureC, nozzleTemperatureC, displayColourHex, costGbpPerKg,
				defaultLengthM, filled, null, null, null, null, null);
	}

	@JsonCreator
	public RbxMaterial(
			@JsonProperty("id") String id,
			@JsonProperty("name") String name,
			@JsonProperty("material") MaterialType material,
			@JsonProperty("brand") String brand,
			@JsonProperty("category") String category,
			@JsonProperty("diameterMm") float diameterMm,
			@JsonProperty("filamentMultiplier") float filamentMultiplier,
			@JsonProperty("feedRateMultiplier") float feedRateMultiplier,
			@JsonProperty("ambientTemperatureC") int ambientTemperatureC,
			@JsonProperty("firstLayerBedTemperatureC") int firstLayerBedTemperatureC,
			@JsonProperty("bedTemperatureC") int bedTemperatureC,
			@JsonProperty("firstLayerNozzleTemperatureC") int firstLayerNozzleTemperatureC,
			@JsonProperty("nozzleTemperatureC") int nozzleTemperatureC,
			@JsonProperty("displayColourHex") String displayColourHex,
			@JsonProperty("costGbpPerKg") float costGbpPerKg,
			@JsonProperty("defaultLengthM") int defaultLengthM,
			@JsonProperty("filled") boolean filled,
			@JsonProperty("fanEnabled") Boolean fanEnabled,
			@JsonProperty("fanSpeedMinPct") Integer fanSpeedMinPct,
			@JsonProperty("fanSpeedMaxPct") Integer fanSpeedMaxPct,
			@JsonProperty("bridgeFanSpeedPct") Integer bridgeFanSpeedPct,
			@JsonProperty("fanFullLayer") Integer fanFullLayer)
	{
		this.id = id;
		this.name = name;
		this.material = material;
		this.brand = brand;
		this.category = category;
		this.diameterMm = diameterMm;
		this.filamentMultiplier = filamentMultiplier;
		this.feedRateMultiplier = feedRateMultiplier;
		this.ambientTemperatureC = ambientTemperatureC;
		this.firstLayerBedTemperatureC = firstLayerBedTemperatureC;
		this.bedTemperatureC = bedTemperatureC;
		this.firstLayerNozzleTemperatureC = firstLayerNozzleTemperatureC;
		this.nozzleTemperatureC = nozzleTemperatureC;
		this.displayColourHex = displayColourHex;
		this.costGbpPerKg = costGbpPerKg;
		this.defaultLengthM = defaultLengthM;
		this.filled = filled;
		this.fanEnabled = fanEnabled;
		this.fanSpeedMinPct = fanSpeedMinPct;
		this.fanSpeedMaxPct = fanSpeedMaxPct;
		this.bridgeFanSpeedPct = bridgeFanSpeedPct;
		this.fanFullLayer = fanFullLayer;
	}

	/** Unique reel/material ID, e.g. {@code "RBX-PLA-NT001"} or a {@code "U..."} user ID. */
	public String getId() { return id; }

	/** Human-friendly name, e.g. {@code "Robox® Natural Clear"}. */
	public String getName() { return name; }

	public MaterialType getMaterial() { return material; }
	public String getBrand() { return brand; }
	public String getCategory() { return category; }
	public float getDiameterMm() { return diameterMm; }
	public float getFilamentMultiplier() { return filamentMultiplier; }
	public float getFeedRateMultiplier() { return feedRateMultiplier; }
	public int getAmbientTemperatureC() { return ambientTemperatureC; }
	public int getFirstLayerBedTemperatureC() { return firstLayerBedTemperatureC; }
	public int getBedTemperatureC() { return bedTemperatureC; }
	public int getFirstLayerNozzleTemperatureC() { return firstLayerNozzleTemperatureC; }
	public int getNozzleTemperatureC() { return nozzleTemperatureC; }

	/** Display colour as a bare "RRGGBB" hex string (no leading '#'). */
	public String getDisplayColourHex() { return displayColourHex; }

	public float getCostGbpPerKg() { return costGbpPerKg; }
	public int getDefaultLengthM() { return defaultLengthM; }
	public boolean isFilled() { return filled; }

	/** This material's own cooling override, or {@code null} to inherit the type default. */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	@JsonProperty("fanEnabled")
	public Boolean getFanEnabledOverride() { return fanEnabled; }

	@JsonInclude(JsonInclude.Include.NON_NULL)
	@JsonProperty("fanSpeedMinPct")
	public Integer getFanSpeedMinPctOverride() { return fanSpeedMinPct; }

	@JsonInclude(JsonInclude.Include.NON_NULL)
	@JsonProperty("fanSpeedMaxPct")
	public Integer getFanSpeedMaxPctOverride() { return fanSpeedMaxPct; }

	@JsonInclude(JsonInclude.Include.NON_NULL)
	@JsonProperty("bridgeFanSpeedPct")
	public Integer getBridgeFanSpeedPctOverride() { return bridgeFanSpeedPct; }

	@JsonInclude(JsonInclude.Include.NON_NULL)
	@JsonProperty("fanFullLayer")
	public Integer getFanFullLayerOverride() { return fanFullLayer; }

	/**
	 * The cooling settings in effect: each field this material overrides, else its
	 * {@link MaterialType#getDefaultCooling()} counterpart. Not a JSON property — the wire form is
	 * the five nullable overrides above.
	 */
	@JsonIgnore
	public MaterialCooling getCooling()
	{
		MaterialCooling fallback = material.getDefaultCooling();
		return new MaterialCooling(
				fanEnabled != null ? fanEnabled : fallback.fanEnabled(),
				fanSpeedMinPct != null ? fanSpeedMinPct : fallback.fanSpeedMinPct(),
				fanSpeedMaxPct != null ? fanSpeedMaxPct : fallback.fanSpeedMaxPct(),
				bridgeFanSpeedPct != null ? bridgeFanSpeedPct : fallback.bridgeFanSpeedPct(),
				fanFullLayer != null ? fanFullLayer : fallback.fanFullLayer());
	}

	/**
	 * A copy of this material with its five cooling overrides replaced; {@code null} for a field
	 * means inherit the type default.
	 */
	public RbxMaterial withCooling(Boolean fanEnabled, Integer fanSpeedMinPct, Integer fanSpeedMaxPct,
			Integer bridgeFanSpeedPct, Integer fanFullLayer)
	{
		return new RbxMaterial(id, name, material, brand, category, diameterMm,
				filamentMultiplier, feedRateMultiplier, ambientTemperatureC, firstLayerBedTemperatureC,
				bedTemperatureC, firstLayerNozzleTemperatureC, nozzleTemperatureC, displayColourHex,
				costGbpPerKg, defaultLengthM, filled,
				fanEnabled, fanSpeedMinPct, fanSpeedMaxPct, bridgeFanSpeedPct, fanFullLayer);
	}

	/** A copy of this material with a new id and name, all other fields unchanged. */
	public RbxMaterial copy(String newId, String newName)
	{
		return new RbxMaterial(newId, newName, material, brand, category, diameterMm,
				filamentMultiplier, feedRateMultiplier, ambientTemperatureC, firstLayerBedTemperatureC,
				bedTemperatureC, firstLayerNozzleTemperatureC, nozzleTemperatureC, displayColourHex,
				costGbpPerKg, defaultLengthM, filled,
				fanEnabled, fanSpeedMinPct, fanSpeedMaxPct, bridgeFanSpeedPct, fanFullLayer);
	}

	@Override
	public String toString()
	{
		return "RbxMaterial{"
				+ "id='" + id + '\''
				+ ", name='" + name + '\''
				+ ", material=" + material
				+ ", brand='" + brand + '\''
				+ ", category='" + category + '\''
				+ ", diameterMm=" + diameterMm
				+ ", displayColourHex='" + displayColourHex + '\''
				+ '}';
	}
}
