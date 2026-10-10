package org.rbxslicer.printer.manager;

import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.definition.RbxPrinter;
import org.rbxslicer.printer.direct.SerialPortManager;
import org.rbxslicer.printer.direct.UsbPrinterConnection;
import org.rbxslicer.printer.network.NetworkPrinterConnection;
import org.rbxslicer.printer.network.discovery.RegisteredServer;
import org.rbxslicer.printer.protocol.json.CeltechCommandCodec;
import org.rbxslicer.printer.protocol.json.CommandCodec;
import org.rbxslicer.printer.protocol.json.NativeCommandCodec;
import org.rbxslicer.printer.protocol.json.PrinterServerProtocol;
import org.rbxslicer.printer.virtual.VirtualPrinterConfig;
import org.rbxslicer.printer.virtual.VirtualPrinterConnection;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Creates {@link IPrinterConnection} instances for a given {@link DiscoveredPrinter}.
 *
 * <p>This is the primary test seam for {@link PrinterManager}: in tests, inject a fake factory
 * that returns mock connections so no hardware or network is required.
 *
 * <p>USB printers are created via the 1-arg {@link #create(DiscoveredPrinter)} overload.
 * Network printers require the 2-arg {@link #create(DiscoveredPrinter, RegisteredServer)} overload
 * so that the connection holds a live reference to the print server — enabling it to resolve
 * the current IP and PIN on every request (DHCP resilience) and to select the correct
 * {@link CommandCodec} for the server's wire protocol.
 *
 * <p>In production, obtain this as a container-managed singleton — see
 * {@link PrinterInjectFactory#printerConnectionFactory()}, which supplies it the module's one
 * shared {@link ObjectMapper} rather than letting it allocate its own. In tests, instantiate
 * directly with the no-arg constructor.
 */
public class PrinterConnectionFactory
{
	private final ObjectMapper objectMapper;

	public PrinterConnectionFactory()
	{
		this(new ObjectMapper());
	}

	/**
	 * @param objectMapper shared mapper used to build each network connection's HTTP client.
	 *                     This constructor is package-private to avoid exposing Jackson's
	 *                     {@code ObjectMapper} type in the public API.
	 */
	PrinterConnectionFactory(ObjectMapper objectMapper)
	{
		this.objectMapper = objectMapper;
	}

	/**
	 * Create a connection for a USB printer. Must not be called for NETWORK printers — use
	 * {@link #create(DiscoveredPrinter, RegisteredServer)} instead.
	 *
	 * @param dp the discovered USB printer to connect to
	 * @return a new, not-yet-opened {@link IPrinterConnection}
	 * @throws IllegalArgumentException if {@code dp} is not a USB printer
	 */
	public IPrinterConnection create(DiscoveredPrinter dp)
	{
		ConnectionType type = ConnectionType.fromString(dp.getConnectionType());
		if (type != ConnectionType.USB)
			throw new IllegalArgumentException(
					"create(dp) is for USB printers only; got " + type + " — use create(dp, server)");
		return new UsbPrinterConnection(
				new SerialPortManager(dp.getPortPath()), dp.getPortPath());
	}

	/**
	 * Create a connection for a network printer with a live print-server reference.
	 * The connection resolves the server address and PIN from {@code server} on every request,
	 * so a DHCP IP change is handled transparently.
	 *
	 * <p>The {@link CommandCodec} used for command serialisation is chosen from
	 * {@link RegisteredServer#getProtocol()}: original Robox Root servers use
	 * {@link CeltechCommandCodec}; the future native print server will use
	 * {@link NativeCommandCodec}.
	 *
	 * @param dp     the discovered network printer to connect to
	 * @param server the print server the printer is attached to; must not be {@code null} for NETWORK
	 * @return a new, not-yet-opened {@link IPrinterConnection}
	 * @throws IllegalArgumentException if {@code dp} is not a NETWORK printer
	 */
	public IPrinterConnection create(DiscoveredPrinter dp, RegisteredServer server)
	{
		ConnectionType type = ConnectionType.fromString(dp.getConnectionType());
		if (type != ConnectionType.NETWORK)
			throw new IllegalArgumentException(
					"create(dp, server) is for NETWORK printers only; got " + type);
		return new NetworkPrinterConnection(server, dp.getPrinterID(), codecFor(server.getProtocol()), objectMapper);
	}

	/**
	 * Create a connection for a virtual (in-process, no hardware) printer.
	 *
	 * @param config     the printer model and reel materials the virtual printer presents as
	 * @param definition the model's hardware definition (its print volume bounds simulated motion), or {@code null}
	 * @return a new, not-yet-opened {@link IPrinterConnection}
	 */
	public IPrinterConnection createVirtual(VirtualPrinterConfig config, RbxPrinter definition)
	{
		return new VirtualPrinterConnection(config, definition);
	}

	// -------------------------------------------------------------------------
	// Internals
	// -------------------------------------------------------------------------

	private static CommandCodec codecFor(PrinterServerProtocol protocol)
	{
		return switch (protocol)
		{
			case ROOT_LEGACY -> new CeltechCommandCodec();
			case NATIVE -> new NativeCommandCodec();
		};
	}
}
