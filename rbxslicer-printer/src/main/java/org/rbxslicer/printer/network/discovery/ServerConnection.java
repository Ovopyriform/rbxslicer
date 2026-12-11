package org.rbxslicer.printer.network.discovery;

import java.io.IOException;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Logical connection to a Robox Root print server.
 *
 * <p>HTTP is stateless — no socket is held open. The "session" is logical:
 * {@link #open()} validates the PIN by calling the authenticated {@code listPrinters} endpoint;
 * {@link #isAlive()} does an unauthenticated {@code whoareyou} probe.
 *
 * <p>HTTP transport is delegated to {@link RootHttpClient}.
 *
 * <p><b>Threading:</b> {@code open()} and {@code isAlive()} perform blocking HTTP I/O —
 * run them on a worker thread, never the JavaFX Application Thread.
 */
class ServerConnection
{
	private static final Logger LOGGER = LogManager.getLogger();

	/**
	 * How long to wait for a snapshot. The Root's own {@code takeSnapshot.sh} timeout is 15 s, so
	 * this leaves it room to fail on its own terms and answer 500 rather than be cut off here.
	 */
	private static final int SNAPSHOT_READ_TIMEOUT_MS = 20_000;

	private final String serverAddress;
	private final String pin;
	private final RootHttpClient client;
	private final ObjectMapper mapper;

	ServerConnection(String serverAddress, String pin, ObjectMapper mapper)
	{
		this.serverAddress = serverAddress;
		this.pin = pin;
		this.mapper = mapper;
		this.client = new RootHttpClient(serverAddress, mapper);
	}

	/** Test seam: as above but on a chosen HTTP port, so a test can point it at a stub server. */
	ServerConnection(String serverAddress, int port, String pin, ObjectMapper mapper)
	{
		this.serverAddress = serverAddress;
		this.pin = pin;
		this.mapper = mapper;
		this.client = new RootHttpClient(() -> serverAddress, port, mapper);
	}

	/**
	 * Validates the PIN by calling the authenticated {@code listPrinters} endpoint.
	 *
	 * <ul>
	 *   <li>{@code 200} → connected.</li>
	 *   <li>{@code 401} → {@link ServerConnectionException} (wrong PIN).</li>
	 *   <li>I/O error → {@link ServerConnectionException} (unreachable).</li>
	 * </ul>
	 *
	 * @throws ServerConnectionException on auth failure or network error
	 */
	void open() throws ServerConnectionException
	{
		LOGGER.info("Opening Root connection to {} (validating PIN)", serverAddress);
		try
		{
			int code = client.getCode("/api/discovery/listPrinters", RootBasicAuth.header(pin));
			if (code == 200)
			{
				LOGGER.info("Root connection established to {}", serverAddress);
				return;
			}
			if (code == 401)
				throw new ServerConnectionException("Root at " + serverAddress + " rejected PIN (401)", true);
			throw new ServerConnectionException("Root at " + serverAddress + " returned HTTP " + code);
		}
		catch (IOException ex)
		{
			throw new ServerConnectionException(
					"Root at " + serverAddress + " unreachable: " + ex.getMessage(), ex);
		}
	}

	/**
	 * Lists the cameras attached to the Root, via the authenticated {@code listCameras} endpoint.
	 * Best-effort: a Root without the camera endpoint, a non-200 or an I/O error all give an empty
	 * list, since a camera is an extra that must never stop the Root connecting.
	 *
	 * @return the cameras, never {@code null}
	 */
	List<CameraInfo> listCameras()
	{
		try
		{
			ListCamerasResponse response = client.listCameras(pin);
			return response != null ? response.getCameras() : List.of();
		}
		catch (IOException ex)
		{
			LOGGER.debug("listCameras failed for {}: {}", serverAddress, ex.getMessage());
			return List.of();
		}
	}

	/**
	 * Takes one snapshot from a camera on this Root: {@code POST /api/cameraControl/{n}/snapshot}
	 * with a {@code CameraSettings} body. Only the capture size is set on the profile (no
	 * light/move options — the Root's snapshot script ignores them), but {@code controlSettings}
	 * is sent as an empty map because the Root iterates it without a null check.
	 *
	 * <p>Blocking — run on a worker thread.
	 *
	 * @return the JPEG bytes
	 * @throws IOException if the Root is unreachable or refuses (wrong PIN, camera gone, the
	 *         snapshot script failed — the Root answers a bare 500 for all of them)
	 */
	byte[] takeSnapshot(CameraInfo camera, int width, int height) throws IOException
	{
		ObjectNode profile = mapper.createObjectNode();
		profile.put("profileName", "");
		profile.put("captureWidth", width);
		profile.put("captureHeight", height);
		profile.put("headLightOff", false);
		profile.put("ambientLightOff", false);
		profile.put("moveBeforeCapture", false);
		profile.put("moveToX", 0);
		profile.put("moveToY", 0);
		profile.put("cameraName", "");
		profile.putObject("controlSettings");

		ObjectNode body = mapper.createObjectNode();
		body.set("profile", profile);
		body.set("camera", mapper.valueToTree(camera));

		byte[] image = client.postForBytes(
				"/api/cameraControl/" + camera.getCameraNumber() + "/snapshot",
				RootBasicAuth.header(pin), mapper.writeValueAsString(body), SNAPSHOT_READ_TIMEOUT_MS);
		if (image == null || image.length == 0)
			throw new IOException("Root at " + serverAddress + " returned no snapshot for camera "
					+ camera.getCameraNumber());
		return image;
	}

	/** No-op — HTTP is stateless; no socket is held. */
	void close()
	{
		LOGGER.debug("Root connection closed for {} (no-op - HTTP is stateless)", serverAddress);
	}

	/**
	 * Returns {@code true} if the Root server responds to an unauthenticated {@code whoareyou}
	 * probe. No PIN required.
	 *
	 * @return {@code true} if responding, {@code false} on any failure
	 */
	boolean isAlive()
	{
		return client.whoAreYou() != null;
	}
}
