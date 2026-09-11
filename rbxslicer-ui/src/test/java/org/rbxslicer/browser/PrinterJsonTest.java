package org.rbxslicer.browser;

import java.util.List;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.protocol.domain.BusyStatus;
import org.rbxslicer.printer.protocol.domain.PauseStatus;
import org.rbxslicer.printer.protocol.domain.WhyAreWeWaitingState;
import org.rbxslicer.printer.state.HeadState;
import org.rbxslicer.printer.state.HeaterState;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;

import static org.assertj.core.api.Assertions.assertThat;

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
	// ── displayStatus / displayStatusLabel ────────────────────────────────────

	/** A fixture builder, per {@code PrinterJson}'s own Javadoc on why these tests can't drive a
	 *  real {@code RegisteredPrinter} end-to-end — {@link PrinterState}'s constructor is public but
	 *  long-argument, so this varies only the three fields {@code isBusy} actually reads. */
	private static PrinterState state(BusyStatus busyStatus, PauseStatus pauseStatus, String runningPrintJobID)
	{
		return new PrinterState(HeaterState.OFF, HeaterState.OFF, HeaterState.OFF, 0, 0, false,
				HeadState.ABSENT, ReelState.absent(0), ReelState.absent(1), false, false, 0,
				busyStatus, pauseStatus, WhyAreWeWaitingState.NOT_WAITING, runningPrintJobID, 0,
				false, false, false);
	}

	private static final PrinterState IDLE_STATE = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, "");

	@Test
	void connectedIsIdleWhenTheStateIsQuiet()
	{
		assertThat(PrinterJson.displayStatus(ConnectionStatus.CONNECTED, IDLE_STATE)).isEqualTo("idle");
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.CONNECTED, IDLE_STATE)).isEqualTo("Idle");
	}

	@Test
	void connectedIsBusyWhenAJobIsRunning()
	{
		PrinterState printing = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, "job-42");
		assertThat(PrinterJson.displayStatus(ConnectionStatus.CONNECTED, printing)).isEqualTo("busy");
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.CONNECTED, printing)).isEqualTo("Busy");
	}

	@Test
	void connectedIsBusyWhenBusyStatusIsNotIdle()
	{
		PrinterState loadingFilament = state(BusyStatus.LOADING_FILAMENT_E, PauseStatus.NOT_PAUSED, "");
		assertThat(PrinterJson.displayStatus(ConnectionStatus.CONNECTED, loadingFilament)).isEqualTo("busy");
	}

	@Test
	void connectedIsBusyWhenPaused()
	{
		PrinterState paused = state(BusyStatus.NOT_BUSY, PauseStatus.PAUSED, "job-42");
		assertThat(PrinterJson.displayStatus(ConnectionStatus.CONNECTED, paused)).isEqualTo("busy");
	}

	@Test
	void connectingIsIdleRegardlessOfState()
	{
		// Connecting is this app still finding out what state the printer is in, not the printer
		// doing work — never "busy" even if the last-known snapshot happened to say so.
		PrinterState stalePrintingState = state(BusyStatus.NOT_BUSY, PauseStatus.NOT_PAUSED, "job-42");
		assertThat(PrinterJson.displayStatus(ConnectionStatus.CONNECTING, stalePrintingState)).isEqualTo("idle");
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.CONNECTING, stalePrintingState))
				.isEqualTo("Connecting…");
	}

	@Test
	void disconnectedAndErrorBothDisplayAsOfflineRegardlessOfState()
	{
		assertThat(PrinterJson.displayStatus(ConnectionStatus.DISCONNECTED, IDLE_STATE)).isEqualTo("offline");
		assertThat(PrinterJson.displayStatus(ConnectionStatus.ERROR, IDLE_STATE)).isEqualTo("offline");
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.DISCONNECTED, IDLE_STATE)).isEqualTo("Offline");
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.ERROR, IDLE_STATE)).isEqualTo("Error");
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
}
