package org.rbxslicer.workflow;

import java.io.IOException;
import java.io.UncheckedIOException;

import org.jspecify.annotations.Nullable;
import org.rbxslicer.curaengine.CuraEngineDistribution;
import org.rbxslicer.curaengine.CuraEngineManifest;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;

/**
 * Provides {@link ISliceEngine} and {@link CuraEngineManifest} — both {@code null} unless a
 * {@code rbxslicer-curaengine} {@code natives-<classifier>} distribution for the running platform
 * is on the classpath (see {@link CuraEngineDistribution#isAvailable()}), which is not the case
 * in a default build. {@link SliceWorkflow} accepts both as {@code @Nullable} for exactly this
 * reason — matching {@code SliceWorkflowTestApp}'s existing "no CuraEngine natives on the
 * classpath" branch.
 */
@Factory
public class WorkflowInjectFactory
{
	@Bean
	public @Nullable ISliceEngine sliceEngine()
	{
		if (!CuraEngineDistribution.isAvailable())
			return null;

		try
		{
			return ArcusSliceEngine.resolveDefault();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	@Bean
	public @Nullable CuraEngineManifest curaEngineManifest()
	{
		if (!CuraEngineDistribution.isAvailable())
			return null;

		try
		{
			return CuraEngineDistribution.manifest();
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}
}
