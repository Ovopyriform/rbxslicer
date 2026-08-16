package org.rbxslicer.workflow;

import java.nio.file.Path;

import org.rbxslicer.project.api.IProject;

/**
 * One request to {@link SliceWorkflow#run} — the per-run inputs. Collaborators shared across many
 * jobs (the profile library, macro library, gcode writer, slice engine) are constructor-injected
 * into {@link SliceWorkflow} itself instead, per the root CLAUDE.md's constructor-injection
 * preference.
 *
 * @param project the open project — must already have models placed and a
 *        {@code selectedProfile} set
 * @param rbxprojPath path on the base filesystem to {@code project}'s {@code .rbxproj} archive —
 *        both the staleness check and the final write-back read/write this same file
 * @param printContext the hardware inputs for this slice
 * @param workDir a directory this run may write temporary files into (the intermediate gcode
 *        before/after post-processing); the caller owns cleanup
 * @param force skip the staleness check and slice unconditionally, even if the cached gcode
 *        already matches the project's current state
 */
public record SliceJob(IProject project, Path rbxprojPath, PrintContext printContext, Path workDir, boolean force)
{
}
