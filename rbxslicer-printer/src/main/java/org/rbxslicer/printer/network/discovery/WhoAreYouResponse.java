package org.rbxslicer.printer.network.discovery;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Jackson POJO for the Robox Root {@code /api/discovery/whoareyou} HTTP response.
 *
 * <p>Unknown fields are ignored so this stays forward-compatible with newer Root firmware
 * that may add extra fields. Ported from
 * {@code celtech.roboxbase.comms.remote.clear.WhoAreYouResponse}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WhoAreYouResponse
{
	private String name;
	private String serverVersion;
	private String serverIP;
	private List<String> printerColours;
	private String rootUUID;
	private String upgradeStatus;

	// Jackson no-arg constructor
	public WhoAreYouResponse() {}

	public WhoAreYouResponse(
			@JsonProperty("name") String name,
			@JsonProperty("serverVersion") String serverVersion,
			@JsonProperty("serverIP") String serverIP,
			@JsonProperty("printerColours") List<String> printerColours,
			@JsonProperty("rootUUID") String rootUUID,
			@JsonProperty("upgradeStatus") String upgradeStatus)
	{
		this.name = name;
		this.serverVersion = serverVersion;
		this.serverIP = serverIP;
		this.printerColours = printerColours;
		this.rootUUID = rootUUID;
		this.upgradeStatus = upgradeStatus;
	}

	@JsonProperty
	public String getName() { return name; }

	@JsonProperty
	public String getServerVersion() { return serverVersion; }

	@JsonProperty
	public String getServerIP() { return serverIP; }

	@JsonProperty
	public List<String> getPrinterColours() { return printerColours; }

	@JsonProperty
	public String getRootUUID() { return rootUUID; }

	@JsonProperty
	public String getUpgradeStatus() { return upgradeStatus; }
}
