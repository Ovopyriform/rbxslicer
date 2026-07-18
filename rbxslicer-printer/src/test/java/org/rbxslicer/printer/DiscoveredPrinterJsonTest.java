package org.rbxslicer.printer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.direct.UsbPrinterMonitor;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tests that {@link DiscoveredPrinter} serialises correctly to and from JSON,
 * and that {@link UsbPrinterMonitor#toJson} produces the expected wire format
 * for the CEF bridge.
 */
class DiscoveredPrinterJsonTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private final UsbPrinterMonitor monitor = new UsbPrinterMonitor();

	private static DiscoveredPrinter usbPrinter(String port, String model, String edition,
			String serial, String fw, String name, String colour)
	{
		return new DiscoveredPrinter("USB", port, "", model, edition, serial, fw, name, colour);
	}

	@Test
	void toJsonProducesValidJsonArray() throws Exception
	{
		List<DiscoveredPrinter> printers = List.of(
				usbPrinter("/dev/ttyACM0", "RBX01", "sm", "0001", "D768", "My Robox", "FF8800"));

		String json = monitor.toJson(printers);

		assertThat(json).startsWith("[").endsWith("]");
		List<DiscoveredPrinter> parsed = MAPPER.readValue(json, new TypeReference<>() {});
		assertThat(parsed).hasSize(1);

		DiscoveredPrinter p = parsed.get(0);
		assertThat(p.getConnectionType()).isEqualTo("USB");
		assertThat(p.getPortPath()).isEqualTo("/dev/ttyACM0");
		assertThat(p.getServerAddress()).isEqualTo("");
		assertThat(p.getModel()).isEqualTo("RBX01");
		assertThat(p.getEdition()).isEqualTo("sm");
		assertThat(p.getSerialNumber()).isEqualTo("0001");
		assertThat(p.getFirmwareVersion()).isEqualTo("D768");
		assertThat(p.getFriendlyName()).isEqualTo("My Robox");
		assertThat(p.getColourHex()).isEqualTo("FF8800");
	}

	@Test
	void emptyListSerializesToEmptyJsonArray()
	{
		assertThat(monitor.toJson(List.of())).isEqualTo("[]");
	}

	@Test
	void toJsonRoundTripsMultiplePrinters() throws Exception
	{
		List<DiscoveredPrinter> original = List.of(
				usbPrinter("/dev/ttyACM0", "RBX01", "sm", "0001", "D768", "Printer One", "FF8800"),
				usbPrinter("/dev/ttyACM1", "RBX02", "dk", "0002", "D740", "Printer Two", "0088FF"));

		String json = monitor.toJson(original);
		List<DiscoveredPrinter> roundTripped = MAPPER.readValue(json, new TypeReference<>() {});

		assertThat(roundTripped).hasSize(2);
		assertThat(roundTripped.get(0).getFriendlyName()).isEqualTo("Printer One");
		assertThat(roundTripped.get(1).getFriendlyName()).isEqualTo("Printer Two");
	}

	@Test
	void jsonFieldNamesMatchExpectedContract()
	{
		// Field names are a stable contract for the JS UI — breaking them breaks the CEF bridge.
		DiscoveredPrinter p = usbPrinter("/dev/ttyACM0", "RBX01", "sm", "0001", "D768", "My Robox", "FF8800");
		String json = monitor.toJson(List.of(p));

		assertThat(json).contains("\"connectionType\"");
		assertThat(json).contains("\"portPath\"");
		assertThat(json).contains("\"serverAddress\"");
		assertThat(json).contains("\"model\"");
		assertThat(json).contains("\"edition\"");
		assertThat(json).contains("\"serialNumber\"");
		assertThat(json).contains("\"firmwareVersion\"");
		assertThat(json).contains("\"friendlyName\"");
		assertThat(json).contains("\"colourHex\"");
		assertThat(json).contains("\"printerID\"");
	}

	@Test
	void networkPrinterPrinterIDSurvivesRoundTrip() throws Exception
	{
		// Regression test: printerID is serialized via its getter but was previously absent
		// from the @JsonCreator, so deserialization silently reset it to "".
		DiscoveredPrinter original = new DiscoveredPrinter("NETWORK", "", "192.168.1.5",
				"RBX01", "sm", "0001", "D768", "Root", "FF8800", "RBX01-sm-1426-RBX-0001-C");

		String json = MAPPER.writeValueAsString(original);
		DiscoveredPrinter roundTripped = MAPPER.readValue(json, DiscoveredPrinter.class);

		assertThat(roundTripped.getPrinterID()).isEqualTo("RBX01-sm-1426-RBX-0001-C");
	}
}
