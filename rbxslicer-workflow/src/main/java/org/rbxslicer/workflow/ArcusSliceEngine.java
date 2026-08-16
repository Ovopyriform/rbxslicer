package org.rbxslicer.workflow;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.DoubleConsumer;

import org.rbxslicer.curaengine.CuraEngineDistribution;
import org.rbxslicer.curaengine.arcus.ArcusClient;
import org.rbxslicer.curaengine.arcus.SliceRequest;
import org.rbxslicer.curaengine.arcus.SliceResult;

/**
 * {@link ISliceEngine} over the real {@link ArcusClient} — one instance per slice, matching
 * {@code ArcusClient}'s own "construct a new one per call" contract.
 */
public final class ArcusSliceEngine implements ISliceEngine
{
	private final Path curaEngineExecutable;

	public ArcusSliceEngine(Path curaEngineExecutable)
	{
		this.curaEngineExecutable = curaEngineExecutable;
	}

	/** Resolves the bundled CuraEngine distribution for the running platform — see {@link CuraEngineDistribution#resolve()}. */
	public static ArcusSliceEngine resolveDefault() throws IOException
	{
		return new ArcusSliceEngine(CuraEngineDistribution.resolve());
	}

	@Override
	public SliceResult slice(SliceRequest request, DoubleConsumer progressListener) throws IOException, InterruptedException
	{
		return new ArcusClient(curaEngineExecutable).slice(request, progressListener);
	}
}
