package org.rbxslicer.printer.definition;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Verifies {@link RbxPrinter} round-trips through JSON and that its field names — a stable
 * on-disk contract for {@code .rbxprinter} files — match what {@link RbxPrinterCodec} writes.
 */
class RbxPrinterJsonTest
{
	private static RbxPrinter sample()
	{
		RbxPrinterEdition edition = new RbxPrinterEdition("BK", "Robox (UK)");
		return new RbxPrinter("RBX01", "Robox", List.of(edition),
				List.of("RBX01-SM", "RBX01-DM"), 210, 150, 100);
	}

	@Test
	void roundTripsThroughJson() throws Exception
	{
		RbxPrinter original = sample();
		String json = RbxPrinterCodec.toJson(original);
		RbxPrinter parsed = RbxPrinterCodec.read(new ByteArrayInputStream(json.getBytes()));

		assertThat(parsed.getId()).isEqualTo(original.getId());
		assertThat(parsed.getName()).isEqualTo(original.getName());
		assertThat(parsed.getEditions()).hasSize(1);
		assertThat(parsed.getEditions().get(0).getTypeCode()).isEqualTo("BK");
		assertThat(parsed.getEditions().get(0).getName()).isEqualTo("Robox (UK)");
		assertThat(parsed.getCompatibleHeads()).containsExactly("RBX01-SM", "RBX01-DM");
		assertThat(parsed.getPrintVolumeWidthMm()).isEqualTo(original.getPrintVolumeWidthMm());
		assertThat(parsed.getPrintVolumeDepthMm()).isEqualTo(original.getPrintVolumeDepthMm());
		assertThat(parsed.getPrintVolumeHeightMm()).isEqualTo(original.getPrintVolumeHeightMm());
	}

	@Test
	void jsonFieldNamesMatchExpectedContract() throws Exception
	{
		String json = RbxPrinterCodec.toJson(sample());

		assertThat(json).contains("\"id\"");
		assertThat(json).contains("\"name\"");
		assertThat(json).contains("\"editions\"");
		assertThat(json).contains("\"typeCode\"");
		assertThat(json).contains("\"compatibleHeads\"");
		assertThat(json).contains("\"printVolumeWidthMm\"");
		assertThat(json).contains("\"printVolumeDepthMm\"");
		assertThat(json).contains("\"printVolumeHeightMm\"");
	}

	@Test
	void curaSettingsRoundTripInOrderWithTheirJsonTypes() throws Exception
	{
		Map<String, Object> cura = new LinkedHashMap<>();
		cura.put("relative_extrusion", true);
		cura.put("machine_start_gcode", "");
		cura.put("machine_max_feedrate_z", 90);
		cura.put("meshfix_maximum_resolution", 0.01);
		RbxPrinter original = new RbxPrinter("RBX01", "Robox", List.of(), List.of(), 210, 150, 100, cura);

		RbxPrinter parsed = RbxPrinterCodec.read(new ByteArrayInputStream(RbxPrinterCodec.toJson(original).getBytes()));

		assertThat(parsed.getCuraSettings()).containsExactly(
				Map.entry("relative_extrusion", true),
				Map.entry("machine_start_gcode", ""),
				Map.entry("machine_max_feedrate_z", 90),
				Map.entry("meshfix_maximum_resolution", 0.01));
	}

	/** Pre-existing definitions (and every test fixture) carry no Cura settings. */
	@Test
	void aDefinitionWithoutCuraSettingsParsesToAnEmptyMapNotNull() throws Exception
	{
		String legacyShapeJson = "{\"id\":\"RBX01\",\"name\":\"Robox\",\"editions\":[],\"compatibleHeads\":[],"
				+ "\"printVolumeWidthMm\":210,\"printVolumeDepthMm\":150,\"printVolumeHeightMm\":100}";

		RbxPrinter parsed = RbxPrinterCodec.read(new ByteArrayInputStream(legacyShapeJson.getBytes()));

		assertThat(parsed.getCuraSettings()).isEmpty();
		assertThat(sample().getCuraSettings()).isEmpty();
	}
}
