package org.rbxslicer.printer.network.discovery;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

import javafx.concurrent.Task;

/**
 * JavaFX {@link Task} that performs one Root-server discovery scan tick for
 * {@link ServerDiscoveryService}.
 *
 * <p>Created by {@link ServerDiscoveryService#createTask()}; do not instantiate directly. Runs on
 * a background thread managed by the service.
 *
 * <p>Protocol:
 * <ol>
 *   <li>UDP multicast {@code "Ello?"} to {@code 224.0.0.1:6889}; collect {@code "IAmHere"} replies.</li>
 *   <li>Per responding IP: unauthenticated HTTP GET {@code /api/discovery/whoareyou?pc=yes&rid=yes}
 *       → {@link DiscoveredServer}.</li>
 * </ol>
 *
 * <p>No PIN required — {@code whoareyou} is an open endpoint on the Root server.
 *
 * <p>Extracted from {@code NetworkPrinterScanTask} which previously fused Root discovery with
 * printer enumeration.
 */
class ServerDiscoveryTask extends Task<List<DiscoveredServer>>
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int UDP_WAIT_MS = 2000;
	private static final int UDP_POLL_MS = 100;

	private static final String CHARSET = "US-ASCII";

	private final ObjectMapper mapper;

	ServerDiscoveryTask(ObjectMapper mapper)
	{
		this.mapper = mapper;
	}

	@Override
	protected List<DiscoveredServer> call() throws Exception
	{
		updateMessage("Scanning network for Robox Root servers…");

		List<InetAddress> servers = discoverServers();
		LOGGER.debug("Root discovery: {} server(s) found via UDP", servers.size());

		List<DiscoveredServer> results = new ArrayList<>();
		int i = 0;
		for (InetAddress addr : servers)
		{
			if (isCancelled())
				break;
			updateProgress(++i, servers.size());
			DiscoveredServer root = queryRoot(addr);
			if (root != null)
				results.add(root);
		}

		updateProgress(servers.size(), servers.size());
		updateMessage("Root discovery complete: " + results.size() + " server(s)");
		LOGGER.debug("Root discovery complete: {} server(s)", results.size());
		return results;
	}

	// -------------------------------------------------------------------------
	// UDP multicast probe
	// -------------------------------------------------------------------------

	private List<InetAddress> discoverServers() throws IOException, InterruptedException
	{
		NetworkInterface networkInterface = findNetworkInterface();
		if (networkInterface == null)
		{
			LOGGER.warn("No usable network interface found for multicast discovery");
			return List.of();
		}

		List<InetAddress> found = new ArrayList<>();

		try (DatagramChannel channel = DatagramChannel.open(StandardProtocolFamily.INET))
		{
			channel.setOption(StandardSocketOptions.SO_REUSEADDR, true);
			channel.bind(new InetSocketAddress(ServerProtocol.MULTICAST_PORT));
			channel.setOption(StandardSocketOptions.IP_MULTICAST_IF, networkInterface);
			channel.configureBlocking(false);

			InetSocketAddress group = new InetSocketAddress(
					ServerProtocol.MULTICAST_ADDRESS, ServerProtocol.MULTICAST_PORT);

			ByteBuffer send = ByteBuffer.wrap(ServerProtocol.DISCOVER_MESSAGE.getBytes(CHARSET));
			channel.send(send, group);
			LOGGER.debug("Sent UDP discovery probe to {}", group);

			long deadline = System.currentTimeMillis() + UDP_WAIT_MS;
			while (System.currentTimeMillis() < deadline && !isCancelled())
			{
				ByteBuffer buf = ByteBuffer.allocate(100);
				InetSocketAddress from = (InetSocketAddress) channel.receive(buf);
				if (from != null)
				{
					byte[] bytes = new byte[buf.position()];
					buf.rewind();
					buf.get(bytes);
					String msg = new String(bytes, CHARSET);

					if (ServerProtocol.RESPOND_MESSAGE.equals(msg))
					{
						LOGGER.debug("Root server response from {}", from.getAddress());
						found.add(from.getAddress());
					}
					else if (!ServerProtocol.DISCOVER_MESSAGE.equals(msg))
					{
						LOGGER.debug("Unexpected UDP message from {}: {}", from.getAddress(), msg);
					}
				}
				else
				{
					Thread.sleep(UDP_POLL_MS);
				}
			}
		}

		return found;
	}

	/**
	 * Finds the first non-loopback, non-link-local network interface. Falls back to loopback.
	 * Returns {@code null} if none available.
	 *
	 * <p>Ported from {@code celtech.roboxbase.comms.RemoteServerDetector}.
	 */
	static NetworkInterface findNetworkInterface()
	{
		try
		{
			Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
			if (ifaces != null)
			{
				while (ifaces.hasMoreElements())
				{
					NetworkInterface ni = ifaces.nextElement();
					Enumeration<InetAddress> addrs = ni.getInetAddresses();
					while (addrs.hasMoreElements())
					{
						InetAddress ia = addrs.nextElement();
						if (!ia.isLinkLocalAddress() && !ia.isLoopbackAddress())
							return ni;
					}
				}
			}
		}
		catch (SocketException ex)
		{
			LOGGER.warn("Failed to enumerate network interfaces: {}", ex.getMessage());
		}

		try
		{
			return NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress());
		}
		catch (SocketException ex)
		{
			LOGGER.warn("Could not get loopback interface: {}", ex.getMessage());
			return null;
		}
	}

	// -------------------------------------------------------------------------
	// HTTP whoareyou (unauthenticated)
	// -------------------------------------------------------------------------

	/**
	 * Queries the unauthenticated {@code whoareyou} endpoint of the Root server at
	 * {@code serverAddr} and returns a {@link DiscoveredServer}, or {@code null} on failure.
	 */
	private DiscoveredServer queryRoot(InetAddress serverAddr)
	{
		String ip = serverAddr.getHostAddress();
		try
		{
			WhoAreYouResponse who = new RootHttpClient(ip, mapper)
					.get("/api/discovery/whoareyou?pc=yes&rid=yes", null, WhoAreYouResponse.class);
			if (who == null)
			{
				LOGGER.debug("No whoareyou response from {}", ip);
				return null;
			}

			int printerCount = (who.getPrinterColours() != null)
					? who.getPrinterColours().size() : 0;

			return new DiscoveredServer(
					ip,
					who.getName() != null ? who.getName() : "",
					who.getServerVersion() != null ? who.getServerVersion() : "",
					who.getRootUUID() != null ? who.getRootUUID() : "",
					printerCount,
					who.getUpgradeStatus() != null ? who.getUpgradeStatus() : "");
		}
		catch (IOException ex)
		{
			LOGGER.warn("Failed to query Root server at {}: {}", ip, ex.getMessage());
			return null;
		}
	}
}
