package org.rbxslicer.browser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.Map;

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
 * Streams classpath resources for the {@code app://} scheme (Rule J-4).
 *
 * <p>Maps {@code app://ui/index.html} → classpath resource {@code /ui/index.html}.
 * Resources are loaded fully into memory in {@link #open} (assets are small);
 * subsequent {@link #read} calls drain from the in-memory buffer.
 *
 * <p>Registered via {@link BrowserPanel}'s request handler using the JCEF
 * {@code CefResourceRequestHandler.getResourceHandler()} pattern.
 */
class ClasspathResourceHandler extends CefResourceHandlerAdapter
{
	private static final Logger LOGGER = LogManager.getLogger();

	// Bare media types only — no "; charset=utf-8" suffix. Confirmed by running the app:
	// CefResponse.setMimeType() with a charset parameter appended causes stock JCEF/Chromium
	// to silently never issue the subresource requests for a document served this way (the
	// page renders as unparsed literal markup instead of executing its <script> tags). index.html
	// declares <meta charset="UTF-8"> itself, so charset is covered without it.
	private static final Map<String, String> MIME_TYPES = Map.of(
		".html", "text/html",
		".js", "application/javascript",
		".mjs", "application/javascript",
		".css", "text/css",
		".json", "application/json",
		".svg", "image/svg+xml",
		".png", "image/png",
		".ico", "image/x-icon",
		".woff2", "font/woff2",
		".woff", "font/woff"
	);

	private final String classpathPrefix;
	private final String requestUrl;

	private String classpathPath;
	private byte[] data;
	private int dataOffset;
	private boolean exists;

	ClasspathResourceHandler(String classpathPrefix, String requestUrl)
	{
		this.classpathPrefix = classpathPrefix;
		this.requestUrl = requestUrl;
	}

	@Override
	public boolean open(CefRequest request, BoolRef handleRequest, CefCallback callback)
	{
		try
		{
			URI uri = URI.create(requestUrl);
			classpathPath = classpathPrefix + uri.getPath();
			try (InputStream stream = ClasspathResourceHandler.class.getResourceAsStream(classpathPath))
			{
				if (stream == null)
				{
					LOGGER.warn("Classpath resource not found: {}", classpathPath);
					exists = false;
				}
				else
				{
					data = stream.readAllBytes();
					dataOffset = 0;
					exists = true;
					LOGGER.trace("Serving classpath resource: {}", classpathPath);
				}
			}
		}
		catch (IOException e)
		{
			LOGGER.error("Error resolving classpath resource for URL: {}", requestUrl, e);
			exists = false;
		}
		handleRequest.set(true);
		callback.Continue();
		return true;
	}

	@Override
	public void getResponseHeaders(CefResponse response, IntRef responseLength,
		StringRef redirectUrl)
	{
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
		response.setMimeType(mimeTypeFor(classpathPath));
		responseLength.set(data.length);
	}

	@Override
	public boolean read(byte[] dataOut, int bytesToRead, IntRef bytesRead,
		CefResourceReadCallback callback)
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
	public boolean skip(long bytesToSkip, LongRef bytesSkipped,
		CefResourceSkipCallback callback)
	{
		if (data == null)
		{
			bytesSkipped.set(0);
			return false;
		}
		long available = data.length - dataOffset;
		long toSkip = Math.min(bytesToSkip, available);
		dataOffset += (int) toSkip;
		bytesSkipped.set(toSkip);
		return true;
	}

	@Override
	public void cancel()
	{
		data = null;
	}

	private static String mimeTypeFor(String path)
	{
		if (path == null)
			return "application/octet-stream";
		int dot = path.lastIndexOf('.');
		if (dot >= 0)
		{
			String mime = MIME_TYPES.get(path.substring(dot).toLowerCase());
			if (mime != null)
				return mime;
		}
		return "application/octet-stream";
	}
}
