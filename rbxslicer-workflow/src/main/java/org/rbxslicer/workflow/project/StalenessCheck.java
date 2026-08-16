package org.rbxslicer.workflow.project;

import java.nio.file.Path;
import java.util.Optional;

import org.rbxslicer.project.data.GcodeSettingsData;

/**
 * Whether a freshly built {@link GcodeSettingsData} snapshot differs from the one already cached
 * in the archive — if not, {@link org.rbxslicer.workflow.SliceWorkflow} skips slicing entirely.
 */
public final class StalenessCheck
{
	private StalenessCheck()
	{
	}

	/** @return {@code true} if there is no cached snapshot, or it differs from {@code candidate} */
	public static boolean isStale(Path rbxprojPath, GcodeSettingsData candidate)
	{
		Optional<GcodeSettingsData> cached = ProjectArchiveFacts.readCachedSettings(rbxprojPath);
		return cached.isEmpty() || cached.get().isStaleAgainst(candidate);
	}
}
