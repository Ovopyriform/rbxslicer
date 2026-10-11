package org.rbxslicer.browser;

import java.net.URI;
import java.net.URLDecoder;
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
import org.rbxslicer.project.RbxprojFile;

/**
 * Serves {@code app://project-mesh/<percent-encoded archive entry path>} — the packed vertices
 * (see {@link MeshBuffer}) of one model stored in the active project, for the Prepare viewport.
 * The placement is not baked in; it rides in the {@code projectModels} push. A sibling of
 * {@link ModelMeshResourceHandler}, with the same {@code open}-blocks-then-{@code Continue()}
 * shape and the same CORS header (a different host is a different origin). The read goes through
 * {@link ProjectCoordinator#readProjectMesh}, which serialises onto its own {@code project-io}
 * thread, so no extra hop is needed here.
 */
class ProjectMeshResourceHandler extends CefResourceHandlerAdapter
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final String ALLOWED_ORIGIN = "app://ui";

	private final ProjectCoordinator projectCoordinator;
	private final String requestUrl;

	private volatile byte[] data;
	private volatile int dataOffset;
	private volatile boolean exists;

	ProjectMeshResourceHandler(ProjectCoordinator projectCoordinator, String requestUrl)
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
			data = readMesh();
			exists = data != null;
		}
		catch (RuntimeException e)
		{
			LOGGER.warn("project-mesh read failed for {}", requestUrl, e);
			exists = false;
		}
		dataOffset = 0;
		callback.Continue();
		return true;
	}

	/** Package-visible so a test can call it without a real CEF request. */
	byte[] readMesh()
	{
		String entryPath = entryPath(requestUrl);
		if (entryPath == null)
		{
			LOGGER.warn("project-mesh: rejected path in {}", requestUrl);
			return null;
		}
		return projectCoordinator.readProjectMesh(entryPath);
	}

	/**
	 * The decoded archive entry path, or {@code null} unless it is a plain file directly under
	 * {@code models/} — anything else (traversal, other archive entries) is rejected.
	 */
	static String entryPath(String requestUrl)
	{
		String raw = URI.create(requestUrl).getRawPath();
		if (raw == null || raw.length() < 2)
			return null;
		String entry = URLDecoder.decode(raw.substring(1), StandardCharsets.UTF_8);
		if (!entry.startsWith(RbxprojFile.MODELS_DIR) || entry.contains("..") || entry.contains("\\")
				|| entry.indexOf('/', RbxprojFile.MODELS_DIR.length()) >= 0
				|| entry.length() == RbxprojFile.MODELS_DIR.length())
			return null;
		return entry;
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
