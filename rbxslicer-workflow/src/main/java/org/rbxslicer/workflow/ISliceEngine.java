package org.rbxslicer.workflow;

import java.io.IOException;
import java.util.function.DoubleConsumer;

import org.rbxslicer.curaengine.arcus.SliceRequest;
import org.rbxslicer.curaengine.arcus.SliceResult;

/**
 * Drives one slice. The seam between {@link SliceWorkflow} and CuraEngine — {@link ArcusSliceEngine}
 * is the real implementation; tests substitute a fake/stub implementing this interface directly,
 * matching the same shape {@code org.rbxslicer.curaengine.arcus.ArcusClient#slice} already has,
 * so {@link ArcusSliceEngine} is a thin adapter, not new logic.
 */
public interface ISliceEngine
{
	SliceResult slice(SliceRequest request, DoubleConsumer progressListener) throws IOException, InterruptedException;
}
