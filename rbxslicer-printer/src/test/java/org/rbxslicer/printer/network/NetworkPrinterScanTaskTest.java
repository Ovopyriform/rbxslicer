package org.rbxslicer.printer.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.DiscoveredPrinter;

/**
 * Tests for {@link NetworkPrinterScanTask}'s pure parsing and mapping logic.
 * UDP / HTTP I/O is integration-only; this suite tests only the static helpers.
 */
class NetworkPrinterScanTaskTest
{
	@Test
	void parseNetworkPrinter_opaqueId_leavesModelAndEditionBlank()
	{
		// The Root listPrinters ID is an opaque connection handle (server-side
		// PrinterRegistry.generate16DigitID()), not a dash-delimited hardware code — model and
		// edition are unknown until PrinterManager queries READ_PRINTER_ID post-connect.
		DiscoveredPrinter p = NetworkPrinterScanTask.parseNetworkPrinter(
				"192.168.1.5",
				"cf70bb0799c849fe",
				"2.01.00",
				"Workshop Root",
				"FF8800");

		assertThat(p.getConnectionType()).isEqualTo("NETWORK");
		assertThat(p.getPortPath()).isEqualTo("");
		assertThat(p.getServerAddress()).isEqualTo("192.168.1.5");
		assertThat(p.getModel()).isEqualTo("");
		assertThat(p.getEdition()).isEqualTo("");
		assertThat(p.getSerialNumber()).isEqualTo("cf70bb0799c849fe");
		assertThat(p.getFirmwareVersion()).isEqualTo("2.01.00");
		assertThat(p.getFriendlyName()).isEqualTo("Workshop Root");
		assertThat(p.getColourHex()).isEqualTo("FF8800");
		assertThat(p.getPrinterID()).isEqualTo("cf70bb0799c849fe");
	}

	@Test
	void parseNetworkPrinter_nullOptionalFields_fallbackToEmpty()
	{
		DiscoveredPrinter p = NetworkPrinterScanTask.parseNetworkPrinter(
				"10.0.0.1", "abc123",
				null, null, null);

		assertThat(p.getFirmwareVersion()).isEqualTo("");
		assertThat(p.getFriendlyName()).isEqualTo("");
		assertThat(p.getColourHex()).isEqualTo("");
	}
}
