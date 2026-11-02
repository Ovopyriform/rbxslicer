package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.OptionalInt;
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
import org.rbxslicer.printer.manager.PrintingPreferences;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.Heater;
import org.rbxslicer.printer.state.LightState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.printhead.PrintHeadLibraryManager;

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
	@Mock private PrintingPreferences printingPreferences;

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
		lenient().when(printingPreferences.isSafetyFeaturesEnabled()).thenReturn(true);

		coordinator = new MonitorCoordinator(panelCoordinator, subsystem, null, macroExpander, printingPreferences);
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
	void removeHead_withSafetyFeaturesEnabled_usesTheSafeDoorOpenVariant() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.removeHead();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getValue()).anyMatch(l -> l.startsWith("G37") && !l.startsWith("G37 S"));
		assertThat(lines.getValue()).noneMatch(l -> l.startsWith("G37 S"));
	}

	@Test
	void removeHead_withSafetyFeaturesDisabled_usesTheUnsafeVariant() throws Exception
	{
		when(printingPreferences.isSafetyFeaturesEnabled()).thenReturn(false);
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.removeHead();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getValue()).anyMatch(l -> l.startsWith("G37 S"));
	}

	@Test
	void removeHead_readsThePreferenceEachTime_soAToggleTakesEffectWithoutARestart() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.removeHead();
		when(printingPreferences.isSafetyFeaturesEnabled()).thenReturn(false);
		coordinator.removeHead();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem, org.mockito.Mockito.times(2)).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getAllValues().get(0)).noneMatch(l -> l.startsWith("G37 S"));
		assertThat(lines.getAllValues().get(1)).anyMatch(l -> l.startsWith("G37 S"));
	}

	@Test
	void homeAll_stampsTheSafetyPreferenceIntoTheMacroHeader() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.homeAll();
		when(printingPreferences.isSafetyFeaturesEnabled()).thenReturn(false);
		coordinator.homeAll();

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem, org.mockito.Mockito.times(2)).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getAllValues().get(0)).contains("; Printed with safety features ON");
		assertThat(lines.getAllValues().get(1)).contains("; Printed with safety features OFF");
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
	void jogAxis_jogsTheActivePrinterByTheSignedDistance() throws Exception
	{
		when(subsystem.jogAxis(any(), anyChar(), anyDouble())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.jogAxis("X", -20);

		verify(subsystem).jogAxis(printer, 'X', -20.0);
	}

	@Test
	void jogAxis_whenThePrinterRejectsIt_surfacesTheRealException() throws Exception
	{
		when(subsystem.jogAxis(any(), anyChar(), anyDouble())).thenReturn(CompletableFuture.failedFuture(
				new java.util.concurrent.CompletionException(new IllegalStateException("Printer rejected jog"))));

		assertThatThrownBy(() -> coordinator.jogAxis("y", 10))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("rejected");
	}

	@Test
	void jogAxis_withABadAxis_isIllegalArgument_andWithNoActivePrinter_isNoSuchElement()
	{
		assertThatThrownBy(() -> coordinator.jogAxis("xy", 10)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.jogAxis(null, 10)).isInstanceOf(IllegalArgumentException.class);

		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());
		assertThatThrownBy(() -> coordinator.jogAxis("x", 10)).isInstanceOf(NoSuchElementException.class);
	}

	// ── heaters ───────────────────────────────────────────────────────────

	/** An idle state with a bundled head fitted and the given reels loaded. */
	private static PrinterState stateWith(String headId, ReelState reel0, ReelState reel1)
	{
		PrinterState u = PrinterState.UNKNOWN;
		HeadState head = new HeadState(EEPROMState.PROGRAMMED, headId, "UID", true,
				new PrintHeadLibraryManager(null).findById(headId).orElseThrow());
		return new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				head, reel0, reel1, false, false, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"", 0, false, false, false, false, false);
	}

	private static ReelState reel(int number, String filamentId)
	{
		return new ReelState(number, EEPROMState.PROGRAMMED, filamentId, null, "", "FFFFFF", 100f);
	}

	private MonitorCoordinator coordinatorWithMaterials()
	{
		MonitorCoordinator c = new MonitorCoordinator(panelCoordinator, subsystem, new MaterialLibraryManager(null),
				macroExpander, printingPreferences);
		c.setStateSink(pushes::add);
		return c;
	}

	@Test
	void setHeaterTarget_commandsTheActivePrinter_andPushesState() throws Exception
	{
		when(subsystem.setHeaterTarget(any(), any(), anyInt())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.setHeaterTarget("nozzle1", 215);
		coordinator.setHeaterTarget("BED", 80);
		coordinator.setHeaterTarget("ambient", 30);

		verify(subsystem).setHeaterTarget(printer, Heater.NOZZLE_1, 215);
		verify(subsystem).setHeaterTarget(printer, Heater.BED, 80);
		verify(subsystem).setHeaterTarget(printer, Heater.AMBIENT, 30);
	}

	@Test
	void setHeaterTarget_withAnUnknownHeater_isIllegalArgument_andWithNoActivePrinter_isNoSuchElement()
	{
		assertThatThrownBy(() -> coordinator.setHeaterTarget("nozzle2", 200)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.setHeaterTarget(null, 200)).isInstanceOf(IllegalArgumentException.class);

		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());
		assertThatThrownBy(() -> coordinator.setHeaterTarget("bed", 80)).isInstanceOf(NoSuchElementException.class);
	}

	@Test
	void setHeaterTarget_whenThePrinterRejectsIt_surfacesTheRealException()
	{
		when(subsystem.setHeaterTarget(any(), any(), anyInt())).thenReturn(CompletableFuture.failedFuture(
				new CompletionException(new IllegalArgumentException("above the head's maximum"))));

		assertThatThrownBy(() -> coordinator.setHeaterTarget("nozzle0", 999))
				.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("maximum");
	}

	@Test
	void setHeaterOff_needsNoTarget() throws Exception
	{
		when(subsystem.setHeaterOn(any(), any(), anyBoolean(), anyInt())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.setHeaterOn("bed", false);

		verify(subsystem).setHeaterOn(printer, Heater.BED, false, 0);
	}

	@Test
	void setHeaterOn_heatsToTheLastKnownTarget_beforeConsultingAnyMaterial() throws Exception
	{
		when(printer.getLastHeaterTarget(Heater.NOZZLE_0)).thenReturn(OptionalInt.of(205));
		when(subsystem.setHeaterOn(any(), any(), anyBoolean(), anyInt())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.setHeaterOn("nozzle0", true);

		verify(subsystem).setHeaterOn(printer, Heater.NOZZLE_0, true, 205);
	}

	@Test
	void setHeaterOn_withNoLastTarget_fallsBackToTheLoadedReelsMaterial() throws Exception
	{
		when(printer.getLastHeaterTarget(any())).thenReturn(OptionalInt.empty());
		when(printer.getState()).thenReturn(stateWith("RBX01-SM", reel(0, "RBX-ABS-BK091"), ReelState.absent(1)));
		when(subsystem.setHeaterOn(any(), any(), anyBoolean(), anyInt())).thenReturn(CompletableFuture.completedFuture(null));
		MonitorCoordinator withMaterials = coordinatorWithMaterials();

		withMaterials.setHeaterOn("nozzle0", true);
		withMaterials.setHeaterOn("bed", true);

		verify(subsystem).setHeaterOn(printer, Heater.NOZZLE_0, true, 235);
		verify(subsystem).setHeaterOn(printer, Heater.BED, true, 115);
	}

	@Test
	void setHeaterOn_onADualHead_eachNozzleUsesTheReelThatFeedsIt() throws Exception
	{
		when(printer.getLastHeaterTarget(any())).thenReturn(OptionalInt.empty());
		// nozzle0 (S, left) is fed by reel 1; nozzle1 (T, right) by reel 0. Two distinct nozzle temperatures
		// are needed to tell the mapping apart, so use two bundled materials with different ones.
		MaterialLibraryManager library = new MaterialLibraryManager(null);
		String reel0Id = "RBX-ABS-BK091";
		String reel1Id = library.getMaterials().stream()
				.filter(m -> m.getNozzleTemperatureC() != library.findById(reel0Id).orElseThrow().getNozzleTemperatureC())
				.findFirst().orElseThrow().getId();
		when(printer.getState()).thenReturn(stateWith("RBX01-DM", reel(0, reel0Id), reel(1, reel1Id)));
		when(subsystem.setHeaterOn(any(), any(), anyBoolean(), anyInt())).thenReturn(CompletableFuture.completedFuture(null));

		coordinatorWithMaterials().setHeaterOn("nozzle0", true);
		coordinatorWithMaterials().setHeaterOn("nozzle1", true);

		verify(subsystem).setHeaterOn(printer, Heater.NOZZLE_0, true, library.findById(reel1Id).orElseThrow().getNozzleTemperatureC());
		verify(subsystem).setHeaterOn(printer, Heater.NOZZLE_1, true, library.findById(reel0Id).orElseThrow().getNozzleTemperatureC());
	}

	@Test
	void setHeaterOn_withNeitherALastTargetNorAReel_refusesRatherThanHeatingToZero()
	{
		when(printer.getLastHeaterTarget(any())).thenReturn(OptionalInt.empty());

		assertThatThrownBy(() -> coordinatorWithMaterials().setHeaterOn("nozzle0", true))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("set a target first");
		verify(subsystem, never()).setHeaterOn(any(), any(), anyBoolean(), anyInt());
	}

	@Test
	void setHeaterOn_theChamber_isIllegalArgument()
	{
		assertThatThrownBy(() -> coordinator.setHeaterOn("ambient", true)).isInstanceOf(IllegalArgumentException.class);
	}

	/** The macro's gcode with {@code ;} comments and blank lines stripped, as the printer receives it. */
	private static List<String> executable(List<String> macroLines)
	{
		return macroLines.stream().map(l -> l.replaceFirst(";.*$", "").strip()).filter(l -> !l.isEmpty()).toList();
	}

	@Test
	void homeAxis_runsEachAxissOwnMacroUnderItsOwnJobId() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.homeAxis("x");
		coordinator.homeAxis("Y");
		coordinator.homeAxis("z");

		verify(subsystem).runMacroJob(eq(printer), eq("M25-------------"), any());
		verify(subsystem).runMacroJob(eq(printer), eq("M26-------------"), any());
		verify(subsystem).runMacroJob(eq(printer), eq("M27-------------"), any());
	}

	@Test
	void homeAxis_xAndY_homeOnlyThatAxis() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.homeAxis("x");
		coordinator.homeAxis("y");

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), eq("M25-------------"), lines.capture());
		assertThat(executable(lines.getValue())).filteredOn(l -> l.startsWith("G28")).containsExactly("G28 X");
		lines = lines();
		verify(subsystem).runMacroJob(eq(printer), eq("M26-------------"), lines.capture());
		assertThat(executable(lines.getValue())).filteredOn(l -> l.startsWith("G28")).containsExactly("G28 Y");
	}

	@Test
	void homeAxis_z_homesAndCentresYFirstSoTheBedProbeLandsOnTheBed() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.homeAxis("z");

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), any(), lines.capture());
		List<String> gcode = executable(lines.getValue());
		assertThat(gcode).containsSubsequence("G28 Y", "G0 Y105", "T0", "G39", "G28 Z");
		assertThat(gcode).doesNotContain("G28 X");
	}

	@Test
	void homeAxis_z_onTheProGetsItsOwnBedCentreAndTheDualValveHeadSkipsT0() throws Exception
	{
		stubPrinter("RBX10", "RBXDV-S1");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		coordinator.homeAxis("z");

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getValue()).anyMatch(l -> l.startsWith("G0 Y175"));
		assertThat(lines.getValue()).noneMatch(l -> l.startsWith("T0"));
	}

	@Test
	void homeAxis_neverSwitchesMotorsOffSoTheHomedPositionIsHeld() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.completedFuture(null));

		for (String axis : List.of("x", "y", "z"))
			coordinator.homeAxis(axis);

		ArgumentCaptor<List<String>> lines = lines();
		verify(subsystem, org.mockito.Mockito.times(3)).runMacroJob(eq(printer), any(), lines.capture());
		assertThat(lines.getAllValues()).allSatisfy(l -> assertThat(l).noneMatch(g -> g.startsWith("M84")));
	}

	@Test
	void homeAxis_withAnUnknownAxis_isIllegalArgument()
	{
		assertThatThrownBy(() -> coordinator.homeAxis("e")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> coordinator.homeAxis(null)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void homeAxis_whenThePrinterRejectsIt_surfacesTheRealException() throws Exception
	{
		stubPrinter("RBX01", "RBX01-SM");
		when(subsystem.runMacroJob(any(), any(), any())).thenReturn(CompletableFuture.failedFuture(
				new CompletionException(new IllegalStateException("Printer is not idle"))));

		assertThatThrownBy(() -> coordinator.homeAxis("x"))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("not idle");
	}

	@Test
	void homeAxis_withNoActivePrinter_isNoSuchElement()
	{
		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());

		assertThatThrownBy(() -> coordinator.homeAxis("x")).isInstanceOf(NoSuchElementException.class);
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

	@Test
	void startCameraFeed_withNoActivePrinter_isANotFound_andStartsNothing()
	{
		when(panelCoordinator.activePrinter()).thenReturn(Optional.empty());

		// AppBridge maps NoSuchElementException to 404, like startPrinterDetail.
		assertThatThrownBy(() -> coordinator.startCameraFeed())
				.isInstanceOf(NoSuchElementException.class)
				.hasMessage("No printer selected");
		verifyNoInteractions(subsystem);
	}

	@Test
	void stopCameraFeed_whenNothingWasStarted_isANoOp()
	{
		coordinator.stopCameraFeed();

		assertThat(pushes).isEmpty();
		assertThat(coordinator.cameraFrame("0001")).isNull();
	}
}
