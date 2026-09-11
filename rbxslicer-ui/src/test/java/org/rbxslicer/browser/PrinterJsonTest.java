package org.rbxslicer.browser;

import com.fasterxml.jackson.databind.node.ObjectNode;

import org.junit.jupiter.api.Test;

import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;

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

	@Test
	void connectedAndConnectingBothDisplayAsIdle()
	{
		assertThat(PrinterJson.displayStatus(ConnectionStatus.CONNECTED)).isEqualTo("idle");
		assertThat(PrinterJson.displayStatus(ConnectionStatus.CONNECTING)).isEqualTo("idle");
	}

	@Test
	void disconnectedAndErrorBothDisplayAsOffline()
	{
		assertThat(PrinterJson.displayStatus(ConnectionStatus.DISCONNECTED)).isEqualTo("offline");
		assertThat(PrinterJson.displayStatus(ConnectionStatus.ERROR)).isEqualTo("offline");
	}

	@Test
	void statusLabelsDistinguishAllFourStatusesEvenWhereDisplayStatusCollapsesThem()
	{
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.CONNECTED)).isEqualTo("Idle");
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.CONNECTING)).isEqualTo("Connecting…");
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.DISCONNECTED)).isEqualTo("Offline");
		assertThat(PrinterJson.displayStatusLabel(ConnectionStatus.ERROR)).isEqualTo("Error");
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
}
