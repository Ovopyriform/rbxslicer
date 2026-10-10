package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.rbxslicer.macro.MacroExpander;
import org.rbxslicer.macro.MacroLibrary;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.LightState;
import org.rbxslicer.printer.state.PrinterState;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Covers {@link MonitorCoordinator}'s light commands: that they act on the <em>active</em>
 * printer, wait for the printer's acknowledgement, push the resulting state to the page, and let
 * a failure's real exception type through for {@code AppBridge}'s status mapping.
 *
 * <p>{@link RegisteredPrinter} is package-private-constructed in another package, so — like
 * {@link PrinterPanelCoordinatorTest} — every printer here is a Mockito mock.
 */
@ExtendWith(MockitoExtension.class)
class MonitorCoordinatorTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Mock private PrinterPanelCoordinator panelCoordinator;
	@Mock private PrinterSubsystem subsystem;
	@Mock private RegisteredPrinter printer;

	/** The real bundled macro set — homeAll's whole point is which variant a given head resolves to. */
	private final MacroExpander macroExpander = new MacroExpander(new MacroLibrary());

	private MonitorCoordinator coordinator;
	private final List<String> pushes = new ArrayList<>();

	@BeforeEach
	void setUp()
	{
		lenient().when(printer.getIdentity()).thenReturn("0001");
		lenient().when(printer.getState()).thenReturn(PrinterState.UNKNOWN);
		lenient().when(printer.getLights()).thenReturn(Optional.empty());
		lenient().when(panelCoordinator.activePrinter()).thenReturn(Optional.of(printer));
		lenient().when(panelCoordinator.activePrinterId()).thenReturn("0001");

		coordinator = new MonitorCoordinator(panelCoordinator, subsystem, null, macroExpander);
		coordinator.setStateSink(pushes::add);
	}

	@Test
	void setChamberLight_commandsTheActivePrinter()  throws Exception
	{
		when(subsystem.setChamberLight(printer, true, true))
				.thenReturn(CompletableFuture.completedFuture(new LightState(true, true, false)));

		coordinator.setChamberLight(true, true);

		verify(subsystem).setChamberLight(printer, true, true);
	}

	@Test
	void homeAll_runsTheHomeAllMacroAsJobM2_expandedForTheFittedHead() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.homeAll();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), eq("M2--------------"), lines.capture());
		assertThat(lines.getValue()).anyMatch(l -> l.startsWith("G28 Y")).anyMatch(l -> l.startsWith("G28 X"));
		assertThat(lines.getValue()).anyMatch(l -> l.startsWith("T0"));
	}

	@Test
	void homeAll_withTheDualValveHead_getsItsOwnVariantWhichDoesNotSelectNozzle0() throws Exception
	{
		stubPrinter("RBX01", "RBXDV-S1");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.homeAll();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getValue()).anyMatch(l -> l.startsWith("G28 Y"));
		assertThat(lines.getValue()).noneMatch(l -> l.startsWith("T0"));
	}

	@Test
	void homeAll_withNoModelOrHeadYet_stillExpandsWithTheLibraryDefaults() throws Exception
	{
		stubPrinter("", "");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.homeAll();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getValue()).anyMatch(l -> l.startsWith("G28 Z"));
	}

	@Test
	void homeAll_whenThePrinterRejectsIt_surfacesTheRealException() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.failedFuture(
				new CompletionException(new IllegalStateException("Printer is not idle"))));

		assertThatThrownBy(() -> coordinator.homeAll())
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("not idle");
	}

	@Test
	void homeAll_withNoActivePrinter_isNoSuchElement()
	{
		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> coordinator.homeAll()).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void ejectFilament_commandsTheActivePrintersChosenReel() throws Exception
	{
		when(subsystem.ejectFilament(any(), anyInt())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.ejectFilament(1);

		verify(subsystem).ejectFilament(printer, 1);
	}

	@Test
	void ejectFilament_whenThePrinterRefuses_surfacesTheRealException() throws Exception
	{
		when(subsystem.ejectFilament(any(), anyInt())).thenThrow(new IllegalStateException("No filament loaded"));

		assertThatThrownBy(() -> coordinator.ejectFilament(0))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("No filament");
	}

	@Test
	void ejectFilament_withNoActivePrinter_isNoSuchElement()
	{
		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> coordinator.ejectFilament(0)).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void removeHead_runsTheRemoveHeadMacroAsJobM20_expandedForTheFittedHead() throws Exception
	{
		stubPrinter("RBX01", "RBX01-DM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.removeHead();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), eq("M20-------------"), lines.capture());
		// the dual-material variant ejects both extruders; the generic one only E
		assertThat(lines.getValue()).anyMatch(l -> l.contains("E-1500") && l.contains("D-1500"));
	}

	@Test
	void removeHead_withASingleMaterialHead_getsTheGenericVariantThatEjectsOnlyE() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.removeHead();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getValue()).anyMatch(l -> l.contains("E-1500"));
		assertThat(lines.getValue()).noneMatch(l -> l.contains("D-1500"));
	}

	@Test
	void removeHead_withNoHeadFitted_isRejectedBeforeAnythingIsRun()
	{
		assertThatThrownBy(() -> coordinator.removeHead())
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("No print head");
		verify(subsystem, never()).runMacroJob(any(), any(), any());
	}

	@Test
	void removeHead_whenThePrinterRejectsIt_surfacesTheRealException() throws Exception
	{
		stubPrinter("RBX01", "RBX01-DM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.failedFuture(
				new CompletionException(new IllegalStateException("Printer is not idle"))));

		assertThatThrownBy(() -> coordinator.removeHead())
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("not idle");
	}

	@Test
	void removeHead_withNoActivePrinter_isNoSuchElement()
	{
		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> coordinator.removeHead()).isInstanceOf(NoSuchElementException.class);
	}

	@SuppressWarnings("unchecked")
	private static ArgumentCaptor<List<String>> lines()
	{
		return ArgumentCaptor.forClass((Class<List<String>>) (Class<?>) List.class);
	}

	private void stubPrinter(String model, String headTypeCode)
	{
		when(printer.getDiscoveredPrinter()).thenReturn(
				new DiscoveredPrinter("USB", "/dev/ttyACM0", "", model, "sm", "0001", "D768", "My Robox", "FF8800"));
		HeadState head = headTypeCode.isEmpty() ? HeadState.ABSENT
				: new HeadState(EEPROMState.PROGRAMMED, headTypeCode, "H1", true, null);
		when(printer.getState()).thenReturn(PrinterState.UNKNOWN.withHead(head));
	}

	@Test
	void setHeadLight_commandsTheActivePrinter() throws Exception
	{
		when(subsystem.setHeadLight(printer, true))
				.thenReturn(CompletableFuture.completedFuture(new LightState(false, false, true)));

		coordinator.setHeadLight(true);

		verify(subsystem).setHeadLight(printer, true);
	}

	@Test
	void afterAnAcknowledgedCommand_theRecordedLightsAreWhatTheDetailPushCarries() throws Exception
	{
		coordinator.startPrinterDetail();
		pushes.clear();
		when(subsystem.setHeadLight(printer, true))
				.thenReturn(CompletableFuture.completedFuture(new LightState(false, false, true)));
		when(printer.getLights()).thenReturn(Optional.of(new LightState(false, false, true)));

		coordinator.setHeadLight(true);

		assertThat(pushes).hasSize(1);
		JsonNode lights = MAPPER.readTree(pushes.get(0)).path("printerState").path("lights");
		assertThat(lights.path("head").asBoolean()).isTrue();
		assertThat(lights.path("chamber").asBoolean()).isFalse();
	}

	@Test
	void startPrinterDetail_reportsUnknownLightsAsNull_notOff() throws Exception
	{
		JsonNode detail = coordinator.startPrinterDetail();

		assertThat(detail.has("lights")).isTrue();
		assertThat(detail.get("lights").isNull()).isTrue();
	}

	@Test
	void withNoActivePrinter_aLightCommandIsANoSuchElement_andNothingIsSent()
	{
		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> coordinator.setChamberLight(true, false)).isInstanceOf(NoSuchElementException.class);
		assertThatThrownBy(() -> coordinator.setHeadLight(true)).isInstanceOf(NoSuchElementException.class);
		verify(subsystem, never()).setChamberLight(any(), anyBoolean(), anyBoolean());
		verify(subsystem, never()).setHeadLight(any(), anyBoolean());
	}

	@Test
	void aPrinterThatIsNotConnected_surfacesAsIllegalState_forTheBridgesConflictMapping()
	{
		when(subsystem.setHeadLight(eq(printer), anyBoolean()))
				.thenThrow(new IllegalStateException("Printer is not connected: 0001"));

		assertThatThrownBy(() -> coordinator.setHeadLight(true))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("not connected");
	}

	@Test
	void aFailedSend_isUnwrappedToTheRealCause_andPushesNothing()
	{
		when(subsystem.setHeadLight(eq(printer), anyBoolean()))
				.thenReturn(CompletableFuture.failedFuture(new CompletionException(new IllegalStateException("rejected"))));

		assertThatThrownBy(() -> coordinator.setHeadLight(true))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("rejected");
		assertThat(pushes).isEmpty();
	}
}
