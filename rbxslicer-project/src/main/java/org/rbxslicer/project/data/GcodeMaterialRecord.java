package org.rbxslicer.project.data;

import org.rbxslicer.material.MaterialType;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Provenance snapshot of one extruder's material at slice time — display fields plus the
 * {@code org.rbxslicer.material.RbxMaterial} id, not a live reference: the same id can resolve to
 * a different material elsewhere if a user override shadows it, so the snapshot is what makes a
 * cached slice self-describing regardless of where it is later opened. Positional within
 * {@code gcode/settings.json}'s {@code materials} list, index = extruder number.
 *
 * <p>{@code settingsDigest} ({@link org.rbxslicer.project.MaterialDigest}) covers the material
 * values the slice actually used, so editing a material's temperatures/flow/speed makes the cache
 * stale even though the id is unchanged. A cache written before it existed has a {@code null}
 * one and so always reads as stale.
 */
public record GcodeMaterialRecord(String materialId, String name, String brand, MaterialType materialType, String colourHex,
		String settingsDigest)
{
	@JsonCreator
	public GcodeMaterialRecord(
			@JsonProperty("materialId") String materialId,
			@JsonProperty("name") String name,
			@JsonProperty("brand") String brand,
			@JsonProperty("materialType") MaterialType materialType,
			@JsonProperty("colourHex") String colourHex,
			@JsonProperty("settingsDigest") String settingsDigest)
	{
		this.materialId = materialId;
		this.name = name;
		this.brand = brand;
		this.materialType = materialType;
		this.colourHex = colourHex;
		this.settingsDigest = settingsDigest;
	}
}
