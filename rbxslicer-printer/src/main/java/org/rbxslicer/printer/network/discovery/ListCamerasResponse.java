package org.rbxslicer.printer.network.discovery;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Jackson POJO for the Robox Root {@code /api/discovery/listCameras} HTTP response. Ported from
 * {@code celtech.roboxbase.comms.remote.clear.ListCamerasResponse}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public final class ListCamerasResponse
{
	private final List<CameraInfo> cameras;

	@JsonCreator
	public ListCamerasResponse(@JsonProperty("cameras") List<CameraInfo> cameras)
	{
		this.cameras = cameras != null ? List.copyOf(cameras) : List.of();
	}

	@JsonProperty
	public List<CameraInfo> getCameras() { return cameras; }
}
