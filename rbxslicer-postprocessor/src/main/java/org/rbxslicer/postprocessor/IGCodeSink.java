package org.rbxslicer.postprocessor;

import java.io.Closeable;
import java.io.IOException;

/**
 * Where post-processed GCode text is written. Ported from the legacy
 * {@code postprocessor.GCodeOutputWriter} interface — kept as an interface (not a concrete
 * {@code Writer}) because the line counter it exposes feeds both {@code layerNumberToLineNumber}
 * and {@code PrintJobStatistics.numberOfLines} (M4/M5), and because an in-memory sink is what
 * makes the golden-diff tests practical.
 *
 * <p>{@link #getNumberOfLinesOutput()} counts only non-comment, non-blank lines — the increment
 * happens in {@link #writeOutput(String)} based on the trimmed content, not unconditionally per
 * {@link #newLine()} call. Matches legacy's {@code LiveGCodeOutputWriter.writeOutput}.
 */
public interface IGCodeSink extends Closeable
{
	void writeOutput(String text) throws IOException;

	void newLine() throws IOException;

	void flush() throws IOException;

	int getNumberOfLinesOutput();

	void incrementLinesOfOutput(int numberToIncrementBy);
}
