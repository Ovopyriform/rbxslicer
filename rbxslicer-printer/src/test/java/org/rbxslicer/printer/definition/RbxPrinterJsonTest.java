package org.rbxslicer.printer.definition;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.util.List;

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
}
