package org.rbxslicer.printer.network.discovery;

import java.io.IOException;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Shared mapping from a Root server's unauthenticated {@code whoareyou} HTTP response to a
 * {@link DiscoveredServer}. Used by both {@link ServerDiscoveryTask}'s per-tick UDP-responder
 * lookup and {@link ServerDiscoveryService#probe(String)}'s manual-entry lookup — kept in one
 * place so the two paths can't drift.
 */
final class RootProbe
{
	private RootProbe() {}

	/**
	 * Queries the unauthenticated {@code whoareyou} endpoint of the Root server at {@code address}.
	 *
	 * @param address IP address or hostname of the candidate Root server
	 * @param mapper shared Jackson mapper
	 * @return the discovered server, or {@code null} if it returned no body
	 * @throws IOException on a transport failure (connect/read timeout, refused connection, ...)
	 */
	static DiscoveredServer probe(String address, ObjectMapper mapper) throws IOException
	{
		WhoAreYouResponse who = new RootHttpClient(address, mapper)
				.get("/api/discovery/whoareyou?pc=yes&rid=yes", null, WhoAreYouResponse.class);
		return who == null ? null : toDiscoveredServer(address, who);
	}

	/**
	 * Pure mapping from a {@code whoareyou} response to a {@link DiscoveredServer} — split out
	 * from {@link #probe} so the null-coalescing/field-derivation logic is unit-testable without a
	 * live Root server (there is no port-injection seam on {@link RootHttpClient} to fixture against).
	 */
	static DiscoveredServer toDiscoveredServer(String address, WhoAreYouResponse who)
	{
		int printerCount = (who.getPrinterColours() != null) ? who.getPrinterColours().size() : 0;

		return new DiscoveredServer(
				address,
				who.getName() != null ? who.getName() : "",
				who.getServerVersion() != null ? who.getServerVersion() : "",
				who.getRootUUID() != null ? who.getRootUUID() : "",
				printerCount,
				who.getUpgradeStatus() != null ? who.getUpgradeStatus() : "");
	}
}
