package org.rbxslicer.macro;

import java.util.List;

/**
 * Resolves a macro name (optionally qualified, e.g. {@code "Short_Purge#RBXDV-S1"}) plus an
 * ambient {@link MacroRequest} to a single bundled {@link MacroVariant}.
 *
 * <p>Replaces the legacy {@code GCodeMacros.getFilename} scoring heuristic with a deterministic
 * two-step resolution: printer-subdirectory selection, then a fixed-priority ladder within the
 * selected directory. See {@code PORTING_LEDGER.md} for why — legacy scoring weights head/nozzle/
 * safety equally and breaks ties by filesystem listing order, which is live on the shipped file
 * set ({@code short_purge#N0} vs {@code short_purge#RBXDV-S1}).
 */
public final class MacroResolver
{
	private final MacroLibrary library;

	public MacroResolver(MacroLibrary library)
	{
		this.library = library;
	}

	/**
	 * @param request the ambient printer/head/nozzle/safety context
	 * @param macroName the macro to resolve; may carry its own {@code #}-qualifiers (e.g. from a
	 * {@code Macro:} directive), which pin those axes and override {@code request} for them
	 * @return the resolved variant
	 * @throws MacroNotFoundException if no bundled file matches
	 */
	public MacroVariant resolve(MacroRequest request, String macroName)
	{
		String[] tokens = macroName.split("#");
		String baseName = tokens[0];

		String pinnedHead = null;
		NozzleUse pinnedNozzle = null;
		SafetyMode pinnedSafety = null;

		for (int i = 1; i < tokens.length; i++)
		{
			String token = tokens[i];
			NozzleUse asNozzle = NozzleUse.forToken(token);
			SafetyMode asSafety = SafetyMode.forToken(token);

			if (asNozzle != null)
				pinnedNozzle = asNozzle;
			else if (asSafety != null)
				pinnedSafety = asSafety;
			else
				pinnedHead = token;
		}

		String effectiveHead = pinnedHead != null ? pinnedHead : request.headTypeCode();
		NozzleUse effectiveNozzle = pinnedNozzle != null ? pinnedNozzle : request.nozzleUse();
		SafetyMode effectiveSafety = pinnedSafety != null ? pinnedSafety : request.safetyMode();

		List<MacroVariant> candidates = candidatesFor(request.printerTypeCode(), baseName);
		MacroVariant found = best(candidates, effectiveHead, effectiveNozzle, effectiveSafety);

		if (found == null)
			throw new MacroNotFoundException("No bundled macro '" + macroName + "' for head " + effectiveHead
					+ ", nozzle " + effectiveNozzle + ", safety " + effectiveSafety
					+ (request.printerTypeCode() != null ? ", printer " + request.printerTypeCode() : ""));

		return found;
	}

	/**
	 * All-or-nothing printer-subdirectory selection, ported from legacy
	 * {@code existsMacrosForPrinterType}: if the printer type has <em>any</em> file for this base
	 * name, search only that subdirectory; otherwise (or if no printer type is given) search the
	 * base directory. A base name can never fall back per-variant from the subdirectory to the
	 * base directory — see {@code PORTING_LEDGER.md} for the five files this makes unreachable on
	 * RBX10.
	 */
	private List<MacroVariant> candidatesFor(String printerTypeCode, String baseName)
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

	/**
	 * Picks the highest-specificity compatible candidate. Each axis contributes a fixed weight
	 * when it matches exactly (head 4, nozzle 2, safety 1 — strictly decreasing, so no two
	 * distinct exactness combinations can tie); a candidate incompatible on any axis is excluded
	 * entirely rather than allowed to win as a "least bad" fallback. This realises, in one pass,
	 * the same total order as trying each of the 8 {@code (head?, nozzle?, safety?)} rungs from
	 * most to least specific.
	 */
	private static MacroVariant best(List<MacroVariant> candidates, String head, NozzleUse nozzle, SafetyMode safety)
	{
		MacroVariant best = null;
		int bestScore = -1;

		for (MacroVariant candidate : candidates)
		{
			Integer score = axisScore(candidate, head, nozzle, safety);
			if (score != null && score > bestScore)
			{
				bestScore = score;
				best = candidate;
			}
		}

		return best;
	}

	private static final int HEAD_WEIGHT = 4;
	private static final int NOZZLE_WEIGHT = 2;
	private static final int SAFETY_WEIGHT = 1;

	/** @return the specificity score, or {@code null} if incompatible on any axis */
	private static Integer axisScore(MacroVariant candidate, String head, NozzleUse nozzle, SafetyMode safety)
	{
		Boolean headExact = headAxis(candidate.headTypeCode(), head);
		if (headExact == null)
			return null;

		Boolean nozzleExact = nozzleAxis(candidate.nozzleUse(), nozzle);
		if (nozzleExact == null)
			return null;

		Boolean safetyExact = safetyAxis(candidate.safetyMode(), safety);
		if (safetyExact == null)
			return null;

		int score = 0;
		if (headExact)
			score += HEAD_WEIGHT;
		if (nozzleExact)
			score += NOZZLE_WEIGHT;
		if (safetyExact)
			score += SAFETY_WEIGHT;
		return score;
	}

	/**
	 * @return {@code TRUE} exact match, {@code FALSE} generic (file is unqualified — always
	 * compatible), {@code null} incompatible (file names a different concrete head)
	 */
	private static Boolean headAxis(String fileHead, String requestedHead)
	{
		if (fileHead == null)
			// Legacy quirk, ported deliberately: an unqualified file counts as an *exact* match
			// for the default single-material head, not merely a generic fallback.
			return MacroRequest.DEFAULT_HEAD_TYPE_CODE.equalsIgnoreCase(requestedHead);

		return fileHead.equalsIgnoreCase(requestedHead) ? Boolean.TRUE : null;
	}

	/** @return {@code TRUE} exact, {@code FALSE} generic, {@code null} incompatible */
	private static Boolean nozzleAxis(NozzleUse fileNozzle, NozzleUse requestedNozzle)
	{
		if (fileNozzle == null)
			return Boolean.FALSE;
		if (requestedNozzle == null)
			return null;
		return fileNozzle == requestedNozzle ? Boolean.TRUE : null;
	}

	/** @return {@code TRUE} exact, {@code FALSE} generic, {@code null} incompatible */
	private static Boolean safetyAxis(SafetyMode fileSafety, SafetyMode requestedSafety)
	{
		if (fileSafety == null)
			return Boolean.FALSE;
		if (requestedSafety == null)
			return null;
		return fileSafety == requestedSafety ? Boolean.TRUE : null;
	}
}
