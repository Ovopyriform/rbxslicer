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

import org.rbxslicer.mesh.ObjMeshReader;
import org.rbxslicer.mesh.StlMeshReader;
import org.rbxslicer.mesh.TriangleMesh;
import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.RbxModel;

/**
 * Streams one model's parsed mesh geometry over the {@code app://model-mesh/<libraryId>/<modelId>}
 * host — a second virtual host on the {@code app://} scheme (Rule J-4), distinguished by
 * {@link BrowserPanel} before it chooses between this handler and {@link ClasspathResourceHandler}.
 *
 * <p>Response body is a raw little-endian {@code Float32} buffer ({@link MeshBuffer}) — three
 * floats per vertex, three vertices per triangle, exactly {@code rbxslicer-mesh}'s
 * {@code TriangleMesh.vertices()} layout — so the UI hands the bytes straight to a three.js
 * {@code BufferAttribute} with no reshaping. A STEP model is served from the preview STL its
 * library keeps ({@link LibraryPreviews}), never tessellated here: while that is still being made
 * the answer is {@code 202} with no body, and the page asks again. Served as bare {@code application/octet-stream},
 * matching {@link ClasspathResourceHandler}'s bare-MIME-type discipline (Rule J-4's confirmed
 * charset-suffix gotcha).
 *
 * <p>The actual read runs on {@link AppBridge}'s {@code model-io} thread
 * ({@link AppBridge#submitModelRead}) — {@link ModelLibraryManager} is documented not thread-safe
 * at all, and model-io is the one thread every other model read and write already goes through —
 * but {@link #open} blocks the calling CEF IO thread on that read's {@code Future} before
 * returning, rather than deferring {@code callback.Continue()} to fire later from the model-io
 * thread. That deferred-{@code Continue()} shape looks like the textbook async
 * {@code CefResourceHandler} pattern and compiles fine, but is not how this JCEF build actually
 * behaves: confirmed by running the app with tracing that {@code getResponseHeaders} is invoked
 * immediately after {@code open} returns, before a later {@code Continue()} call — so a real read
 * always lost the race against its own field default ({@code exists = false}), producing a
 * bogus 404 for every model regardless of whether it existed. {@code open} must produce its final
 * {@code exists}/{@code data} before it returns, hence the blocking {@code Future#get}; the
 * archive I/O itself still never runs on the CEF thread directly, only its result is waited on.
 * {@code data}/{@code exists}/{@code dataOffset} stay {@code volatile} regardless — cheap, and
 * correct if a future JCEF version's {@code open} contract changes back to genuinely async.
 */
class ModelMeshResourceHandler extends CefResourceHandlerAdapter
{
	private static final Logger LOGGER = LogManager.getLogger();

	/**
	 * {@code app://ui} (where {@code model-detail-dialog.js}/{@code model-preview.js} run) and
	 * {@code app://model-mesh} (this handler) are different hosts under the same registered
	 * {@code app} scheme — and different host means different origin, CORS included, even though
	 * both are "app://". Confirmed the hard way: without this header, Chromium's `fetch()` rejects
	 * every response from this handler — 200 and 404 alike — with "blocked by CORS policy", before
	 * the response body or status ever reaches the calling JS. Every response below must carry it.
	 */
	private static final String ALLOWED_ORIGIN = "app://ui";

	private final ModelLibraryManager modelLibraryManager;
	private final AppBridge appBridge;
	private final String requestUrl;
	private final LibraryPreviews previews;

	private volatile boolean pending;
	private volatile byte[] data;
	private volatile int dataOffset;
	private volatile boolean exists;

	ModelMeshResourceHandler(ModelLibraryManager modelLibraryManager, AppBridge appBridge, String requestUrl,
		LibraryPreviews previews)
	{
		this.previews = previews;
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
			data = appBridge.submitModelRead(this::readMesh).get();
			exists = data != null;
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			LOGGER.warn("model-mesh read interrupted for {}", requestUrl);
			exists = false;
		}
		catch (ExecutionException e)
		{
			LOGGER.warn("model-mesh read failed for {}: {}", requestUrl, e.getCause());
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
	 * Resolves {@code app://model-mesh/<libraryId>/<modelId>} to packed mesh bytes, or {@code null}
	 * if the URL, library, or model doesn't resolve. Runs on the model-io thread in production;
	 * package-visible (rather than {@code private}) so {@code ModelMeshResourceHandlerTest} can
	 * call it directly without a real CEF request/callback (Rule TE-2's pattern).
	 */
	byte[] readMesh() throws IOException
	{
		String[] segments = pathSegments();
		if (segments == null)
		{
			LOGGER.warn("model-mesh: malformed path in {}", requestUrl);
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
			LOGGER.warn("model-mesh: rejected unsafe model id '{}'", modelId);
			return null;
		}

		Optional<ModelLibrary> library = modelLibraryManager.findLibrary(libraryId);
		if (library.isEmpty())
		{
			LOGGER.warn("model-mesh: unknown library '{}'", libraryId);
			return null;
		}

		Optional<RbxModel> model = library.get().findById(modelId);
		if (model.isEmpty())
		{
			LOGGER.warn("model-mesh: unknown model '{}/{}'", libraryId, modelId);
			return null;
		}

		if (ModelLibrary.isTessellated(model.get()))
			return readPreview(library.get(), model.get());

		TriangleMesh mesh = readTriangleMesh(library.get(), model.get());
		return MeshBuffer.toLittleEndianFloat32(mesh.vertices());
	}

	/** The stored preview, or {@code null} — with {@link #isPending()} set if one is on its way. */
	private byte[] readPreview(ModelLibrary library, RbxModel model) throws IOException
	{
		Optional<InputStream> preview = library.openPreview(model.getId());
		if (preview.isEmpty())
		{
			pending = previews.request(library.getId(), model.getId());
			return null;
		}
		try (InputStream in = preview.get())
		{
			return MeshBuffer.toLittleEndianFloat32(StlMeshReader.read(in).vertices());
		}
	}

	/** Whether the last {@link #readMesh} found a preview still being made. */
	boolean isPending()
	{
		return pending;
	}

	/** Dispatches to the matching {@code rbxslicer-mesh} reader by the model's own recorded format —
	 *  {@code rbxslicer-model} only ever accepts {@code stl}/{@code obj}/{@code step}/{@code stp} (see
	 *  {@code ModelLibrary}), and STEP is served by {@link #readPreview}. */
	private static TriangleMesh readTriangleMesh(ModelLibrary library, RbxModel model) throws IOException
	{
		try (InputStream in = library.openModelData(model.getId()))
		{
			return switch (model.getFormat())
			{
				case "stl" -> StlMeshReader.read(in);
				case "obj" -> ObjMeshReader.read(in);
				default -> throw new IOException("Unsupported model format: " + model.getFormat());
			};
		}
	}

	/**
	 * {@code app://model-mesh/<libraryId>/<modelId>} → {@code {libraryId, modelId}} (still
	 * percent-encoded — {@link #readMesh} decodes {@code libraryId} itself), or {@code null} if
	 * the path doesn't split into exactly two segments.
	 *
	 * <p>Uses {@link URI#getRawPath()}, not {@link URI#getPath()}: the latter decodes
	 * percent-encoding as part of building the path, which would turn an encoded {@code %2F}
	 * inside an encoded {@code libraryId} (a filesystem path can contain real {@code /}s — see
	 * {@link #readMesh}) into a literal {@code /} before this method ever splits on it, silently
	 * fragmenting one segment into several. Splitting the raw (still-encoded) path first, then
	 * decoding each segment individually, is the only order that is correct.
	 */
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

		if (pending)
		{
			response.setStatus(202);
			response.setStatusText("Accepted");
			response.setMimeType("text/plain");
			responseLength.set(0);
			return;
		}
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
