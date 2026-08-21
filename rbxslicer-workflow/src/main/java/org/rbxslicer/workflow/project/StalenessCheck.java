package org.rbxslicer.workflow.project;

import java.util.Optional;

import org.rbxslicer.project.data.GcodeSettingsData;

/**
 * Whether a freshly built {@link GcodeSettingsData} snapshot differs from the one already cached
 * in the archive — if not, {@link org.rbxslicer.workflow.SliceWorkflow} skips slicing entirely.
 * Pure logic — the caller reads {@code cached} via
 * {@code org.rbxslicer.project.api.IProjectReader#readGcodeSettings}.
 */
public final class StalenessCheck
{
	private StalenessCheck()
	{
	}

	/** @return {@code true} if there is no cached snapshot, or it differs from {@code candidate} */
	public static boolean isStale(Optional<GcodeSettingsData> cached, GcodeSettingsData candidate)
	{
		return cached.isEmpty() || cached.get().isStaleAgainst(candidate);
	}
}
