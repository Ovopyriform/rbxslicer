package org.rbxslicer.printer.network;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.network.discovery.ListPrintersResponse;
import org.rbxslicer.printer.network.discovery.RootHttpClient;
import org.rbxslicer.printer.network.discovery.ServerTarget;
import org.rbxslicer.printer.network.discovery.WhoAreYouResponse;

import com.fasterxml.jackson.databind.ObjectMapper;

import javafx.concurrent.Task;

/**
 * JavaFX {@link Task} that performs one authenticated network-printer discovery tick for
 * {@link NetworkPrinterDiscoveryService}.
 *
 * <p>Created by {@link NetworkPrinterDiscoveryService#createTask()}; do not instantiate directly.
 * Runs on a background thread managed by the service.
 *
 * <p>Iterates the provided list of {@link ServerTarget}s (CONNECTED Root servers with their PINs)
 * and for each calls the authenticated {@code /api/discovery/listPrinters} endpoint. A {@code 401}
 * means the PIN changed — logs and skips that Root. UDP discovery is handled separately by
 * {@link org.rbxslicer.printer.network.discovery.ServerDiscoveryService}.
 *
 * <p>HTTP transport is delegated to {@link RootHttpClient}.
 */
class NetworkPrinterScanTask extends Task<List<DiscoveredPrinter>>
{
	private static final Logger LOGGER = LogManager.getLogger();

	private final ObjectMapper mapper;
	private final List<ServerTarget> targets;

	NetworkPrinterScanTask(ObjectMapper mapper, List<ServerTarget> targets)
	{
		this.mapper = mapper;
		this.targets = targets;
	}

	@Override
	protected List<DiscoveredPrinter> call() throws Exception
	{
		updateMessage("Querying connected Root servers for printers…");
		LOGGER.debug("Network printer scan: {} connected Root(s)", targets.size());

		List<DiscoveredPrinter> results = new ArrayList<>();
		int i = 0;
		for (ServerTarget target : targets)
		{
			if (isCancelled())
				break;
			updateProgress(++i, targets.size());
			results.addAll(queryServer(target));
		}

		updateProgress(targets.size(), targets.size());
		updateMessage("Network printer scan complete: " + results.size() + " printer(s)");
		LOGGER.debug("Network printer scan complete: {} printer(s)", results.size());
		return results;
	}

	// -------------------------------------------------------------------------
	// Per-Root HTTP query
	// -------------------------------------------------------------------------

	private List<DiscoveredPrinter> queryServer(ServerTarget target)
	{
		List<DiscoveredPrinter> printers = new ArrayList<>();
		String ip = target.serverAddress();
		RootHttpClient client = new RootHttpClient(ip, mapper);

		try
		{
			// whoareyou is unauthenticated — used for colour data only
			WhoAreYouResponse identity = client.get("/api/discovery/whoareyou?pc=yes", null,
					WhoAreYouResponse.class);

			ListPrintersResponse printerList = client.listPrinters(target.pin());
			if (printerList == null)
			{
				// client.listPrinters already logged the response code (401 or other error)
				return printers;
			}
			if (printerList.getPrinterIDs() == null)
			{
				LOGGER.debug("Empty printer list from Root at {}", ip);
				return printers;
			}

			List<String> ids = printerList.getPrinterIDs();
			List<String> colours = (identity != null) ? identity.getPrinterColours() : null;

			for (int i = 0; i < ids.size(); i++)
			{
				String printerID = ids.get(i);
				String colour = toPlainHex((colours != null && i < colours.size()) ? colours.get(i) : "");
				String serverVersion = (identity != null && identity.getServerVersion() != null)
						? identity.getServerVersion() : "";
				String serverName = (identity != null && identity.getName() != null)
						? identity.getName() : "";
				printers.add(parseNetworkPrinter(ip, printerID, serverVersion, serverName, colour));
			}
		}
		catch (IOException ex)
		{
			LOGGER.warn("Failed to query Root server at {}: {}", ip, ex.getMessage());
		}

		return printers;
	}

	/**
	 * Parses a Root printer ID string into a {@link DiscoveredPrinter}.
	 *
	 * <p>The Root {@code listPrinters} ID (server-side: {@code PrinterRegistry.generate16DigitID()})
	 * is an opaque per-session connection handle — a random hex string with no encoded hardware
	 * information. It is preserved verbatim in {@link DiscoveredPrinter#getPrinterID()} for use
	 * as the Root API path segment, and also used as the discovery-time serial number (for
	 * identity dedup — see {@link org.rbxslicer.printer.manager.PrinterManager#identityFor}).
	 * Model and edition are unknown at discovery time and left blank; {@code PrinterManager}
	 * fills them in post-connect by querying {@code READ_PRINTER_ID} over the live connection,
	 * the same way {@link org.rbxslicer.printer.direct.UsbPrinterScanTask} learns a USB
	 * printer's model.
	 */
	/**
	 * Converts a JavaFX {@code Color.toString()} colour ({@code "0xRRGGBBAA"}, as sent in
	 * {@link WhoAreYouResponse#getPrinterColours()}) to a plain RRGGBB hex string, matching
	 * {@link DiscoveredPrinter#getColourHex()}'s documented format. Returns the input unchanged
	 * if it isn't in the expected {@code "0x"}-prefixed form.
	 */
	private static String toPlainHex(String javafxColour)
	{
		if (javafxColour != null && javafxColour.startsWith("0x") && javafxColour.length() >= 8)
			return javafxColour.substring(2, 8).toUpperCase();
		return javafxColour != null ? javafxColour : "";
	}

	static DiscoveredPrinter parseNetworkPrinter(
			String serverIp, String printerID, String serverVersion,
			String serverName, String colourHex)
	{
		return new DiscoveredPrinter(
				"NETWORK",
				"",
				serverIp,
				"",
				"",
				printerID,
				serverVersion != null ? serverVersion : "",
				serverName != null ? serverName : "",
				colourHex != null ? colourHex : "",
				printerID);
	}
}
