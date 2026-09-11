package org.rbxslicer.printer.network.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Unit test for {@link RootProbe#toDiscoveredServer}, the mapping shared by
 * {@link ServerDiscoveryTask}'s per-tick scan and {@link ServerDiscoveryService#probe(String)}'s
 * manual-entry path. Exercises only the pure mapping — no live Root server is involved
 * (see {@link RootProbe}'s class Javadoc for why {@link ServerDiscoveryService#probe} itself
 * isn't fixtured against a live server).
 */
class RootProbeTest
{
	@Test
	void mapsAllFieldsFromAFullResponse()
	{
		WhoAreYouResponse who = new WhoAreYouResponse(
				"Workshop Root", "1.18.0", "192.168.1.42",
				List.of("FF0000", "00FF00"), "root-uuid-123", "upgrading");

		DiscoveredServer server = RootProbe.toDiscoveredServer("192.168.1.42", who);

		assertThat(server.getServerAddress()).isEqualTo("192.168.1.42");
		assertThat(server.getName()).isEqualTo("Workshop Root");
		assertThat(server.getServerVersion()).isEqualTo("1.18.0");
		assertThat(server.getRootUUID()).isEqualTo("root-uuid-123");
		assertThat(server.getPrinterCount()).isEqualTo(2);
		assertThat(server.getUpgradeStatus()).isEqualTo("upgrading");
	}

	@Test
	void nullFieldsCoalesceToEmptyStringsAndZeroCount()
	{
		WhoAreYouResponse who = new WhoAreYouResponse(null, null, null, null, null, null);

		DiscoveredServer server = RootProbe.toDiscoveredServer("192.168.1.99", who);

		assertThat(server.getServerAddress()).isEqualTo("192.168.1.99");
		assertThat(server.getName()).isEmpty();
		assertThat(server.getServerVersion()).isEmpty();
		assertThat(server.getRootUUID()).isEmpty();
		assertThat(server.getPrinterCount()).isZero();
		assertThat(server.getUpgradeStatus()).isEmpty();
	}
}
