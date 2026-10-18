package org.rbxslicer.browser;

import java.net.URI;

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
 * Serves {@code app://slice-preview/extrusions}, {@code /travels} and {@code /timeline} — the
 * active project's sliced toolpath, and when each segment runs, as packed little-endian float32
 * (see {@link GcodeToolpath}'s strides), for the Preview viewport. The query string ({@code ?rev=<slicedAt>}) only busts the
 * browser's cache between slices and is ignored here. A sibling of
 * {@link ProjectMeshResourceHandler}, with the same {@code open}-blocks-then-{@code Continue()}
 * shape and the same CORS header; the read goes through
 * {@link ProjectCoordinator#readSlicePreviewBuffer}, which serialises onto its own
 * {@code project-io} thread.
 */
class SlicePreviewResourceHandler extends CefResourceHandlerAdapter
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final String ALLOWED_ORIGIN = "app://ui";

	static final String HOST = "slice-preview";
	static final String URL_PREFIX = "app://" + HOST + "/";
	static final String EXTRUSIONS = "extrusions";
	static final String TRAVELS = "travels";
	static final String TIMELINE = "timeline";

	private final ProjectCoordinator projectCoordinator;
	private final String requestUrl;

	private volatile byte[] data;
	private volatile int dataOffset;
	private volatile boolean exists;

	SlicePreviewResourceHandler(ProjectCoordinator projectCoordinator, String requestUrl)
	{
		this.projectCoordinator = projectCoordinator;
		this.requestUrl = requestUrl;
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
			LOGGER.warn("slice-preview read failed for {}", requestUrl, e);
			exists = false;
		}
		dataOffset = 0;
		callback.Continue();
		return true;
	}

	/** Package-visible so a test can call it without a real CEF request. */
	byte[] readBuffer()
	{
		String name = bufferName(requestUrl);
		if (name == null)
		{
			LOGGER.warn("slice-preview: rejected path in {}", requestUrl);
			return null;
		}
		return projectCoordinator.readSlicePreviewBuffer(name);
	}

	/** {@link #EXTRUSIONS}, {@link #TRAVELS} or {@link #TIMELINE}, or {@code null} for any other path. */
	static String bufferName(String requestUrl)
	{
		String raw = URI.create(requestUrl).getRawPath();
		if (raw == null || raw.length() < 2)
			return null;
		String name = raw.substring(1);
		return name.equals(EXTRUSIONS) || name.equals(TRAVELS) || name.equals(TIMELINE) ? name : null;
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
