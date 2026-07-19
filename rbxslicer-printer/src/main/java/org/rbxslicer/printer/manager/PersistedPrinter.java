package org.rbxslicer.printer.manager;

import org.rbxslicer.printer.DiscoveredPrinter;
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
			@JsonProperty("virtualReel1Id") String virtualReel1Id)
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
	}

	static PersistedPrinter forUsb(DiscoveredPrinter discovered)
	{
		return new PersistedPrinter(ConnectionType.USB, discovered, null,
				null, null, null, null, null, null, null);
	}

	static PersistedPrinter forNetwork(DiscoveredPrinter discovered, String owningServerIdentity)
	{
		return new PersistedPrinter(ConnectionType.NETWORK, discovered, owningServerIdentity,
				null, null, null, null, null, null, null);
	}

	static PersistedPrinter forVirtual(VirtualPrinterConfig config)
	{
		return new PersistedPrinter(ConnectionType.VIRTUAL, null, null,
				config.getModel(), config.getSerialNumber(), config.getFriendlyName(), config.getColourHex(),
				config.getHead() == null ? null : config.getHead().getId(),
				config.getReel0() == null ? null : config.getReel0().getId(),
				config.getReel1() == null ? null : config.getReel1().getId());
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
}
