package org.rbxslicer.printer;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable value object describing a confirmed Robox printer, discovered either
 * via direct USB-CDC serial or via a Robox Root network print server.
 *
 * <p>JSON-serialized via {@code toJson()} on either service, intended for the CEF bridge.
 * No JS consumer is wired up yet — field names are not a settled contract, so don't treat
 * them as frozen; update freely as the bridge design solidifies.
 */
public final class DiscoveredPrinter
{
	/** How the printer was found. {@code "USB"} or {@code "NETWORK"}. */
	private final String connectionType;

	/**
	 * System port path for USB printers, e.g. {@code /dev/ttyACM0} or {@code COM3}.
	 * Empty string for network printers.
	 */
	private final String portPath;

	/**
	 * IP address of the Robox Root server for network printers, e.g. {@code "192.168.1.5"}.
	 * Empty string for USB printers.
	 */
	private final String serverAddress;

	/** Printer model code, e.g. {@code "RBX01"}. */
	private final String model;

	/** Edition code, e.g. {@code "sm"}. */
	private final String edition;

	/** Serial number, e.g. {@code "0001"}. */
	private final String serialNumber;

	/** Firmware revision string, e.g. {@code "D768"}. For network printers, the Root server version. */
	private final String firmwareVersion;

	/** Decoded friendly name set by the user, e.g. {@code "My Robox"}. For network printers, the Root server name. */
	private final String friendlyName;

	/** RRGGBB hex string of the printer display colour, e.g. {@code "FF8800"}. */
	private final String colourHex;

	/**
	 * Full printer ID string from the Root {@code listPrinters} endpoint, e.g.
	 * {@code "RBX01-sm-1426-RBX-0001-C"}. Used as the path segment for per-printer
	 * Root API calls ({@code /api/{printerID}/printerControl/connect}).
	 * Empty string for USB printers.
	 */
	private final String printerID;

	/**
	 * The printer's globally-unique identity — {@link org.rbxslicer.printer.protocol.packet.rx.PrinterIDResponse#getUniqueId()}'s
	 * composite of model/edition/manufacture week+year/PO number/serial number/check byte, e.g.
	 * {@code "RBX01-sm-1426-RBX-0001-C"}. Unlike {@link #getSerialNumber()} alone, this doesn't
	 * collide between two printers from different manufacturing runs sharing a serial counter.
	 * Empty string until a {@code READ_PRINTER_ID} round trip has actually happened — known
	 * immediately for USB (the handshake runs before discovery reports the printer at all), only
	 * after connect for NETWORK (see {@code PrinterManager#readNetworkPrinterIdAsync}). Not to be
	 * confused with {@link #printerID}, which is a Root connection handle, not a hardware fact.
	 */
	private final String uniqueId;

	/**
	 * Convenience constructor for USB printers discovered without a full ID handshake yet, or for
	 * VIRTUAL printers — delegates with {@code printerID}/{@code uniqueId} both defaulted to
	 * {@code ""}.
	 */
	public DiscoveredPrinter(
			String connectionType,
			String portPath,
			String serverAddress,
			String model,
			String edition,
			String serialNumber,
			String firmwareVersion,
			String friendlyName,
			String colourHex)
	{
		this(connectionType, portPath, serverAddress, model, edition, serialNumber,
				firmwareVersion, friendlyName, colourHex, "", "");
	}

	/**
	 * Convenience constructor for a printer whose Root connection handle is known but whose
	 * hardware identity isn't yet — delegates with {@code uniqueId} defaulted to {@code ""}.
	 */
	public DiscoveredPrinter(
			String connectionType,
			String portPath,
			String serverAddress,
			String model,
			String edition,
			String serialNumber,
			String firmwareVersion,
			String friendlyName,
			String colourHex,
			String printerID)
	{
		this(connectionType, portPath, serverAddress, model, edition, serialNumber,
				firmwareVersion, friendlyName, colourHex, printerID, "");
	}

	@JsonCreator
	public DiscoveredPrinter(
			@JsonProperty("connectionType") String connectionType,
			@JsonProperty("portPath") String portPath,
			@JsonProperty("serverAddress") String serverAddress,
			@JsonProperty("model") String model,
			@JsonProperty("edition") String edition,
			@JsonProperty("serialNumber") String serialNumber,
			@JsonProperty("firmwareVersion") String firmwareVersion,
			@JsonProperty("friendlyName") String friendlyName,
			@JsonProperty("colourHex") String colourHex,
			@JsonProperty("printerID") String printerID,
			@JsonProperty("uniqueId") String uniqueId)
	{
		this.connectionType = connectionType;
		this.portPath = portPath;
		this.serverAddress = serverAddress;
		this.model = model;
		this.edition = edition;
		this.serialNumber = serialNumber;
		this.firmwareVersion = firmwareVersion;
		this.friendlyName = friendlyName;
		this.colourHex = ColourHex.normalise(colourHex);
		this.printerID = printerID != null ? printerID : "";
		this.uniqueId = uniqueId != null ? uniqueId : "";
	}

	public String getConnectionType() { return connectionType; }
	public String getPortPath() { return portPath; }
	public String getServerAddress() { return serverAddress; }
	public String getModel() { return model; }
	public String getEdition() { return edition; }
	public String getSerialNumber() { return serialNumber; }
	public String getFirmwareVersion() { return firmwareVersion; }
	public String getFriendlyName() { return friendlyName; }
	public String getColourHex() { return colourHex; }

	/**
	 * Full printer ID from the Root {@code listPrinters} endpoint, e.g.
	 * {@code "RBX01-sm-1426-RBX-0001-C"}. Empty string for USB printers.
	 */
	public String getPrinterID() { return printerID; }

	/**
	 * The printer's globally-unique identity, or {@code ""} if not yet known — see the field's own
	 * Javadoc. Not to be confused with {@link #getPrinterID()}, a Root connection handle.
	 */
	public String getUniqueId() { return uniqueId; }

	@Override
	public String toString()
	{
		return "DiscoveredPrinter{"
				+ "connectionType='" + connectionType + '\''
				+ ", portPath='" + portPath + '\''
				+ ", serverAddress='" + serverAddress + '\''
				+ ", model='" + model + '\''
				+ ", edition='" + edition + '\''
				+ ", serialNumber='" + serialNumber + '\''
				+ ", firmwareVersion='" + firmwareVersion + '\''
				+ ", friendlyName='" + friendlyName + '\''
				+ ", colourHex='" + colourHex + '\''
				+ ", printerID='" + printerID + '\''
				+ ", uniqueId='" + uniqueId + '\''
				+ '}';
	}
}
