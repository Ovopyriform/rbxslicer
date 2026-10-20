package org.rbxslicer.browser;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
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
 * Serves {@code app://print-job-preview/<printer identity>/extrusions}, {@code /travels} and
 * {@code /timeline} — the toolpath of the slice a printer is printing, packed like
 * {@link SlicePreviewResourceHandler}'s, for the Monitor's live gcode view. The printer identity is
 * URL-encoded in the path (it can hold characters a path can't); the query string ({@code ?rev=<jobId>})
 * only busts the browser's cache between jobs and is ignored. Reads go through
 * {@link PrintJobCoordinator#readPreviewBuffer}; a printer with no job is a 404.
 */
class PrintJobPreviewResourceHandler extends CefResourceHandlerAdapter
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final String ALLOWED_ORIGIN = "app://ui";

	static final String HOST = "print-job-preview";

	private final PrintJobCoordinator printJobCoordinator;
	private final String requestUrl;

	private volatile byte[] data;
	private volatile int dataOffset;
	private volatile boolean exists;

	PrintJobPreviewResourceHandler(PrintJobCoordinator printJobCoordinator, String requestUrl)
	{
		this.printJobCoordinator = printJobCoordinator;
		this.requestUrl = requestUrl;
	}

	/** The URL prefix (ending in {@code /}) a printer's buffers are served from. */
	static String urlPrefix(String printerIdentity)
	{
		return "app://" + HOST + "/" + URLEncoder.encode(printerIdentity, StandardCharsets.UTF_8) + "/";
	}

	@Override
	public boolean open(CefRequest request, BoolRef handleRequest, CefCallback callback)
	{
		handleRequest.set(true);
		try
		{
			data = readBuffer();
			exists = data != null;
		}
		catch (RuntimeException e)
		{
			LOGGER.warn("print-job-preview read failed for {}", requestUrl, e);
			exists = false;
		}
		dataOffset = 0;
		callback.Continue();
		return true;
	}

	/** Package-visible so a test can call it without a real CEF request. */
	byte[] readBuffer()
	{
		String[] path = parse(requestUrl);
		if (path == null)
		{
			LOGGER.warn("print-job-preview: rejected path in {}", requestUrl);
			return null;
		}
		return printJobCoordinator.readPreviewBuffer(path[0], path[1]);
	}

	/**
	 * {@code {printer identity, buffer name}} from a request URL, or {@code null} unless the path is
	 * {@code /<encoded identity>/<extrusions|travels|timeline>}.
	 */
	static String[] parse(String requestUrl)
	{
		String raw = URI.create(requestUrl).getRawPath();
		if (raw == null)
			return null;
		String[] parts = raw.split("/", -1); // "", identity, name
		if (parts.length != 3 || parts[1].isEmpty())
			return null;
		String name = parts[2];
		if (!name.equals(SlicePreviewResourceHandler.EXTRUSIONS) && !name.equals(SlicePreviewResourceHandler.TRAVELS)
				&& !name.equals(SlicePreviewResourceHandler.TIMELINE))
			return null;
		return new String[] { URLDecoder.decode(parts[1], StandardCharsets.UTF_8), name };
	}

	@Override
	public void getResponseHeaders(CefResponse response, IntRef responseLength, StringRef redirectUrl)
	{
		response.setHeaderByName("Access-Control-Allow-Origin", ALLOWED_ORIGIN, true);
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
		response.setMimeType("application/octet-stream");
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
