package org.rbxslicer.browser;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;

import org.cef.callback.CefCallback;
import org.cef.callback.CefResourceReadCallback;
import org.cef.callback.CefResourceSkipCallback;
import org.cef.handler.CefResourceHandlerAdapter;
import org.cef.misc.BoolRef;
import org.cef.misc.IntRef;
import org.cef.misc.LongRef;
import org.cef.misc.StringRef;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;

/**
 * Serves {@code app://printer-camera/<printer identity>} — the latest snapshot {@link CameraFeed}
 * took for that printer's Root camera, as a JPEG, for the Monitor's Camera tab. A further
 * {@code app://} host (Rule J-4): the picture is hundreds of KB, which base64-encoded through the
 * JSON bridge would triple in size and buffer on both sides.
 *
 * <p>The identity is URL-encoded in the path (it can hold characters a path can't). The query
 * string ({@code ?rev=<n>}) only makes each new frame a new URL, so the renderer fetches it
 * rather than reusing the last; it is ignored here, and every response is also
 * {@code Cache-Control: no-store}, like {@link ModelThumbnailResourceHandler}'s replaceable
 * thumbnails. A printer with no frame (feed stopped, nothing taken yet) is a 404.
 *
 * <p>Unlike the mesh handlers there is no executor hop: the frame is already in memory, so
 * {@link #open} just looks it up.
 */
class PrinterCameraResourceHandler extends CefResourceHandlerAdapter
{
	static final String HOST = "printer-camera";

	/** See {@link ModelMeshResourceHandler#ALLOWED_ORIGIN}'s javadoc — same cross-host CORS need. */
	private static final String ALLOWED_ORIGIN = "app://ui";

	private final Function<String, byte[]> frames;
	private final String requestUrl;

	private volatile byte[] data;
	private volatile int dataOffset;
	private volatile boolean exists;

	/**
	 * @param frames     the latest JPEG for a printer identity, or {@code null}
	 *                   ({@code MonitorCoordinator#cameraFrame})
	 * @param requestUrl the full {@code app://printer-camera/...} URL
	 */
	PrinterCameraResourceHandler(Function<String, byte[]> frames, String requestUrl)
	{
		this.frames = frames;
		this.requestUrl = requestUrl;
	}

	/** The URL (without the cache-busting query) a printer's snapshot is served from. */
	static String url(String printerIdentity)
	{
		return "app://" + HOST + "/" + URLEncoder.encode(printerIdentity, StandardCharsets.UTF_8);
	}

	@Override
	public boolean open(CefRequest request, BoolRef handleRequest, CefCallback callback)
	{
		handleRequest.set(true);
		String identity = parse(requestUrl);
		data = identity != null ? frames.apply(identity) : null;
		exists = data != null;
		dataOffset = 0;
		callback.Continue();
		return true;
	}

	/**
	 * The printer identity a request URL names, or {@code null} unless the path is exactly
	 * {@code /<encoded identity>}. Package-visible so a test can call it without a real CEF request.
	 */
	static String parse(String requestUrl)
	{
		String raw = URI.create(requestUrl).getRawPath();
		if (raw == null)
			return null;
		String[] parts = raw.split("/", -1); // "", identity
		if (parts.length != 2 || parts[1].isEmpty())
			return null;
		return URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
	}

	@Override
	public void getResponseHeaders(CefResponse response, IntRef responseLength, StringRef redirectUrl)
	{
		response.setHeaderByName("Access-Control-Allow-Origin", ALLOWED_ORIGIN, true);
		response.setHeaderByName("Cache-Control", "no-store", true);
		if (!exists)
		{
			response.setStatus(404);
			response.setStatusText("Not Found");
			response.setMimeType("text/plain");
			responseLength.set(0);
			return;
		}
		response.setStatus(200);
		response.setStatusText("OK");
		// Bare media type — a "; charset=…" suffix makes JCEF silently drop the response (Rule J-10).
		response.setMimeType("image/jpeg");
		responseLength.set(data.length);
	}

	@Override
	public boolean read(byte[] dataOut, int bytesToRead, IntRef bytesRead, CefResourceReadCallback callback)
	{
		if (data == null || dataOffset >= data.length)
		{
			bytesRead.set(0);
			return false;
		}
		int toRead = Math.min(bytesToRead, data.length - dataOffset);
		System.arraycopy(data, dataOffset, dataOut, 0, toRead);
		dataOffset += toRead;
		bytesRead.set(toRead);
		return true;
	}

	@Override
	public boolean skip(long bytesToSkip, LongRef bytesSkipped, CefResourceSkipCallback callback)
	{
		if (data == null)
		{
			bytesSkipped.set(0);
			return false;
		}
		long toSkip = Math.min(bytesToSkip, data.length - dataOffset);
		dataOffset += (int) toSkip;
		bytesSkipped.set(toSkip);
		return true;
	}

	@Override
	public void cancel()
	{
		data = null;
	}
}
