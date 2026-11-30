package org.rbxslicer.browser;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import org.rbxslicer.mesh.StepMeshReader;
import org.rbxslicer.mesh.StlMeshWriter;
import org.rbxslicer.model.ModelLibrary;
import org.rbxslicer.model.ModelLibraryManager;
import org.rbxslicer.model.RbxModel;

/**
 * Makes the preview mesh a library keeps beside each STEP model: tessellates in the background and
 * stores the result as an STL ({@link ModelLibrary#savePreview}).
 *
 * <p>Every method here runs on the {@code model-io} thread, like all library access; only the
 * tessellation itself runs on {@code tessellation}.
 */
class LibraryPreviews
{
	private static final Logger LOGGER = LogManager.getLogger();

	private record Key(String libraryId, String modelId)
	{
	}

	private final ModelLibraryManager libraries;
	private final Executor modelIo;
	private final Executor tessellation;

	private final Set<Key> pending = new HashSet<>();
	/** Failures not yet reported by {@link #request}. */
	private final Set<Key> failed = new HashSet<>();

	LibraryPreviews(ModelLibraryManager libraries, Executor modelIo, Executor tessellation)
	{
		this.libraries = libraries;
		this.modelIo = modelIo;
		this.tessellation = tessellation;
	}

	/**
	 * Starts making the model's preview. Does nothing if it is not a STEP model, already has a
	 * preview or one being made, or is in a read-only library. Never throws: a preview that cannot
	 * be made must not fail the import that asked for it.
	 */
	void generate(String libraryId, String modelId)
	{
		Key key = new Key(libraryId, modelId);
		if (pending.contains(key))
			return;
		try
		{
			Optional<ModelLibrary> library = libraries.findLibrary(libraryId).filter(ModelLibrary::isWritable);
			Optional<RbxModel> model = library.flatMap(found -> found.findById(modelId));
			if (model.isEmpty() || !ModelLibrary.isTessellated(model.get()) || library.get().openPreview(modelId).isPresent())
				return;

			byte[] source;
			try (InputStream in = library.get().openModelData(modelId))
			{
				source = in.readAllBytes();
			}
			pending.add(key);
			tessellation.execute(() -> tessellate(key, source));
		}
		catch (IOException | RuntimeException e)
		{
			LOGGER.warn("Could not start a preview of {}/{}", libraryId, modelId, e);
			pending.remove(key);
			failed.add(key);
		}
	}

	/**
	 * For a preview that is wanted now but not there: starts making it, which also covers a model
	 * imported before previews were kept or whose run was cut short.
	 *
	 * @return {@code true} if one is on its way; {@code false} if none is coming. A failure is
	 *         reported once, so the request after that tries again.
	 */
	boolean request(String libraryId, String modelId)
	{
		Key key = new Key(libraryId, modelId);
		if (failed.remove(key))
			return false;

		generate(libraryId, modelId);
		return pending.contains(key);
	}

	private void tessellate(Key key, byte[] source)
	{
		byte[] stl = null;
		try
		{
			stl = StlMeshWriter.toBinary(StepMeshReader.read(source));
		}
		catch (IOException | RuntimeException e)
		{
			LOGGER.warn("Could not tessellate a preview of {}/{}", key.libraryId(), key.modelId(), e);
		}
		finally
		{
			byte[] result = stl;
			try
			{
				modelIo.execute(() -> finish(key, result));
			}
			catch (RejectedExecutionException e)
			{
				LOGGER.debug("Shutting down; preview of {} not stored", key.modelId(), e);
			}
		}
	}

	private void finish(Key key, byte[] stl)
	{
		pending.remove(key);
		// The model may have been removed, or its library closed, while it was being tessellated.
		Optional<ModelLibrary> library = libraries.findLibrary(key.libraryId())
				.filter(found -> found.findById(key.modelId()).isPresent());
		if (library.isEmpty())
			return;

		if (stl == null)
		{
			failed.add(key);
			return;
		}
		try
		{
			library.get().savePreview(key.modelId(), stl);
		}
		catch (IOException | RuntimeException e)
		{
			LOGGER.warn("Could not store the preview of {}/{}", key.libraryId(), key.modelId(), e);
			failed.add(key);
		}
	}
}
