package org.rbxslicer.project;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import org.rbxslicer.material.MaterialCooling;
import org.rbxslicer.material.RbxMaterial;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * A content digest of the {@link RbxMaterial} fields that change sliced output, recorded in
 * {@link org.rbxslicer.project.data.GcodeMaterialRecord} so a cached slice goes stale when a
 * material is edited (a user override of a bundled material, or an edited user material) even
 * though its id did not change.
 *
 * <p>Covers only what the slice pipeline actually reads — the material family (ABS raft hack),
 * filament diameter, the two calibration scalars, the four temperatures, and the <em>effective</em>
 * part-cooling settings (so a changed {@code MaterialType} default goes stale too, not just a
 * material's own override).
 * Display fields (name, brand, colour, cost, …) are tracked separately by the record and do not
 * change the output.
 */
public final class MaterialDigest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private MaterialDigest()
	{
	}

	/** @return {@code "sha256:"} followed by the lowercase hex digest */
	public static String of(RbxMaterial material)
	{
		Map<String, Object> content = new LinkedHashMap<>();
		content.put("material", material.getMaterial());
		content.put("diameterMm", material.getDiameterMm());
		content.put("filamentMultiplier", material.getFilamentMultiplier());
		content.put("feedRateMultiplier", material.getFeedRateMultiplier());
		content.put("nozzleTemperatureC", material.getNozzleTemperatureC());
		content.put("firstLayerNozzleTemperatureC", material.getFirstLayerNozzleTemperatureC());
		content.put("bedTemperatureC", material.getBedTemperatureC());
		content.put("firstLayerBedTemperatureC", material.getFirstLayerBedTemperatureC());
		MaterialCooling cooling = material.getCooling();
		content.put("fanEnabled", cooling.fanEnabled());
		content.put("fanSpeedMinPct", cooling.fanSpeedMinPct());
		content.put("fanSpeedMaxPct", cooling.fanSpeedMaxPct());
		content.put("bridgeFanSpeedPct", cooling.bridgeFanSpeedPct());
		content.put("fanFullLayer", cooling.fanFullLayer());

		try
		{
			byte[] json = MAPPER.writeValueAsBytes(content);
			return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
		}
		catch (JsonProcessingException | NoSuchAlgorithmException e)
		{
			throw new IllegalStateException("Cannot digest material " + material.getId(), e);
		}
	}
}
