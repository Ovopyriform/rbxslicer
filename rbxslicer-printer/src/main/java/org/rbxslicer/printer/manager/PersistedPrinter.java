package org.rbxslicer.printer.manager;

import org.rbxslicer.printer.DiscoveredPrinter;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.printer.virtual.VirtualPrinterConfig;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Serializable snapshot of a {@link RegisteredPrinter} for {@link RegisteredPrinterStore}.
 *
 * <p>Deliberately does not carry {@link org.rbxslicer.printer.ConnectionStatus} — every printer is
 * restored {@link org.rbxslicer.printer.ConnectionStatus#DISCONNECTED} and re-identified by the
 * usual USB monitor / heartbeat / Root-reconnect machinery; see {@link PrinterManager#restore}.
 *
 * <p>Discriminated by {@link #getType()}: USB and NETWORK populate {@link #getDiscovered()} (and
 * NETWORK additionally {@link #getOwningServerIdentity()}); VIRTUAL populates the {@code virtual*}
 * fields instead — a {@link VirtualPrinterConfig} is not itself a Jackson DTO, so its contents are
 * flattened here, with head/reel materials stored by id and re-resolved against the library on
 * restore (see {@link PrinterManager#restore}).
 *
 * <p>USB and NETWORK entries additionally carry the printer's last-known loaded head and reels
 * (the {@code loaded*} fields), so a printer that is offline after a restart still shows — and can
 * slice for — what was last seen on it. The head is stored as its type code and unique id only and
 * re-resolved against the print head library on restore; VIRTUAL entries leave these {@code null}
 * (their head/reels are already in the {@code virtual*} fields and the printer reconnects at once).
 */
public final class PersistedPrinter
{
	private final ConnectionType type;

	private final DiscoveredPrinter discovered;

	private final String owningServerIdentity;

	private final String virtualModel;
	private final String virtualSerialNumber;
	private final String virtualFriendlyName;
	private final String virtualColourHex;
	private final String virtualHeadId;
	private final String virtualReel0Id;
	private final String virtualReel1Id;

	private final String loadedHeadTypeCode;
	private final String loadedHeadUniqueId;
	private final ReelState loadedReel0;
	private final ReelState loadedReel1;

	@JsonCreator
	public PersistedPrinter(
			@JsonProperty("type") ConnectionType type,
			@JsonProperty("discovered") DiscoveredPrinter discovered,
			@JsonProperty("owningServerIdentity") String owningServerIdentity,
			@JsonProperty("virtualModel") String virtualModel,
			@JsonProperty("virtualSerialNumber") String virtualSerialNumber,
			@JsonProperty("virtualFriendlyName") String virtualFriendlyName,
			@JsonProperty("virtualColourHex") String virtualColourHex,
			@JsonProperty("virtualHeadId") String virtualHeadId,
			@JsonProperty("virtualReel0Id") String virtualReel0Id,
			@JsonProperty("virtualReel1Id") String virtualReel1Id,
			@JsonProperty("loadedHeadTypeCode") String loadedHeadTypeCode,
			@JsonProperty("loadedHeadUniqueId") String loadedHeadUniqueId,
			@JsonProperty("loadedReel0") ReelState loadedReel0,
			@JsonProperty("loadedReel1") ReelState loadedReel1)
	{
		this.type = type;
		this.discovered = discovered;
		this.owningServerIdentity = owningServerIdentity;
		this.virtualModel = virtualModel;
		this.virtualSerialNumber = virtualSerialNumber;
		this.virtualFriendlyName = virtualFriendlyName;
		this.virtualColourHex = virtualColourHex;
		this.virtualHeadId = virtualHeadId;
		this.virtualReel0Id = virtualReel0Id;
		this.virtualReel1Id = virtualReel1Id;
		this.loadedHeadTypeCode = loadedHeadTypeCode;
		this.loadedHeadUniqueId = loadedHeadUniqueId;
		this.loadedReel0 = loadedReel0;
		this.loadedReel1 = loadedReel1;
	}

	static PersistedPrinter forUsb(DiscoveredPrinter discovered)
	{
		return forUsb(discovered, PrinterState.UNKNOWN);
	}

	static PersistedPrinter forNetwork(DiscoveredPrinter discovered, String owningServerIdentity)
	{
		return forNetwork(discovered, owningServerIdentity, PrinterState.UNKNOWN);
	}

	static PersistedPrinter forUsb(DiscoveredPrinter discovered, PrinterState state)
	{
		return new PersistedPrinter(ConnectionType.USB, discovered, null,
				null, null, null, null, null, null, null,
				headTypeCode(state), headUniqueId(state), state.getReel0(), state.getReel1());
	}

	static PersistedPrinter forNetwork(DiscoveredPrinter discovered, String owningServerIdentity,
			PrinterState state)
	{
		return new PersistedPrinter(ConnectionType.NETWORK, discovered, owningServerIdentity,
				null, null, null, null, null, null, null,
				headTypeCode(state), headUniqueId(state), state.getReel0(), state.getReel1());
	}

	private static String headTypeCode(PrinterState state)
	{
		return state.getHead().getTypeCode();
	}

	private static String headUniqueId(PrinterState state)
	{
		return state.getHead().getUniqueId();
	}

	static PersistedPrinter forVirtual(VirtualPrinterConfig config)
	{
		return new PersistedPrinter(ConnectionType.VIRTUAL, null, null,
				config.getModel(), config.getSerialNumber(), config.getFriendlyName(), config.getColourHex(),
				config.getHead() == null ? null : config.getHead().getId(),
				config.getReel0() == null ? null : config.getReel0().getId(),
				config.getReel1() == null ? null : config.getReel1().getId(),
				null, null, null, null);
	}

	public ConnectionType getType() { return type; }
	public DiscoveredPrinter getDiscovered() { return discovered; }
	public String getOwningServerIdentity() { return owningServerIdentity; }
	public String getVirtualModel() { return virtualModel; }
	public String getVirtualSerialNumber() { return virtualSerialNumber; }
	public String getVirtualFriendlyName() { return virtualFriendlyName; }
	public String getVirtualColourHex() { return virtualColourHex; }
	public String getVirtualHeadId() { return virtualHeadId; }
	public String getVirtualReel0Id() { return virtualReel0Id; }
	public String getVirtualReel1Id() { return virtualReel1Id; }

	/** Last-known head type code, or {@code null}/empty if none was loaded or none was recorded. */
	public String getLoadedHeadTypeCode() { return loadedHeadTypeCode; }
	public String getLoadedHeadUniqueId() { return loadedHeadUniqueId; }
	/** Last-known reel 0, or {@code null} if none was recorded (older entries, VIRTUAL). */
	public ReelState getLoadedReel0() { return loadedReel0; }
	public ReelState getLoadedReel1() { return loadedReel1; }
}
