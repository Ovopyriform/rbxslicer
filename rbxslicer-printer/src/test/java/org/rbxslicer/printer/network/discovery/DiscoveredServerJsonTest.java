package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Tests that {@link DiscoveredServer} serialises correctly to and from JSON.
 */
class DiscoveredServerJsonTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static DiscoveredServer sample()
	{
		return new DiscoveredServer("192.168.1.5", "Root Server", "2.0.0", "uuid-1234", 2, "");
	}

	@Test
	void roundTrip_preservesAllFields() throws Exception
	{
		DiscoveredServer original = sample();
		String json = MAPPER.writeValueAsString(original);
		DiscoveredServer parsed = MAPPER.readValue(json, DiscoveredServer.class);

		assertThat(parsed.getServerAddress()).isEqualTo("192.168.1.5");
		assertThat(parsed.getName()).isEqualTo("Root Server");
		assertThat(parsed.getServerVersion()).isEqualTo("2.0.0");
		assertThat(parsed.getRootUUID()).isEqualTo("uuid-1234");
		assertThat(parsed.getPrinterCount()).isEqualTo(2);
		assertThat(parsed.getUpgradeStatus()).isEmpty();
	}

	@Test
	void roundTrip_zeroPrinterCount() throws Exception
	{
		DiscoveredServer root = new DiscoveredServer("10.0.0.1", "Root", "1.0", "", 0, "");
		String json = MAPPER.writeValueAsString(root);
		DiscoveredServer parsed = MAPPER.readValue(json, DiscoveredServer.class);

		assertThat(parsed.getPrinterCount()).isZero();
	}
}
