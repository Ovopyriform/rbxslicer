package org.rbxslicer.printer.definition;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;

import org.junit.jupiter.api.Test;

/**
 * Verifies parsing of the legacy {@code .roboxprinter} format — already JSON, with both
 * {@code typeCode} and {@code friendlyName} present (unlike {@code .roboxhead}, no caller-
 * supplied name is needed).
 */
class LegacyRoboxPrinterReaderTest
{
	private static InputStream fixture(String name)
	{
		return LegacyRoboxPrinterReaderTest.class.getResourceAsStream("/" + name);
	}

	@Test
	void parsesFullFeaturedPrinterFixture() throws Exception
	{
		RbxPrinter printer = LegacyRoboxPrinterReader.read(fixture("RBX01.roboxprinter"));

		assertThat(printer.getId()).isEqualTo("RBX01");
		assertThat(printer.getName()).isEqualTo("Robox");
		assertThat(printer.getEditions()).hasSize(12);
		assertThat(printer.getEditions().get(0).getTypeCode()).isEqualTo("KS");
		assertThat(printer.getEditions().get(0).getName()).isEqualTo("Robox (Kickstarter Edition)");
		assertThat(printer.getCompatibleHeads())
				.containsExactly("RBX01-SM", "RBX01-DM", "RBX01-S2", "RBXDV-S1", "RBXDV-S3");
		assertThat(printer.getPrintVolumeWidthMm()).isEqualTo(210);
		assertThat(printer.getPrintVolumeDepthMm()).isEqualTo(150);
		assertThat(printer.getPrintVolumeHeightMm()).isEqualTo(100);
	}

	@Test
	void parsesMinimalEditionsPrinterFixture() throws Exception
	{
		RbxPrinter printer = LegacyRoboxPrinterReader.read(fixture("RBX10.roboxprinter"));

		assertThat(printer.getId()).isEqualTo("RBX10");
		assertThat(printer.getName()).isEqualTo("RoboxPRO");
		assertThat(printer.getEditions()).hasSize(2);
		assertThat(printer.getPrintVolumeWidthMm()).isEqualTo(300);
		assertThat(printer.getPrintVolumeDepthMm()).isEqualTo(210);
		assertThat(printer.getPrintVolumeHeightMm()).isEqualTo(400);
	}

	@Test
	void derivesIdAndNameDirectlyFromFile() throws Exception
	{
		java.nio.file.Path path = java.nio.file.Path.of(
				LegacyRoboxPrinterReaderTest.class.getResource("/RBX01.roboxprinter").toURI());

		RbxPrinter printer = LegacyRoboxPrinterReader.read(path);

		assertThat(printer.getId()).isEqualTo("RBX01");
		assertThat(printer.getName()).isEqualTo("Robox");
	}
}
