package org.rbxslicer.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.material.RbxMaterial;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printhead.RbxPrintHead;

class PrintContextTest
{
	@Test
	void resolvesMaterialsForLoadedReelsAndLeavesAbsentReelsNull()
	{
		RbxMaterial material = new MaterialLibraryManager(null).getMaterials().stream()
				.filter(m -> m.getMaterial() == MaterialType.PLA)
				.findFirst().orElseThrow();

		RbxPrintHead head = mock(RbxPrintHead.class);
		HeadState headState = new HeadState(EEPROMState.PROGRAMMED, head.getId(), "unique", true, head);
		ReelState reel0 = new ReelState(0, EEPROMState.PROGRAMMED, material.getId(), material.getMaterial(), material.getName(), material.getDisplayColourHex(), 0f);
		ReelState reel1 = ReelState.absent(1);

		PrinterState printerState = mock(PrinterState.class);
		when(printerState.getHead()).thenReturn(headState);
		when(printerState.getReel0()).thenReturn(reel0);
		when(printerState.getReel1()).thenReturn(reel1);
		when(printerState.isExtruderEPresent()).thenReturn(true);
		when(printerState.isExtruderDPresent()).thenReturn(false);

		RbxPrinter definition = mock(RbxPrinter.class);
		DiscoveredPrinter discovered = new DiscoveredPrinter("USB", "/dev/tty0", null, "RBX01", "", "SN1", "1.0", "My Printer", "FFFFFF");

		RegisteredPrinter registeredPrinter = mock(RegisteredPrinter.class);
		when(registeredPrinter.getDefinition()).thenReturn(Optional.of(definition));
		when(registeredPrinter.getState()).thenReturn(printerState);
		when(registeredPrinter.getDiscoveredPrinter()).thenReturn(discovered);

		PrintContext context = PrintContext.fromRegisteredPrinter(registeredPrinter, new MaterialLibraryManager(null), true);

		assertThat(context.printerModelId()).isEqualTo("RBX01");
		assertThat(context.printer()).isSameAs(definition);
		assertThat(context.head()).isSameAs(head);
		assertThat(context.eFitted()).isTrue();
		assertThat(context.dFitted()).isFalse();
		assertThat(context.safetyFeaturesRequired()).isTrue();
		assertThat(context.material(0)).map(RbxMaterial::getId).contains(material.getId());
		assertThat(context.material(1)).isEmpty();
		assertThat(context.materialType(1)).isNull();
	}

	@Test
	void throwsIfThePrinterHasNoResolvedHardwareDefinition()
	{
		RegisteredPrinter registeredPrinter = mock(RegisteredPrinter.class);
		when(registeredPrinter.getDefinition()).thenReturn(Optional.empty());
		when(registeredPrinter.getIdentity()).thenReturn("unknown-printer");

		assertThatThrownBy(() -> PrintContext.fromRegisteredPrinter(registeredPrinter, new MaterialLibraryManager(null), false))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("unknown-printer");
	}

	@Test
	void materialsByExtruderToleratesNullSlots()
	{
		PrintContext context = new PrintContext("RBX01", null, null, java.util.Arrays.asList((RbxMaterial) null, null), true, true, false);

		assertThat(context.materialsByExtruder()).hasSize(2);
		assertThat(context.material(0)).isEmpty();
	}
}
