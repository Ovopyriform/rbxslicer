package org.rbxslicer.workflow;

/** The overall outcome of a {@link SliceWorkflow#run} call — see {@link SliceOutcome}. */
public enum SliceStatus
{
	/** The gcode + statistics were produced and written back into the {@code .rbxproj}. */
	SUCCEEDED,

	/** A phase failed — see {@link SliceOutcome#failedPhase()} and {@link SliceOutcome#message()}. */
	FAILED,

	/** {@code isCancelled} returned {@code true} before completion; nothing was written. */
	CANCELLED,

	/** The cached slice already matches the project's current state — the engine was never invoked. */
	NOT_STALE
}
