package org.rbxslicer.macro;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

class MacroLibraryTest
{
	private static final int BUNDLED_COUNT = 131;

	@Test
	void loadsExactlyTheIndexedFiles() throws IOException
	{
		MacroLibrary library = new MacroLibrary();

		List<String> index;
		try (InputStream in = MacroLibraryTest.class.getResourceAsStream("/macros/index.json"))
		{
			index = new ObjectMapper().readValue(in, new ObjectMapper().getTypeFactory()
					.constructCollectionType(List.class, String.class));
		}

		assertThat(index).hasSize(BUNDLED_COUNT);
		assertThat(library.getAll()).hasSize(BUNDLED_COUNT);
		assertThat(library.getAll().stream().map(MacroVariant::resourcePath))
				.containsExactlyInAnyOrderElementsOf(index);
	}

	@Test
	void everyVariantParsesToANonEmptyBaseName()
	{
		MacroLibrary library = new MacroLibrary();

		for (MacroVariant variant : library.getAll())
			assertThat(variant.baseName()).isNotBlank();
	}

	@Test
	void everyMacroIdBaseNameResolvesToABundledVariant()
	{
		MacroLibrary library = new MacroLibrary();

		for (MacroId id : MacroId.values())
			assertThat(library.getAll().stream().anyMatch(v -> v.baseName().equalsIgnoreCase(id.getMacroBaseName())))
					.as("MacroId.%s base name '%s' should resolve to at least one bundled file",
							id.name(), id.getMacroBaseName())
					.isTrue();
	}
}
