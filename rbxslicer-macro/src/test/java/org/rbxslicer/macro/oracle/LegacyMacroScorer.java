package org.rbxslicer.macro.oracle;

import java.util.ArrayList;
import java.util.List;

import org.rbxslicer.macro.MacroLibrary;
import org.rbxslicer.macro.MacroVariant;
import org.rbxslicer.macro.NozzleUse;
import org.rbxslicer.macro.SafetyMode;

/**
 * Test-only reimplementation of legacy {@code GCodeMacros.scoreMacroFilename} / {@code getFilename}
 * (openautomaker-base, {@code printerControl.comms.commands.GCodeMacros}), operating over a
 * {@link MacroLibrary}'s in-memory {@link MacroVariant}s instead of {@code File.list()}. Exists
 * solely as the oracle for {@code LadderMatchesLegacyScoringTest} — deliberately independent of
 * {@code MacroResolver}'s implementation, not a shared helper, so the comparison is meaningful.
 *
 * <p>Unlike the real legacy code, {@link #scoreAll} returns every top-scoring candidate rather
 * than the first one {@code File.list()} happened to enumerate — real legacy tie-breaking is
 * filesystem listing order, which is arbitrary, not a semantic to reproduce (it's the exact
 * defect the ladder redesign fixes).
 */
public final class LegacyMacroScorer
{
	/** {@code HeadContainer.defaultHeadID} in the legacy codebase. */
	private static final String DEFAULT_HEAD_TYPE_CODE = "RBX01-SM";

	private final MacroLibrary library;

	public LegacyMacroScorer(MacroLibrary library)
	{
		this.library = library;
	}

	/** Ported from legacy {@code existsMacrosForPrinterType} + the directory fallback in {@code getFilename}. */
	public List<MacroVariant> candidatesFor(String printerTypeCode, String baseName)
	{
		if (printerTypeCode != null)
		{
			List<MacroVariant> printerSpecific = library.getAll().stream()
					.filter(v -> printerTypeCode.equalsIgnoreCase(v.printerTypeCode()))
					.filter(v -> baseName.equalsIgnoreCase(v.baseName()))
					.toList();
			if (!printerSpecific.isEmpty())
				return printerSpecific;
		}

		return library.getAll().stream()
				.filter(v -> v.printerTypeCode() == null)
				.filter(v -> baseName.equalsIgnoreCase(v.baseName()))
				.toList();
	}

	/** @return the max score and every candidate that achieves it, in {@link #candidatesFor} order */
	public ScoreResult scoreAll(String printerTypeCode, String baseName, String headTypeCode, NozzleUse nozzleUse, SafetyMode safetyMode)
	{
		List<MacroVariant> candidates = candidatesFor(printerTypeCode, baseName);

		int maxScore = Integer.MIN_VALUE;
		List<MacroVariant> winners = new ArrayList<>();
		for (MacroVariant candidate : candidates)
		{
			int score = score(candidate, headTypeCode, nozzleUse, safetyMode);
			if (score > maxScore)
			{
				maxScore = score;
				winners.clear();
				winners.add(candidate);
			}
			else if (score == maxScore)
			{
				winners.add(candidate);
			}
		}
		return new ScoreResult(maxScore, List.copyOf(winners));
	}

	/** Ported from legacy {@code scoreMacroFilename}'s three independent +2/+1/-2 axis blocks. */
	private static int score(MacroVariant candidate, String headTypeCode, NozzleUse nozzleUse, SafetyMode safetyMode)
	{
		int score = 0;

		String fileHead = candidate.headTypeCode();
		if (headTypeCode.equalsIgnoreCase(fileHead)
				|| (headTypeCode.equalsIgnoreCase(DEFAULT_HEAD_TYPE_CODE) && fileHead == null))
			score += 2;
		else if (fileHead == null)
			score += 1;
		else
			score -= 2;

		NozzleUse fileNozzle = candidate.nozzleUse();
		if ((nozzleUse == null && fileNozzle == null) || (nozzleUse != null && nozzleUse == fileNozzle))
			score += 2;
		else if (nozzleUse != null && fileNozzle == null)
			score += 1;
		else
			score -= 2;

		SafetyMode fileSafety = candidate.safetyMode();
		if ((safetyMode == null && fileSafety == null) || (safetyMode != null && safetyMode == fileSafety))
			score += 2;
		else if (safetyMode != null && fileSafety == null)
			score += 1;
		else
			score -= 2;

		return score;
	}

	public record ScoreResult(int maxScore, List<MacroVariant> winners)
	{
	}
}
