package org.rbxslicer.browser;

import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printhead.PrintHeadLibraryManager;
import org.rbxslicer.printer.network.discovery.CameraInfo;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.material.MaterialType;
import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.EEPROMState;
import org.rbxslicer.printer.protocol.domain.HeaterMode;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.domain.WhyAreWeWaitingState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.HeaterState;
import org.rbxslicer.printer.state.LightState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printhead.HeadType;
import org.rbxslicer.printhead.NozzleHeater;
import org.rbxslicer.printhead.RbxPrintHead;
import org.rbxslicer.printhead.ValveType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit test for {@link PrinterJson}'s pure mapping functions.
 *
 * <p>{@link org.rbxslicer.printer.manager.RegisteredPrinter} and
 * {@link org.rbxslicer.printer.network.discovery.RegisteredServer} have package-private
 * constructors (only {@code PrinterManager}/{@code ServerManager} can build one), so
 * {@link PrinterJson#printerSummaryJson}/{@link PrinterJson#discoveryStateJson} can't be driven
 * end-to-end from this module. Every function tested here was widened to package-private (not
 * {@code private}) specifically so its logic — the part that actually has decisions in it — stays
 * covered without those live objects; see each function's own Javadoc in {@code PrinterJson}.
 */
class PrinterJsonTest
{
	// ── connectionToken ────────────────────────────────────────────────────────

	@Test
	void connectionTokenReflectsTheRootsNetworkUnstableFlag()
	{
		assertThat(PrinterJson.connectionToken(true)).isEqualTo("unstable");
		assertThat(PrinterJson.connectionToken(false)).isEqualTo("stable");
	}

	// ── statusToken / detailToken ──────────────────────────────────────────────

	/** A fixture builder, per {@code PrinterJson}'s own Javadoc on why these tests can't drive a
	 *  real {@code RegisteredPrinter} end-to-end — {@link PrinterState}'s constructor is public but
	 *  long-argument, so this varies only the fields {@code connectedStatusToken} actually reads. */
	private static PrinterState state(BusyStatus busyStatus, PauseStatus pauseStatus,
			WhyAreWeWaitingState whyAreWeWaitingState, String runningPrintJobID)
	{
		return new PrinterState(HeaterState.OFF, HeaterState.OFF, HeaterState.OFF, 0, 0, false,
				HeadState.ABSENT, ReelState.absent(0), ReelState.absent(1), false, false, 0,
				busyStatus, pauseStatus, whyAreWeWaitingState, runningPrintJobID, 0,
				false, false, false, false, false);
	}

	private static PrinterState state(BusyStatus busyStatus, PauseStatus pauseStatus, String runningPrintJobID)
	{
		return state(busyStatus, pauseStatus, WhyAreWeWaitingState.NOT_WAITING, runningPrintJobID);
	}

	private static final PrinterState IDLE_STATE = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, "");

	@Test
	void connectedIsIdleWhenTheStateIsQuiet()
	{
		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, IDLE_STATE)).isEqualTo("idle");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, IDLE_STATE)).isNull();
	}

	@Test
	void connectedIsPrintingWhenAJobIsRunning()
	{
		PrinterState printing = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, "job-42");
		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, printing)).isEqualTo("printing");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, printing)).isNull();
	}

	@Test
	void connectedIsBusyWhenBusyStatusIsNotIdleAndNothingElseApplies()
	{
		PrinterState loadingFilament = state(BusyStatus.LOADING_FILAMENT_E, PauseStatus.NOT_PAUSED, "");
		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, loadingFilament)).isEqualTo("busy");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, loadingFilament))
				.isEqualTo("printerStatus.loadingFilamentE");
	}

	@Test
	void aJustAckedCommandStillSettlingReadsAsBusyMoving()
	{
		PrinterState pending = IDLE_STATE.withCommandPending(true);

		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, pending)).isEqualTo("busy");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, pending)).isEqualTo("printerStatus.moving");
	}

	@Test
	void connectedIsHeatingWhenWaitingOnATemperature()
	{
		PrinterState heating = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED,
				WhyAreWeWaitingState.NOZZLE_HEATING, "");
		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, heating)).isEqualTo("heating");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, heating))
				.isEqualTo("printerStatus.nozzleHeating");
	}

	@Test
	void connectedIsPausedWhenPausedEvenWithAJobRunning()
	{
		// Paused outranks printing — the more actionable fact when both are true at once.
		PrinterState paused = state(BusyStatus.NOT_BUSY, PauseStatus.PAUSED, "job-42");
		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, paused)).isEqualTo("paused");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, paused)).isEqualTo("printerStatus.paused");
	}

	@Test
	void aRunningMacroJobIsBusyWithItsOwnLabel_notPrinting()
	{
		// Homing runs as an SD-card job, so the printer reports a job id - but it isn't a print.
		PrinterState homing = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, "M24-------------");

		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, homing)).isEqualTo("busy");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, homing))
				.isEqualTo("printerStatus.macro.homing");
	}

	@Test
	void aRunningRemoveHeadMacro_isBusyWithItsOwnLabel()
	{
		PrinterState removing = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, "M20-------------");

		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, removing)).isEqualTo("busy");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, removing))
				.isEqualTo("printerStatus.macro.removeHead");
	}

	@Test
	void aFilamentEject_isBusyAndReportsTheFirmwaresEjectingStatus()
	{
		// M121 isn't a job, so there's no running job id — the firmware busy flag is the only signal
		PrinterState ejecting = state(BusyStatus.UNLOADING_FILAMENT_D, PauseStatus.NOT_PAUSED, "");

		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, ejecting)).isEqualTo("busy");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, ejecting))
				.isEqualTo("printerStatus.ejectingFilamentD");
	}

	@Test
	void reelsJson_tagsEachReelLoadedFromItsOwnExtruderAndSwitch()
	{
		PrinterState u = PrinterState.UNKNOWN;
		// E fitted + switch 1 closed (reel 0 loaded); D fitted but switch 2 open (reel 1 not loaded)
		PrinterState state = new PrinterState(u.getNozzle0(), u.getNozzle1(), u.getBed(), 0, 0, false,
				u.getHead(), u.getReel0(), u.getReel1(), true, true, 0,
				u.getBusyStatus(), u.getPauseStatus(), u.getWhyAreWeWaitingState(),
				"", 0, false, false, false, true, false);

		var reels = PrinterJson.reelsJson(state, null);

		assertThat(reels.get(0).get("reel").asInt()).isZero();
		assertThat(reels.get(0).get("loaded").asBoolean()).isTrue();
		assertThat(reels.get(1).get("reel").asInt()).isEqualTo(1);
		assertThat(reels.get(1).get("loaded").asBoolean()).isFalse();
	}

	@Test
	void aRunningMacroWithNoDedicatedLabel_isBusyAndFallsBackToTheFirmwareBusyStatus()
	{
		PrinterState purging = state(BusyStatus.LOADING_FILAMENT_E, PauseStatus.NOT_PAUSED, "M13-------------");

		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, purging)).isEqualTo("busy");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTED, purging))
				.isEqualTo(BusyStatus.LOADING_FILAMENT_E.getI18nString());
	}

	@Test
	void printingOutranksHeatingAndBusy()
	{
		PrinterState printingWhileWaiting = state(BusyStatus.BUSY, PauseStatus.NOT_PAUSED,
				WhyAreWeWaitingState.BED_HEATING, "job-42");
		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, printingWhileWaiting)).isEqualTo("printing");
	}

	@Test
	void heatingOutranksBusy()
	{
		PrinterState waitingWhileBusy = state(BusyStatus.BUSY, PauseStatus.NOT_PAUSED,
				WhyAreWeWaitingState.COOLING, "");
		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTED, waitingWhileBusy)).isEqualTo("heating");
	}

	@Test
	void connectingIsItsOwnTokenRegardlessOfState()
	{
		// Connecting is this app still finding out what state the printer is in, not the printer
		// doing work — never "printing"/"busy" even if the last-known snapshot happened to say so.
		PrinterState stalePrintingState = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, "job-42");
		assertThat(PrinterJson.statusToken(ConnectionStatus.CONNECTING, stalePrintingState)).isEqualTo("connecting");
		assertThat(PrinterJson.detailToken(ConnectionStatus.CONNECTING, stalePrintingState)).isNull();
	}

	@Test
	void disconnectedAndErrorAreDistinctTokensRegardlessOfState()
	{
		assertThat(PrinterJson.statusToken(ConnectionStatus.DISCONNECTED, IDLE_STATE)).isEqualTo("offline");
		assertThat(PrinterJson.statusToken(ConnectionStatus.ERROR, IDLE_STATE)).isEqualTo("error");
		assertThat(PrinterJson.detailToken(ConnectionStatus.DISCONNECTED, IDLE_STATE)).isNull();
		assertThat(PrinterJson.detailToken(ConnectionStatus.ERROR, IDLE_STATE)).isNull();
	}

	// ── resolveName ────────────────────────────────────────────────────────

	private static final RbxPrinter RBX01 = new RbxPrinter("RBX01", "Robox", List.of(), List.of(), 210, 150, 100);

	@Test
	void resolveNamePrefersTheDiscoveredFriendlyName()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm",
				"0001", "D768", "Workshop RBX-01", "FF8800");
		assertThat(PrinterJson.resolveName(dp, Optional.of(RBX01), "0001")).isEqualTo("Workshop RBX-01");
	}

	@Test
	void resolveNameFallsBackToTheHardwareDefinitionNameWhenNoFriendlyNameIsSet()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm",
				"0001", "D768", "", "FF8800");
		assertThat(PrinterJson.resolveName(dp, Optional.of(RBX01), "0001")).isEqualTo("Robox");
	}

	@Test
	void resolveNameFallsBackToTheDiscoveredModelWhenNoDefinitionResolves()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX99", "sm",
				"0001", "D768", "", "FF8800");
		assertThat(PrinterJson.resolveName(dp, Optional.empty(), "0001")).isEqualTo("RBX99");
	}

	@Test
	void resolveNameFallsBackToTheIdentityAsALastResort()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "", "sm",
				"0001", "D768", "", "FF8800");
		assertThat(PrinterJson.resolveName(dp, Optional.empty(), "0001")).isEqualTo("0001");
	}

	// ── metaLine ───────────────────────────────────────────────────────────

	@Test
	void metaLineForUsbShowsThePortPath()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("USB", "/dev/ttyACM0", "", "RBX01", "sm",
				"0001", "D768", "My Robox", "FF8800");
		assertThat(PrinterJson.metaLine(ConnectionType.USB, dp)).isEqualTo("USB · /dev/ttyACM0");
	}

	@Test
	void metaLineForNetworkShowsTheServerAddress()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.42", "", "",
				"session-handle", "1.18.0", "Workshop Root", "FF8800");
		assertThat(PrinterJson.metaLine(ConnectionType.NETWORK, dp)).isEqualTo("Network · 192.168.1.42");
	}

	@Test
	void metaLineForVirtualIsJustVirtual()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("VIRTUAL", "", "", "RBX01", "", "VP0001",
				"D999", "Virtual RBX01", "888780");
		assertThat(PrinterJson.metaLine(ConnectionType.VIRTUAL, dp)).isEqualTo("Virtual");
	}

	@Test
	void metaLineFallsBackToADashWhenTheAddressFieldIsBlank()
	{
		DiscoveredPrinter usbNoPort = new DiscoveredPrinter("USB", "", "", "RBX01", "sm",
				"0001", "D768", "My Robox", "FF8800");
		DiscoveredPrinter networkNoAddress = new DiscoveredPrinter("NETWORK", "", "", "", "",
				"session-handle", "1.18.0", "Workshop Root", "FF8800");

		assertThat(PrinterJson.metaLine(ConnectionType.USB, usbNoPort)).isEqualTo("USB · —");
		assertThat(PrinterJson.metaLine(ConnectionType.NETWORK, networkNoAddress)).isEqualTo("Network · —");
	}

	// ── rootSummaryJson ────────────────────────────────────────────────────

	@Test
	void rootSummaryJsonCarriesEveryDiscoveredField()
	{
		DiscoveredServer root = new DiscoveredServer("192.168.1.42", "Workshop Root", "1.18.0",
				"root-uuid-123", 2, "upgrading");

		ObjectNode json = PrinterJson.rootSummaryJson(root, true);

		assertThat(json.get("serverAddress").asText()).isEqualTo("192.168.1.42");
		assertThat(json.get("name").asText()).isEqualTo("Workshop Root");
		assertThat(json.get("serverVersion").asText()).isEqualTo("1.18.0");
		assertThat(json.get("printerCount").asInt()).isEqualTo(2);
		assertThat(json.get("upgradeStatus").asText()).isEqualTo("upgrading");
		assertThat(json.get("paired").asBoolean()).isTrue();
	}

	// ── discoveredPrinterSummaryJson ───────────────────────────────────────

	@Test
	void discoveredPrinterSummaryOmitsModelSerialAndFirmware()
	{
		// Discovery-time placeholders a network printer legitimately carries at this stage — a
		// real regression here would leak a fake serial/firmware into the Add Printer modal.
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.42",
				"" /* model unknown at discovery */, "" /* edition unknown */,
				"session-handle" /* opaque, not a real serial */,
				"1.18.0" /* the Root's version, not printer firmware */,
				"Workshop Root", "FF8800", "RBX01-sm-1426-RBX-0001-C");

		ObjectNode json = PrinterJson.discoveredPrinterSummaryJson(dp, false);

		assertThat(json.get("printerID").asText()).isEqualTo("RBX01-sm-1426-RBX-0001-C");
		assertThat(json.get("serverAddress").asText()).isEqualTo("192.168.1.42");
		assertThat(json.get("friendlyName").asText()).isEqualTo("Workshop Root");
		assertThat(json.get("colourHex").asText()).isEqualTo("FF8800");
		assertThat(json.get("added").asBoolean()).isFalse();
		assertThat(json.has("model")).isFalse();
		assertThat(json.has("serialNumber")).isFalse();
		assertThat(json.has("firmwareVersion")).isFalse();
	}

	@Test
	void discoveredPrinterSummaryReflectsAddedFlag()
	{
		DiscoveredPrinter dp = new DiscoveredPrinter("NETWORK", "", "192.168.1.42", "", "",
				"session-handle", "1.18.0", "Workshop Root", "FF8800");

		assertThat(PrinterJson.discoveredPrinterSummaryJson(dp, true).get("added").asBoolean()).isTrue();
	}

	// ── printerModelsArray ─────────────────────────────────────────────────

	@Test
	void printerModelsArrayCarriesIdAndNamePerModel()
	{
		RbxPrinter rbx01 = new RbxPrinter("RBX01", "Robox", List.of(), List.of(), 210, 150, 100);
		RbxPrinter rbx10 = new RbxPrinter("RBX10", "RoboxPRO", List.of(), List.of(), 300, 210, 400);

		ArrayNode json = PrinterJson.printerModelsArray(List.of(rbx01, rbx10));

		assertThat(json).hasSize(2);
		assertThat(json.get(0).get("id").asText()).isEqualTo("RBX01");
		assertThat(json.get(0).get("name").asText()).isEqualTo("Robox");
		assertThat(json.get(1).get("id").asText()).isEqualTo("RBX10");
		assertThat(json.get(1).get("name").asText()).isEqualTo("RoboxPRO");
	}

	@Test
	void printerModelsArrayCarriesTheCompatibleHeadIdsInDefinitionOrder()
	{
		RbxPrinter rbx01 = new RbxPrinter("RBX01", "Robox", List.of(), List.of("RBX01-SM", "RBX01-DM"), 210, 150, 100);

		ArrayNode heads = (ArrayNode) PrinterJson.printerModelsArray(List.of(rbx01)).get(0).get("compatibleHeads");

		assertThat(heads).hasSize(2);
		assertThat(heads.get(0).asText()).isEqualTo("RBX01-SM");
		assertThat(heads.get(1).asText()).isEqualTo("RBX01-DM");
	}

	@Test
	void printVolumeJsonCarriesTheDefinitionsWidthDepthAndHeight()
	{
		RbxPrinter pro = new RbxPrinter("RBX10", "RoboxPRO", List.of(), List.of(), 300, 210, 400);

		var volume = PrinterJson.printVolumeJson(pro);

		assertThat(volume.get("x").asInt()).isEqualTo(300);
		assertThat(volume.get("y").asInt()).isEqualTo(210);
		assertThat(volume.get("z").asInt()).isEqualTo(400);
	}

	/** A mocked printer with a 210 x 150 x 100 definition and {@code headTypeCode} fitted (or no head resolved). */
	private static RegisteredPrinter printerWithHead(String headTypeCode)
	{
		RegisteredPrinter printer = mock(RegisteredPrinter.class);
		PrinterState state = mock(PrinterState.class);
		when(printer.getDefinition()).thenReturn(Optional.of(
				new RbxPrinter("RBX01", "Robox", List.of(), List.of(), 210, 150, 100)));
		when(printer.getState()).thenReturn(state);
		when(state.getHead()).thenReturn(new HeadState(EEPROMState.PROGRAMMED, headTypeCode, "uid", true,
				headTypeCode == null ? null : new PrintHeadLibraryManager(null).findById(headTypeCode).orElseThrow()));
		return printer;
	}

	@Test
	void buildVolumeTakesTheFittedHeadsZReductionOffTheHeight()
	{
		assertThat(PrinterJson.buildVolume(printerWithHead("RBXDV-S1"))).containsExactly(210, 150, 96);
		assertThat(PrinterJson.buildVolume(printerWithHead("RBX01-SM"))).containsExactly(210, 150, 100);
	}

	@Test
	void buildVolumeAppliesNoReductionWhileNoHeadResolves()
	{
		assertThat(PrinterJson.buildVolume(printerWithHead(null))).containsExactly(210, 150, 100);
	}

	@Test
	void buildVolumeIsNullWithoutADefinition()
	{
		RegisteredPrinter printer = mock(RegisteredPrinter.class);
		when(printer.getDefinition()).thenReturn(Optional.empty());

		assertThat(PrinterJson.buildVolume(printer)).isNull();
	}

	// ── printerStateJson / heaterStateJson / headStateJson / reelStateJson ────

	@Test
	void heaterStateJsonCarriesCurrentTargetAndMode()
	{
		HeaterState heater = new HeaterState(HeaterMode.NORMAL, 180, 215, 210);

		ObjectNode json = PrinterJson.heaterStateJson(heater);

		assertThat(json.get("current").asInt()).isEqualTo(180);
		assertThat(json.get("target").asInt()).isEqualTo(215);
		assertThat(json.get("firstLayerTarget").asInt()).isEqualTo(210);
		assertThat(json.get("mode").asText()).isEqualTo("NORMAL");
	}

	@Test
	void headStateJsonReportsAbsentWhenNoEepromIsPresent()
	{
		ObjectNode json = PrinterJson.headStateJson(HeadState.ABSENT);

		assertThat(json.get("present").asBoolean()).isFalse();
		assertThat(json.get("typeCode").asText()).isEmpty();
		assertThat(json.get("name").isNull()).isTrue();
		assertThat(json.get("heaterCount").isNull()).isTrue();
		assertThat(json.get("nozzleCount").isNull()).isTrue();
		assertThat(json.get("maxTemperatures").isNull()).isTrue();
	}

	@Test
	void headStateJsonReportsEachNozzleHeatersMaximumInHeaterOrder()
	{
		var library = new org.rbxslicer.printhead.PrintHeadLibraryManager(null);
		RbxPrintHead single = library.findById("RBX01-SM").orElseThrow();
		RbxPrintHead dual = library.findById("RBX01-DM").orElseThrow();

		var singleMax = PrinterJson.headStateJson(new HeadState(EEPROMState.PROGRAMMED, "RBX01-SM", "u1", true, single))
				.get("maxTemperatures");
		var dualMax = PrinterJson.headStateJson(new HeadState(EEPROMState.PROGRAMMED, "RBX01-DM", "u2", true, dual))
				.get("maxTemperatures");

		assertThat(singleMax).hasSize(1);
		assertThat(singleMax.get(0).asInt()).isEqualTo(single.getNozzleHeaters().get(0).getMaximumTemperatureC());
		assertThat(dualMax).hasSize(2);
		assertThat(dualMax.get(1).asInt()).isEqualTo(dual.getNozzleHeaters().get(1).getMaximumTemperatureC());
	}

	@Test
	void headStateJsonReportsTheResolvedHeadsNozzleCountForTheCardsGlyph()
	{
		var library = new org.rbxslicer.printhead.PrintHeadLibraryManager(null);
		RbxPrintHead lite = library.findById("RBXDV-S1").orElseThrow();
		RbxPrintHead dual = library.findById("RBX01-DM").orElseThrow();

		assertThat(PrinterJson.headStateJson(
				new HeadState(EEPROMState.PROGRAMMED, "RBXDV-S1", "u1", true, lite)).get("nozzleCount").asInt())
			.isEqualTo(lite.getNozzles().size()).isEqualTo(1);
		assertThat(PrinterJson.headStateJson(
				new HeadState(EEPROMState.PROGRAMMED, "RBX01-DM", "u2", true, dual)).get("nozzleCount").asInt())
			.isEqualTo(dual.getNozzles().size()).isGreaterThan(1);
	}

	@Test
	void headStateJsonReportsTheResolvedHeadsNozzleHeaterCount()
	{
		RbxPrintHead dualMaterial = new RbxPrintHead("RBX01-DM", "Dual Material 0.3mm 0.8mm", null,
				HeadType.DUAL_MATERIAL_HEAD, ValveType.FITTED, false, 0f,
				List.of(new NozzleHeater(300, 0f, 0f), new NozzleHeater(300, 0f, 0f)), List.of());
		HeadState head = new HeadState(EEPROMState.PROGRAMMED, "RBX01-DM", "unique-id-1", true, dualMaterial);

		assertThat(PrinterJson.headStateJson(head).get("heaterCount").asInt()).isEqualTo(2);
	}

	@Test
	void headStateJsonReportsPresentAndResolvedNameWhenProgrammed()
	{
		RbxPrintHead dualMaterial = new RbxPrintHead("RBX01-DM", "Dual Material 0.3mm 0.8mm", null,
				HeadType.DUAL_MATERIAL_HEAD, ValveType.FITTED, false, 0f, List.of(), List.of());
		HeadState head = new HeadState(EEPROMState.PROGRAMMED, "RBX01-DM", "unique-id-1", true, dualMaterial);

		ObjectNode json = PrinterJson.headStateJson(head);

		assertThat(json.get("present").asBoolean()).isTrue();
		assertThat(json.get("typeCode").asText()).isEqualTo("RBX01-DM");
		assertThat(json.get("name").asText()).isEqualTo("Dual Material 0.3mm 0.8mm");
		assertThat(json.get("compatible").asBoolean()).isTrue();
	}

	@Test
	void headStateJsonNameIsNullWhenTheTypeCodeDoesNotResolve()
	{
		HeadState head = new HeadState(EEPROMState.PROGRAMMED, "UNKNOWN-HEAD", "unique-id-2", false, null);

		ObjectNode json = PrinterJson.headStateJson(head);

		assertThat(json.get("present").asBoolean()).isTrue();
		assertThat(json.get("name").isNull()).isTrue();
		assertThat(json.get("compatible").asBoolean()).isFalse();
	}

	@Test
	void reelStateJsonReportsAbsentForAnEmptyReel()
	{
		ObjectNode json = PrinterJson.reelStateJson(ReelState.absent(0));

		assertThat(json.get("present").asBoolean()).isFalse();
		assertThat(json.get("materialName").isNull()).isTrue();
	}

	@Test
	void reelStateJsonCarriesNameMaterialAndColour()
	{
		ReelState reel = new ReelState(0, EEPROMState.PROGRAMMED, "RBX-PLA-NT001",
				MaterialType.PLA, "Atomic Grey", "888780", 0f);

		ObjectNode json = PrinterJson.reelStateJson(reel);

		assertThat(json.get("present").asBoolean()).isTrue();
		assertThat(json.get("name").asText()).isEqualTo("Atomic Grey");
		assertThat(json.get("materialName").asText()).isEqualTo("PLA");
		assertThat(json.get("colourHex").asText()).isEqualTo("888780");
	}

	@Test
	void reelStateJsonReportsRemainingAsPercentOfLibraryLength(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
	{
		var library = new org.rbxslicer.material.MaterialLibraryManager(dir);
		var base = library.findById("RBX-PLA-NT001").orElseThrow();
		int lengthM = base.getDefaultLengthM() > 0 ? base.getDefaultLengthM() : PrinterJson.DEFAULT_REEL_LENGTH_M;
		ReelState reel = new ReelState(0, EEPROMState.PROGRAMMED, "RBX-PLA-NT001",
				MaterialType.PLA, "Atomic Grey", "888780", lengthM * 500f);

		assertThat(PrinterJson.reelStateJson(reel, library).get("remainingPct").asDouble()).isEqualTo(50.0);
	}

	@Test
	void reelStateJsonFallsBackTo240mWhenLibraryHasNoLength()
	{
		ReelState half = new ReelState(0, EEPROMState.PROGRAMMED, "UNKNOWN",
				MaterialType.PLA, "x", "888780", 120_000f);

		assertThat(PrinterJson.reelStateJson(half, null).get("remainingPct").asDouble()).isEqualTo(50.0);
	}

	@Test
	void reelStateJsonClampsRemainingAndNullsAbsentReel()
	{
		ReelState over = new ReelState(0, EEPROMState.PROGRAMMED, "UNKNOWN",
				MaterialType.PLA, "x", "888780", 999_999f);

		assertThat(PrinterJson.reelStateJson(over, null).get("remainingPct").asDouble()).isEqualTo(100.0);
		assertThat(PrinterJson.reelStateJson(ReelState.absent(0), null).get("remainingPct").isNull()).isTrue();
	}

	@Test
	void printerStateJsonAssemblesEveryFieldUnderTheGivenIdentity()
	{
		PrinterState state = new PrinterState(
				new HeaterState(HeaterMode.NORMAL, 180, 215, 210), HeaterState.OFF, HeaterState.OFF,
				24, 0, true,
				HeadState.ABSENT, ReelState.absent(0), ReelState.absent(1),
				true, false, 0,
				BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, WhyAreWeWaitingState.NOT_WAITING,
				"", 0, true, false, true, false, false,
				new org.rbxslicer.printer.state.HeadPosition(12.5f, 3f, 40f));

		ObjectNode json = PrinterJson.printerStateJson("0001", state);

		assertThat(json.get("identity").asText()).isEqualTo("0001");
		assertThat(json.get("nozzle0").get("current").asInt()).isEqualTo(180);
		assertThat(json.get("ambient").get("current").asInt()).isEqualTo(24);
		assertThat(json.get("ambient").get("fanOn").asBoolean()).isTrue();
		assertThat(json.get("doorOpen").asBoolean()).isTrue();
		assertThat(json.get("position").get("x").asDouble()).isEqualTo(12.5);
		assertThat(json.get("position").get("y").asDouble()).isEqualTo(3.0);
		assertThat(json.get("position").get("z").asDouble()).isEqualTo(40.0);
		assertThat(json.has("head")).isTrue();
		assertThat(json.has("reel0")).isTrue();
		assertThat(json.has("reel1")).isTrue();
	}

	@Test
	void printerStateJsonReportsUnknownLightsAsNull_notOff()
	{
		ObjectNode json = PrinterJson.printerStateJson("0001", PrinterState.UNKNOWN);

		assertThat(json.has("lights")).isTrue();
		assertThat(json.get("lights").isNull()).isTrue();
	}

	@Test
	void printerStateJsonCarriesTheRecordedLightState()
	{
		ObjectNode json = PrinterJson.printerStateJson("0001", PrinterState.UNKNOWN, new LightState(true, true, false));

		assertThat(json.get("lights").get("chamber").asBoolean()).isTrue();
		assertThat(json.get("lights").get("daylight").asBoolean()).isTrue();
		assertThat(json.get("lights").get("head").asBoolean()).isFalse();
	}

	// ── hasCamera ──────────────────────────────────────────────────────────────

	@Test
	void hasCameraIsTrueOnlyWhenTheOwningRootReportedOne()
	{
		RegisteredServer withCamera = mock(RegisteredServer.class);
		when(withCamera.getCameras()).thenReturn(List.of(new CameraInfo("video-by-id-0", "Cam", 0, "")));
		RegisteredServer cameraless = mock(RegisteredServer.class);
		when(cameraless.getCameras()).thenReturn(List.of());

		RegisteredPrinter behindCamera = mock(RegisteredPrinter.class);
		when(behindCamera.getConnectedVia()).thenReturn(withCamera);
		RegisteredPrinter behindCameraless = mock(RegisteredPrinter.class);
		when(behindCameraless.getConnectedVia()).thenReturn(cameraless);
		// USB and virtual printers have no owning Root.
		RegisteredPrinter direct = mock(RegisteredPrinter.class);
		when(direct.getConnectedVia()).thenReturn(null);

		assertThat(PrinterJson.hasCamera(behindCamera)).isTrue();
		assertThat(PrinterJson.hasCamera(behindCameraless)).isFalse();
		assertThat(PrinterJson.hasCamera(direct)).isFalse();
	}
}
