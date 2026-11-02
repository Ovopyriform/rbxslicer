package org.rbxslicer.printer.network.discovery;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A camera attached to a Root server, as listed by {@code /api/discovery/listCameras} and echoed
 * back to {@code /api/cameraControl/{cameraNumber}/snapshot}. Ported from
 * {@code org.openautomaker.base.camera.CameraInfo}; the Root needs {@link #getUdevName()} to find
 * the device and {@link #getCameraNumber()} to match the request path, the other two are carried
 * through unchanged.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public final class CameraInfo
{
	private final String udevName;
	private final String cameraName;
	private final int cameraNumber;
	private final String serverIP;

	@JsonCreator
	public CameraInfo(
			@JsonProperty("udevName") String udevName,
			@JsonProperty("cameraName") String cameraName,
			@JsonProperty("cameraNumber") int cameraNumber,
			@JsonProperty("serverIP") String serverIP)
	{
		this.udevName = udevName != null ? udevName : "";
		this.cameraName = cameraName != null ? cameraName : "";
		this.cameraNumber = cameraNumber;
		this.serverIP = serverIP != null ? serverIP : "";
	}

	@JsonProperty
	public String getUdevName() { return udevName; }

	@JsonProperty
	public String getCameraName() { return cameraName; }

	@JsonProperty
	public int getCameraNumber() { return cameraNumber; }

	@JsonProperty
	public String getServerIP() { return serverIP; }
}
