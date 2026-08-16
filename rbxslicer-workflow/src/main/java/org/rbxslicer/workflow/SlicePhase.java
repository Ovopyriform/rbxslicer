package org.rbxslicer.workflow;

/**
 * The four stages {@link SliceWorkflow#run} moves through, in order. Progress is weighted
 * PREPARE 0-10, SLICE 10-60, POSTPROCESS 60-95, WRITE 95-100 — mirroring the legacy
 * {@code GCodeGeneratorTask}'s own weighting
 * ({@code openautomaker-base/.../gcodegenerator/GCodeGeneratorTask.java:108,139,149}).
 */
public enum SlicePhase
{
	PREPARE,
	SLICE,
	POSTPROCESS,
	WRITE
}
