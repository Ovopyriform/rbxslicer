package org.rbxslicer.printer.network.discovery;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Shared HTTP transport for the Robox Root REST API.
 *
 * <p>Encapsulates the repeated boilerplate — base URL construction, connect/read timeouts,
 * {@link HttpURLConnection} lifecycle, optional Basic-auth header, and Jackson
 * deserialisation — that was previously copy-pasted across
 * {@link ServerConnection}, {@link org.rbxslicer.printer.network.NetworkPrinterConnection},
 * and {@link org.rbxslicer.printer.network.NetworkPrinterScanTask}.
 *
 * <h3>DHCP resilience</h3>
 * The address is resolved via a {@link Supplier} on every call. If the Root server moves to a
 * new IP address (DHCP lease change), any live {@link org.rbxslicer.printer.network.NetworkPrinterConnection}
 * that holds a supplier backed by its {@link RegisteredServer} will automatically target the
 * new address — no rebuild required.
 *
 * <h3>Threading</h3>
 * All public methods perform blocking HTTP I/O — call them on a worker thread, never the
 * JavaFX Application Thread.
 */
public class RootHttpClient
{
	private static final Logger LOGGER = LogManager.getLogger();

	private static final int HTTP_CONNECT_TIMEOUT_MS = 5000;
	private static final int HTTP_READ_TIMEOUT_MS = 5000;

	private final Supplier<String> addressSupplier;
	private final int port;
	private final ObjectMapper mapper;

	/**
	 * Convenience constructor for a fixed server address.
	 *
	 * @param address fixed IP address of the Root server, e.g. {@code "192.168.1.5"}
	 * @param mapper  Jackson mapper — injected for testability
	 */
	public RootHttpClient(String address, ObjectMapper mapper)
	{
		this(() -> address, mapper);
	}

	/**
	 * Primary constructor — resolves the server address on each call for DHCP resilience.
	 *
	 * @param addressSupplier returns the current IP address of the Root server; called per request
	 * @param mapper          Jackson mapper — injected for testability
	 */
	public RootHttpClient(Supplier<String> addressSupplier, ObjectMapper mapper)
	{
		this(addressSupplier, ServerProtocol.HTTP_PORT, mapper);
	}

	/**
	 * As {@link #RootHttpClient(Supplier, ObjectMapper)}, for a Root serving its API on a port
	 * other than {@link ServerProtocol#HTTP_PORT} — chiefly so a test can stand up a stub Root on
	 * a free port.
	 *
	 * @param addressSupplier returns the current IP address of the Root server; called per request
	 * @param port            the TCP port of the Root's HTTP API
	 * @param mapper          Jackson mapper — injected for testability
	 */
	public RootHttpClient(Supplier<String> addressSupplier, int port, ObjectMapper mapper)
	{
		this.addressSupplier = addressSupplier;
		this.port = port;
		this.mapper = mapper;
	}

	// -------------------------------------------------------------------------
	// API — raw HTTP
	// -------------------------------------------------------------------------

	/**
	 * HTTP GET; returns only the status code.
	 *
	 * @param path       path and optional query string, e.g. {@code "/api/discovery/listPrinters"}
	 * @param authHeader value for the {@code Authorization} header, or {@code null} for open endpoints
	 * @return HTTP response code
	 * @throws IOException on network failure
	 */
	public int getCode(String path, String authHeader) throws IOException
	{
		return execute("GET", baseUrl() + path, authHeader, false);
	}

	/**
	 * HTTP GET; deserialises the 200 response body. Returns {@code null} on non-200.
	 * Logs a warning on 401, debug for other non-200 codes.
	 *
	 * @param path       path and optional query string
	 * @param authHeader value for the {@code Authorization} header, or {@code null}
	 * @param type       Jackson target class
	 * @throws IOException on network failure
	 */
	public <T> T get(String path, String authHeader, Class<T> type) throws IOException
	{
		String urlString = baseUrl() + path;
		URL url = URI.create(urlString).toURL();
		HttpURLConnection con = (HttpURLConnection) url.openConnection();
		try
		{
			con.setRequestMethod("GET");
			con.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
			con.setReadTimeout(HTTP_READ_TIMEOUT_MS);
			if (authHeader != null)
				con.setRequestProperty("Authorization", authHeader);

			int code = con.getResponseCode();
			if (code == 200)
				return mapper.readValue(con.getInputStream(), type);

			if (code == 401)
				LOGGER.warn("HTTP 401 from {} - wrong PIN", urlString);
			else
				LOGGER.debug("HTTP {} from {}", code, urlString);
			return null;
		}
		finally
		{
			con.disconnect();
		}
	}

	/**
	 * HTTP POST with no body; returns the status code.
	 *
	 * <p>Used for per-printer connect / disconnect endpoints which are idempotent on the server.
	 *
	 * @param path       path, e.g. {@code "/api/RBX01-sm-1426-RBX-0001-C/printerControl/connect"}
	 * @param authHeader value for the {@code Authorization} header, or {@code null}
	 * @return HTTP response code
	 * @throws IOException on network failure
	 */
	public int post(String path, String authHeader) throws IOException
	{
		return execute("POST", baseUrl() + path, authHeader, true);
	}

	/**
	 * HTTP POST with a JSON body; returns the raw 2xx response body as a {@code String}.
	 * Returns {@code null} on non-2xx. Logs a warning on 401, debug for other non-2xx codes.
	 *
	 * <p>Used for the {@code printerControl/writeData} endpoint — the caller is responsible
	 * for deserialising the returned string via its own {@link org.rbxslicer.printer.protocol.json.CommandCodec}.
	 *
	 * @param path       path, e.g. {@code "/api/{printerID}/printerControl/writeData"}
	 * @param authHeader value for the {@code Authorization} header, or {@code null}
	 * @param jsonBody   UTF-8 JSON string to send as the request body
	 * @return the raw response body string, or {@code null} on non-2xx
	 * @throws IOException on network failure
	 */
	public String postForBody(String path, String authHeader, String jsonBody) throws IOException
	{
		return postForBody(path, authHeader, jsonBody, HTTP_READ_TIMEOUT_MS);
	}

	/**
	 * As {@link #postForBody(String, String, String)}, with a caller-chosen read timeout — for
	 * endpoints (e.g. cancelling a print) where Root does real work before it answers.
	 *
	 * @param readTimeoutMs how long to wait for the response, in milliseconds
	 */
	public String postForBody(String path, String authHeader, String jsonBody, int readTimeoutMs) throws IOException
	{
		String urlString = baseUrl() + path;
		URL url = URI.create(urlString).toURL();
		HttpURLConnection con = (HttpURLConnection) url.openConnection();
		try
		{
			con.setRequestMethod("POST");
			con.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
			con.setReadTimeout(readTimeoutMs);
			if (authHeader != null)
				con.setRequestProperty("Authorization", authHeader);
			con.setDoOutput(true);
			byte[] bodyBytes = jsonBody.getBytes(java.nio.charset.StandardCharsets.UTF_8);
			con.setRequestProperty("Content-Type", "application/json");
			con.setFixedLengthStreamingMode(bodyBytes.length);
			con.getOutputStream().write(bodyBytes);

			int code = con.getResponseCode();
			LOGGER.debug("HTTP POST {} -> {}", urlString, code);

			if (code >= 200 && code < 300)
				return new String(con.getInputStream().readAllBytes(),
						java.nio.charset.StandardCharsets.UTF_8);

			if (code == 401)
				LOGGER.warn("HTTP 401 from {} - wrong PIN", urlString);
			else
				LOGGER.debug("HTTP {} from {}", code, urlString);
			return null;
		}
		finally
		{
			con.disconnect();
		}
	}

	/**
	 * HTTP POST with a JSON body; returns the raw 2xx response body as bytes — for endpoints that
	 * answer with binary data (a camera snapshot). Returns {@code null} on non-2xx. Logs a warning
	 * on 401, debug for other non-2xx codes.
	 *
	 * @param path          path, e.g. {@code "/api/cameraControl/0/snapshot"}
	 * @param authHeader    value for the {@code Authorization} header, or {@code null}
	 * @param jsonBody      UTF-8 JSON string to send as the request body
	 * @param readTimeoutMs how long to wait for the response, in milliseconds
	 * @return the response body, or {@code null} on non-2xx
	 * @throws IOException on network failure
	 */
	public byte[] postForBytes(String path, String authHeader, String jsonBody, int readTimeoutMs) throws IOException
	{
		String urlString = baseUrl() + path;
		URL url = URI.create(urlString).toURL();
		HttpURLConnection con = (HttpURLConnection) url.openConnection();
		try
		{
			con.setRequestMethod("POST");
			con.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
			con.setReadTimeout(readTimeoutMs);
			if (authHeader != null)
				con.setRequestProperty("Authorization", authHeader);
			con.setDoOutput(true);
			byte[] bodyBytes = jsonBody.getBytes(java.nio.charset.StandardCharsets.UTF_8);
			con.setRequestProperty("Content-Type", "application/json");
			con.setFixedLengthStreamingMode(bodyBytes.length);
			con.getOutputStream().write(bodyBytes);

			int code = con.getResponseCode();
			LOGGER.debug("HTTP POST {} -> {}", urlString, code);

			if (code >= 200 && code < 300)
				return con.getInputStream().readAllBytes();

			if (code == 401)
				LOGGER.warn("HTTP 401 from {} - wrong PIN", urlString);
			else
				LOGGER.debug("HTTP {} from {}", code, urlString);
			return null;
		}
		finally
		{
			con.disconnect();
		}
	}

	// -------------------------------------------------------------------------
	// API — convenience (Root-protocol endpoints)
	// -------------------------------------------------------------------------

	/**
	 * Calls the unauthenticated {@code /api/discovery/whoareyou} endpoint.
	 *
	 * @return the parsed response, or {@code null} on any failure (network error or non-200)
	 */
	public WhoAreYouResponse whoAreYou()
	{
		try
		{
			return get("/api/discovery/whoareyou", null, WhoAreYouResponse.class);
		}
		catch (IOException ex)
		{
			LOGGER.debug("whoAreYou failed for {}: {}", addressSupplier.get(), ex.getMessage());
			return null;
		}
	}

	/**
	 * Calls the authenticated {@code /api/discovery/listPrinters} endpoint.
	 *
	 * @param pin Root PIN for HTTP Basic auth
	 * @return the parsed response, or {@code null} on auth failure or non-200
	 * @throws IOException on network failure
	 */
	public ListPrintersResponse listPrinters(String pin) throws IOException
	{
		return get("/api/discovery/listPrinters", RootBasicAuth.header(pin), ListPrintersResponse.class);
	}

	/**
	 * Calls the authenticated {@code /api/discovery/listCameras} endpoint.
	 *
	 * @param pin Root PIN for HTTP Basic auth
	 * @return the parsed response, or {@code null} on auth failure or non-200
	 * @throws IOException on network failure
	 */
	public ListCamerasResponse listCameras(String pin) throws IOException
	{
		return get("/api/discovery/listCameras", RootBasicAuth.header(pin), ListCamerasResponse.class);
	}

	// -------------------------------------------------------------------------
	// Internals
	// -------------------------------------------------------------------------

	private String baseUrl()
	{
		return "http://" + addressSupplier.get() + ":" + port;
	}

	/**
	 * Issues an HTTP request and returns the status code. For POST, sets {@code DoOutput=true}
	 * with a zero-length body (the Root connect/disconnect endpoints require a POST with no body).
	 */
	private int execute(String method, String urlString, String authHeader, boolean isPost)
			throws IOException
	{
		URL url = URI.create(urlString).toURL();
		HttpURLConnection con = (HttpURLConnection) url.openConnection();
		try
		{
			con.setRequestMethod(method);
			con.setConnectTimeout(HTTP_CONNECT_TIMEOUT_MS);
			con.setReadTimeout(HTTP_READ_TIMEOUT_MS);
			if (authHeader != null)
				con.setRequestProperty("Authorization", authHeader);
			if (isPost)
			{
				con.setDoOutput(true);
				con.setFixedLengthStreamingMode(0);
			}
			int code = con.getResponseCode();
			LOGGER.debug("HTTP {} {} -> {}", method, urlString, code);
			return code;
		}
		finally
		{
			con.disconnect();
		}
	}
}
