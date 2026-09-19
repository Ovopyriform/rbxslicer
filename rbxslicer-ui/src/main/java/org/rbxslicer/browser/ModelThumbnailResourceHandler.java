package org.rbxslicer.browser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.ExecutionException;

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

import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;

/**
 * Streams one model's saved thumbnail PNG over the
 * {@code app://model-thumbnail/<libraryId>/<modelId>} host — a third {@code app://} host (Rule
 * J-4) alongside {@link ModelMeshResourceHandler}'s {@code model-mesh}, distinguished by
 * {@link BrowserPanel} the same way. Backs the grid/list thumbnail {@code <img>} in
 * {@code model-library-mode.js}, gated on a row's own {@code hasThumbnail} flag
 * ({@code ModelJson#modelSummaryJson}).
 *
 * <p>Same blocking-{@code open}/{@code model-io} shape as {@link ModelMeshResourceHandler} — see
 * that class's javadoc for why {@code open} must produce its final {@code exists}/{@code data}
 * before returning, rather than deferring {@code callback.Continue()}.
 *
 * <p>Unlike mesh bytes (immutable once imported), a thumbnail can be replaced in place by a later
 * snapshot at the same URL — {@code Cache-Control: no-store} on every response so a re-saved
 * thumbnail is never served stale from the renderer's HTTP cache.
 */
class ModelThumbnailResourceHandler extends CefResourceHandlerAdapter
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** See {@link ModelMeshResourceHandler#ALLOWED_ORIGIN}'s javadoc — same cross-host CORS need. */
	private static final String ALLOWED_ORIGIN = "app://ui";

	private final ModelLibraryManager modelLibraryManager;
	private final AppBridge appBridge;
	private final String requestUrl;

	private volatile byte[] data;
	private volatile int dataOffset;
	private volatile boolean exists;

	ModelThumbnailResourceHandler(ModelLibraryManager modelLibraryManager, AppBridge appBridge, String requestUrl)
	{
		this.modelLibraryManager = modelLibraryManager;
		this.appBridge = appBridge;
		this.requestUrl = requestUrl;
	}

	@Override
	public boolean open(CefRequest request, BoolRef handleRequest, CefCallback callback)
	{
		handleRequest.set(true);
		try
		{
			data = appBridge.submitModelRead(this::readThumbnail).get();
			exists = data != null;
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			LOGGER.warn("model-thumbnail read interrupted for {}", requestUrl);
			exists = false;
		}
		catch (ExecutionException e)
		{
			LOGGER.warn("model-thumbnail read failed for {}: {}", requestUrl, e.getCause());
			exists = false;
		}
		finally
		{
			dataOffset = 0;
		}
		callback.Continue();
		return true;
	}

	/**
	 * Resolves {@code app://model-thumbnail/<libraryId>/<modelId>} to stored PNG bytes, or
	 * {@code null} if the URL, library, model, or thumbnail doesn't resolve. Runs on the model-io
	 * thread in production; package-visible so a test can call it directly (Rule TE-2's pattern,
	 * same as {@link ModelMeshResourceHandler#readMesh}).
	 */
	byte[] readThumbnail() throws IOException
	{
		String[] segments = pathSegments();
		if (segments == null)
		{
			LOGGER.warn("model-thumbnail: malformed path in {}", requestUrl);
			return null;
		}

		String libraryId = URLDecoder.decode(segments[0], StandardCharsets.UTF_8);
		String modelId = segments[1];

		try
		{
			ModelJson.requireSafeModelId(modelId);
		}
		catch (IllegalArgumentException e)
		{
			LOGGER.warn("model-thumbnail: rejected unsafe model id '{}'", modelId);
			return null;
		}

		Optional<ModelLibrary> library = modelLibraryManager.findLibrary(libraryId);
		if (library.isEmpty())
		{
			LOGGER.warn("model-thumbnail: unknown library '{}'", libraryId);
			return null;
		}

		try (InputStream in = library.get().openThumbnail(modelId).orElse(null))
		{
			return in == null ? null : in.readAllBytes();
		}
	}

	/** Same raw-path split as {@link ModelMeshResourceHandler#pathSegments()} — see its javadoc. */
	private String[] pathSegments()
	{
		String path = URI.create(requestUrl).getRawPath();
		if (path == null || path.isEmpty())
			return null;
		String[] segments = path.substring(1).split("/", -1);
		return segments.length == 2 ? segments : null;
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
		response.setMimeType("image/png");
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
}
