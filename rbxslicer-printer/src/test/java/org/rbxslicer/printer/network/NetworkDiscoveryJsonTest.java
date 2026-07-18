package org.rbxslicer.printer.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.DiscoveredPrinter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tests that network-printer {@link DiscoveredPrinter} objects produced by
 * {@link NetworkPrinterScanTask#parseNetworkPrinter} serialise correctly to JSON
 * with the field names expected by the CEF JS bridge.
 */
class NetworkDiscoveryJsonTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static DiscoveredPrinter networkPrinter()
	{
		return NetworkPrinterScanTask.parseNetworkPrinter(
				"192.168.1.5", "RBX01-sm-1426-RBX-0001-C", "2.01.00", "Workshop Root", "FF8800");
	}

	@Test
	void serialisesNetworkPrinterToValidJsonArray() throws Exception
	{
		String json = MAPPER.writeValueAsString(List.of(networkPrinter()));

		assertThat(json).startsWith("[").endsWith("]");
		List<DiscoveredPrinter> parsed = MAPPER.readValue(json, new TypeReference<>() {});
		assertThat(parsed).hasSize(1);
		assertThat(parsed.get(0).getConnectionType()).isEqualTo("NETWORK");
		assertThat(parsed.get(0).getServerAddress()).isEqualTo("192.168.1.5");
		assertThat(parsed.get(0).getPortPath()).isEqualTo("");
	}

	@Test
	void serialisesEmptyListToEmptyJsonArray() throws Exception
	{
		assertThat(MAPPER.writeValueAsString(List.of())).isEqualTo("[]");
	}

	@Test
	void jsonFieldNamesIncludeConnectionTypeAndServerAddress() throws Exception
	{
		String json = MAPPER.writeValueAsString(List.of(networkPrinter()));

		assertThat(json).contains("\"connectionType\"");
		assertThat(json).contains("\"serverAddress\"");
		assertThat(json).contains("\"NETWORK\"");
		assertThat(json).contains("\"192.168.1.5\"");
	}
}
