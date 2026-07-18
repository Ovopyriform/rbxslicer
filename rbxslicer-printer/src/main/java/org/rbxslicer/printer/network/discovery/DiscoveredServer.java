package org.rbxslicer.printer.network.discovery;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable value object describing a Robox Root print server found by unauthenticated discovery.
 *
 * <p>Built from the UDP {@code "IAmHere"} broadcast response + the open
 * {@code /api/discovery/whoareyou} HTTP endpoint. No PIN is required to produce this object.
 */
public final class DiscoveredServer
{
	/** IP address of the Root server. */
	private final String serverAddress;

	/** Friendly name set on the Root, e.g. {@code "Root Server"}. */
	private final String name;

	/** Root firmware / software version string. */
	private final String serverVersion;

	/** UUID of the Root server (from {@code ?rid=yes}), or empty string if not provided. */
	private final String rootUUID;

	/** Number of printers currently attached to this Root (from {@code printerColours} count). */
	private final int printerCount;

	/** Upgrade status string, or empty string if not upgrading. */
	private final String upgradeStatus;

	@JsonCreator
	public DiscoveredServer(
			@JsonProperty("serverAddress") String serverAddress,
			@JsonProperty("name") String name,
			@JsonProperty("serverVersion") String serverVersion,
			@JsonProperty("rootUUID") String rootUUID,
			@JsonProperty("printerCount") int printerCount,
			@JsonProperty("upgradeStatus") String upgradeStatus)
	{
		this.serverAddress = serverAddress;
		this.name = name;
		this.serverVersion = serverVersion;
		this.rootUUID = rootUUID;
		this.printerCount = printerCount;
		this.upgradeStatus = upgradeStatus;
	}

	public String getServerAddress() { return serverAddress; }
	public String getName() { return name; }
	public String getServerVersion() { return serverVersion; }
	public String getRootUUID() { return rootUUID; }
	public int getPrinterCount() { return printerCount; }
	public String getUpgradeStatus() { return upgradeStatus; }

	@Override
	public String toString()
	{
		return "DiscoveredRoot{address=" + serverAddress + ", name=" + name
				+ ", version=" + serverVersion + ", printers=" + printerCount + "}";
	}
}
