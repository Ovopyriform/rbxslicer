package org.rbxslicer.printer.network;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.PrinterConnectionException;
import org.rbxslicer.printer.network.discovery.DiscoveredServer;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.protocol.json.CeltechCommandCodec;

/**
 * Unit tests for {@link NetworkPrinterConnection}.
 *
 * <p>HTTP network behaviour is covered by manual / integration tests. These tests verify
 * connection type reporting and the unreachable-host error paths without a real network.
 */
class NetworkPrinterConnectionTest
{
	private static final String SERVER_ADDRESS = "192.168.1.5";
	private static final String PRINTER_ID = "RBX01-sm-1426-RBX-0001-C";

	private RegisteredServer server;
	private NetworkPrinterConnection connection;

	@BeforeEach
	void setUp()
	{
		DiscoveredServer discoveredServer = new DiscoveredServer(
				SERVER_ADDRESS, "Test Root", "2.01.00", "uuid-1234", 1, "");
		server = mock(RegisteredServer.class);
		when(server.getDiscoveredRoot()).thenReturn(discoveredServer);
		when(server.getPin()).thenReturn("0000");

		connection = new NetworkPrinterConnection(server, PRINTER_ID, new CeltechCommandCodec());
	}

	@Test
	void getType_returnsNetwork()
	{
		assertThat(connection.getType()).isEqualTo(ConnectionType.NETWORK);
	}

	@Test
	void close_whenServerUnreachable_doesNotThrow()
	{
		// close() must be idempotent — swallows failures per IPrinterConnection contract
		RegisteredServer unreachableServer = mock(RegisteredServer.class);
		DiscoveredServer unreachableRoot = new DiscoveredServer(
				"127.0.0.1:19999", "Unreachable", "0", "uuid-x", 0, "");
		when(unreachableServer.getDiscoveredRoot()).thenReturn(unreachableRoot);
		when(unreachableServer.getPin()).thenReturn("0000");

		NetworkPrinterConnection unreachable = new NetworkPrinterConnection(
				unreachableServer, PRINTER_ID, new CeltechCommandCodec());

		unreachable.close(); // must not throw
		unreachable.close(); // idempotent
	}

	@Test
	void isAlive_whenServerUnreachable_returnsFalse()
	{
		RegisteredServer unreachableServer = mock(RegisteredServer.class);
		DiscoveredServer unreachableRoot = new DiscoveredServer(
				"127.0.0.1:19999", "Unreachable", "0", "uuid-x", 0, "");
		when(unreachableServer.getDiscoveredRoot()).thenReturn(unreachableRoot);
		when(unreachableServer.getPin()).thenReturn("0000");

		NetworkPrinterConnection unreachable = new NetworkPrinterConnection(
				unreachableServer, PRINTER_ID, new CeltechCommandCodec());

		assertThat(unreachable.isAlive()).isFalse();
	}

	@Test
	void open_whenServerUnreachable_throwsPrinterConnectionException()
	{
		RegisteredServer unreachableServer = mock(RegisteredServer.class);
		DiscoveredServer unreachableRoot = new DiscoveredServer(
				"127.0.0.1:19999", "Unreachable", "0", "uuid-x", 0, "");
		when(unreachableServer.getDiscoveredRoot()).thenReturn(unreachableRoot);
		when(unreachableServer.getPin()).thenReturn("0000");

		NetworkPrinterConnection unreachable = new NetworkPrinterConnection(
				unreachableServer, PRINTER_ID, new CeltechCommandCodec());

		assertThatThrownBy(unreachable::open)
				.isInstanceOf(PrinterConnectionException.class);
	}
}
