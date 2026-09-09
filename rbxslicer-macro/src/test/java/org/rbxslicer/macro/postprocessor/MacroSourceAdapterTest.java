package org.rbxslicer.macro.postprocessor;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.MacroLibrary;
import org.rbxslicer.postprocessor.IMacroSource;

class MacroSourceAdapterTest
{
	private final MacroLibrary library = new MacroLibrary();
	private final MacroExpander expander = new MacroExpander(library);

	@Test
	void expandsBeforePrintThroughTheIMacroSourceContract()
	{
		IMacroSource source = new MacroSourceAdapter(expander, "RBX01");

		List<String> lines = source.macroLines("before_print", "RBXDV-S3", false, false, false);
		List<String> direct = expander.expand("before_print", "RBX01", "RBXDV-S3", false, false, false);

		assertThat(lines).isEqualTo(direct);
	}

	@Test
	void printerTypeIsFixedAtConstructionNotPerCall()
	{
		// RBX10 has its own before_print variants with different bed coordinates - the adapter
		// must use the printer it was built with, regardless of what macroLines is asked for.
		IMacroSource forRbx10 = new MacroSourceAdapter(expander, "RBX10");
		IMacroSource forNoPrinter = new MacroSourceAdapter(expander, null);

		List<String> onRbx10 = forRbx10.macroLines("before_print", "RBXDV-S1", false, false, false);
		List<String> withoutPrinter = forNoPrinter.macroLines("before_print", "RBXDV-S1", false, false, false);

		assertThat(onRbx10).isNotEqualTo(withoutPrinter);
	}
}
