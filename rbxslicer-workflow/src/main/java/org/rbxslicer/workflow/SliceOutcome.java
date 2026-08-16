package org.rbxslicer.workflow;

import org.rbxslicer.postprocessor.RoboxiserResult;
import org.rbxslicer.printprofile.RbxPrintProfile;

/**
 * The result of one {@link SliceWorkflow#run} call.
 *
 * @param status which of the four outcomes this is
 * @param failedPhase which phase failed or was cancelled during; {@code null} for
 *        {@link SliceStatus#SUCCEEDED}/{@link SliceStatus#NOT_STALE}
 * @param message human-readable detail — a failure reason, or a fixed status message
 * @param resolvedProfile the fully resolved profile actually used, present for
 *        {@link SliceStatus#SUCCEEDED}/{@link SliceStatus#NOT_STALE}
 * @param roboxiserResult the post processor's own result — {@code null} unless the pipeline
 *        reached the POSTPROCESS phase; note {@link RoboxiserResult#isSuccess()} can still be
 *        {@code false} on a {@link SliceStatus#FAILED} outcome (the verifier rejected the output)
 */
public record SliceOutcome(
		SliceStatus status,
		SlicePhase failedPhase,
		String message,
		RbxPrintProfile resolvedProfile,
		RoboxiserResult roboxiserResult)
{
	public static SliceOutcome notStale(RbxPrintProfile resolvedProfile)
	{
		return new SliceOutcome(SliceStatus.NOT_STALE, null, "cached slice is already up to date", resolvedProfile, null);
	}

	public static SliceOutcome cancelled(SlicePhase phase)
	{
		return new SliceOutcome(SliceStatus.CANCELLED, phase, "cancelled during " + phase, null, null);
	}

	public static SliceOutcome failed(SlicePhase phase, String message)
	{
		return new SliceOutcome(SliceStatus.FAILED, phase, message, null, null);
	}

	public static SliceOutcome failed(SlicePhase phase, String message, RoboxiserResult roboxiserResult)
	{
		return new SliceOutcome(SliceStatus.FAILED, phase, message, null, roboxiserResult);
	}

	public static SliceOutcome succeeded(RbxPrintProfile resolvedProfile, RoboxiserResult roboxiserResult)
	{
		return new SliceOutcome(SliceStatus.SUCCEEDED, null, "ok", resolvedProfile, roboxiserResult);
	}

	public boolean isSuccess()
	{
		return status == SliceStatus.SUCCEEDED;
	}
}
