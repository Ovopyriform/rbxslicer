package org.rbxslicer.printer.definition;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class PrinterDefinitionLibraryTest
{
	private static final String BUNDLED_ID = "RBX01";
	private static final int BUNDLED_COUNT = 3;

	@Test
	void loadsBundledDefaultSet()
	{
		PrinterDefinitionLibrary library = new PrinterDefinitionLibrary();

		assertThat(library.getAll()).hasSize(BUNDLED_COUNT);
	}

	@Test
	void findByModelLocatesBundledPrinter()
	{
		PrinterDefinitionLibrary library = new PrinterDefinitionLibrary();

		Optional<RbxPrinter> found = library.findByModel(BUNDLED_ID);

		assertThat(found).isPresent();
		assertThat(found.get().getName()).isEqualTo("Robox");
		assertThat(found.get().getPrintVolumeWidthMm()).isEqualTo(210);
		assertThat(found.get().getPrintVolumeDepthMm()).isEqualTo(150);
		assertThat(found.get().getPrintVolumeHeightMm()).isEqualTo(100);
	}

	@Test
	void findByModelUnknownCodeIsEmpty()
	{
		PrinterDefinitionLibrary library = new PrinterDefinitionLibrary();

		assertThat(library.findByModel("NOPE")).isEmpty();
	}

	@Test
	void findByModelIsCaseInsensitive()
	{
		// Root server printer IDs are not guaranteed to match the bundled definition's id casing
		// (cf. legacy PrinterType.getPrinterTypeForTypeCode's equalsIgnoreCase lookup).
		PrinterDefinitionLibrary library = new PrinterDefinitionLibrary();

		assertThat(library.findByModel("rbx10")).isPresent();
		assertThat(library.findByModel("Rbx10")).isPresent();
		assertThat(library.findByModel("rbx10").get().getId()).isEqualTo("RBX10");
	}
}
