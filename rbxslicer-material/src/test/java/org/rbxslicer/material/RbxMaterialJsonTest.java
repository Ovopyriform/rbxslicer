package org.rbxslicer.material;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Verifies {@link RbxMaterial} round-trips through JSON and that its field names — a stable
 * on-disk contract for {@code .rbxmaterial} files — match what {@link RbxMaterialCodec} writes.
 */
class RbxMaterialJsonTest
{
	private static RbxMaterial sample()
	{
		return new RbxMaterial("RBX-PLA-NT001", "Robox® Natural Clear", MaterialType.PLA,
				"Robox®", "Generic", 1.75f, 1.00f, 1.00f, 30, 65, 55, 220, 205,
				"FCFBED", 37.89f, 240, false);
	}

	@Test
	void roundTripsThroughJson() throws Exception
	{
		RbxMaterial original = sample();
		String json = RbxMaterialCodec.toJson(original);
		RbxMaterial parsed = RbxMaterialCodec.read(new java.io.ByteArrayInputStream(json.getBytes()));

		assertThat(parsed.getId()).isEqualTo(original.getId());
		assertThat(parsed.getName()).isEqualTo(original.getName());
		assertThat(parsed.getMaterial()).isEqualTo(original.getMaterial());
		assertThat(parsed.getBrand()).isEqualTo(original.getBrand());
		assertThat(parsed.getCategory()).isEqualTo(original.getCategory());
		assertThat(parsed.getDiameterMm()).isEqualTo(original.getDiameterMm());
		assertThat(parsed.getDisplayColourHex()).isEqualTo(original.getDisplayColourHex());
		assertThat(parsed.getCostGbpPerKg()).isEqualTo(original.getCostGbpPerKg());
		assertThat(parsed.getDefaultLengthM()).isEqualTo(original.getDefaultLengthM());
		assertThat(parsed.isFilled()).isEqualTo(original.isFilled());
	}

	@Test
	void jsonFieldNamesMatchExpectedContract() throws Exception
	{
		String json = RbxMaterialCodec.toJson(sample());

		assertThat(json).contains("\"id\"");
		assertThat(json).contains("\"name\"");
		assertThat(json).contains("\"material\"");
		assertThat(json).contains("\"brand\"");
		assertThat(json).contains("\"category\"");
		assertThat(json).contains("\"diameterMm\"");
		assertThat(json).contains("\"filamentMultiplier\"");
		assertThat(json).contains("\"feedRateMultiplier\"");
		assertThat(json).contains("\"ambientTemperatureC\"");
		assertThat(json).contains("\"firstLayerBedTemperatureC\"");
		assertThat(json).contains("\"bedTemperatureC\"");
		assertThat(json).contains("\"firstLayerNozzleTemperatureC\"");
		assertThat(json).contains("\"nozzleTemperatureC\"");
		assertThat(json).contains("\"displayColourHex\"");
		assertThat(json).contains("\"costGbpPerKg\"");
		assertThat(json).contains("\"defaultLengthM\"");
		assertThat(json).contains("\"filled\"");
	}
}
