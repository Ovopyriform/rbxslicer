package org.rbxslicer.macro;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.rbxslicer.macro.oracle.LegacyMacroScorer;

/**
 * Compares {@link MacroResolver}'s deterministic ladder against {@link LegacyMacroScorer}, a
 * faithful reimplementation of legacy {@code GCodeMacros}' scoring, across every
 * {@code (printerType × baseName × head × nozzle × safety)} combination reachable from the real
 * bundled set. See {@code PORTING_LEDGER.md} for the one deliberate, expected category of
 * divergence this test allows.
 *
 * <p>Legacy has no score floor and no per-axis veto: a candidate that mismatches on one axis can
 * still win globally if its other two axes score well enough (at most {@code 2}, since every
 * axis contributes at least {@code +1} to any non-mismatched candidate, i.e. at least {@code 3}
 * total — mismatched candidates can never legacy-outscore a fully compatible one). The ladder
 * vetoes any axis mismatch outright, regardless of the other axes — this is the "no least-bad
 * fallback" fix, applied per-axis rather than only to the totally-incompatible case. Every case
 * where the ladder throws {@link MacroNotFoundException} therefore falls under that one ledgered,
 * expected category; the test only fails on a genuine ranking disagreement between two
 * fully-compatible candidates, which would indicate the ladder's fixed axis weights (head 4 >
 * nozzle 2 > safety 1) disagree with legacy's count-of-exact-axes scoring for some real file
 * combination.
 */
class LadderMatchesLegacyScoringTest
{
	private final MacroLibrary library = new MacroLibrary();
	private final MacroResolver resolver = new MacroResolver(library);
	private final LegacyMacroScorer oracle = new LegacyMacroScorer(library);

	private static final String[] PRINTER_TYPES = { null, "RBX10" };
	private static final String[] HEAD_TYPES = { "RBX01-DM", "RBX01-S2", "RBX01-SM", "RBXDV-S1", "RBXDV-S3" };
	private static final NozzleUse[] NOZZLE_USES = { null, NozzleUse.NOZZLE_0, NozzleUse.NOZZLE_1, NozzleUse.BOTH };
	private static final SafetyMode[] SAFETY_MODES = { null, SafetyMode.SAFETIES_OFF, SafetyMode.SAFETIES_ON };

	@Test
	void ladderAgreesWithLegacyScoringOnEveryReachableCombination()
	{
		List<String> baseNames = library.getAll().stream().map(MacroVariant::baseName).distinct().sorted().toList();

		List<String> unexpectedDivergences = new ArrayList<>();
		int totalCombinations = 0;
		int expectedVetoDivergences = 0;

		for (String printerType : PRINTER_TYPES)
			for (String baseName : baseNames)
				for (String head : HEAD_TYPES)
					for (NozzleUse nozzle : NOZZLE_USES)
						for (SafetyMode safety : SAFETY_MODES)
						{
							totalCombinations++;
							MacroRequest request = new MacroRequest(printerType, head, nozzle, safety);

							MacroVariant ladderResult;
							try
							{
								ladderResult = resolver.resolve(request, baseName);
							}
							catch (MacroNotFoundException ex)
							{
								// Ladder vetoes any axis mismatch outright - expected and ledgered,
								// see class javadoc. Not compared further.
								expectedVetoDivergences++;
								continue;
							}

							LegacyMacroScorer.ScoreResult legacy = oracle.scoreAll(printerType, baseName, head, nozzle, safety);
							if (!legacy.winners().contains(ladderResult))
							{
								unexpectedDivergences.add(String.format(
										"printer=%s base=%s head=%s nozzle=%s safety=%s: ladder picked %s, but legacy's max score %d is held only by %s",
										printerType, baseName, head, nozzle, safety, ladderResult.resourcePath(),
										legacy.maxScore(), legacy.winners().stream().map(MacroVariant::resourcePath).toList()));
							}
						}

		assertThat(unexpectedDivergences).as("unexpected ladder/legacy ranking disagreements").isEmpty();
		assertThat(totalCombinations).isGreaterThan(0);
		assertThat(expectedVetoDivergences).as("sanity: the veto case should be reachable at all").isGreaterThan(0);
	}
}
