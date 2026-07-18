package org.rbxslicer.material;

import com.fasterxml.jackson.annotation.JsonCreator;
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
			@JsonProperty("filled") boolean filled)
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

	/** A copy of this material with a new id and name, all other fields unchanged. */
	public RbxMaterial copy(String newId, String newName)
	{
		return new RbxMaterial(newId, newName, material, brand, category, diameterMm,
				filamentMultiplier, feedRateMultiplier, ambientTemperatureC, firstLayerBedTemperatureC,
				bedTemperatureC, firstLayerNozzleTemperatureC, nozzleTemperatureC, displayColourHex,
				costGbpPerKg, defaultLengthM, filled);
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
