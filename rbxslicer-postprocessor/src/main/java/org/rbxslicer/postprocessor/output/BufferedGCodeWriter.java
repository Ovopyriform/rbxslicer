package org.rbxslicer.postprocessor.output;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;

import org.rbxslicer.postprocessor.IGCodeSink;

/**
 * An {@link IGCodeSink} over any {@link Writer} — a file writer in production, an in-memory
 * {@code StringWriter} in tests (including the golden-diff harness).
 */
public class BufferedGCodeWriter implements IGCodeSink
{
	private final BufferedWriter writer;
	private int numberOfLinesOutput = 0;

	public BufferedGCodeWriter(Writer writer)
	{
		this.writer = new BufferedWriter(writer);
	}

	@Override
	public void writeOutput(String text) throws IOException
	{
		writer.write(text);
		if (!text.trim().startsWith(";") && !text.trim().isEmpty())
		{
			numberOfLinesOutput++;
		}
	}

	@Override
	public void newLine() throws IOException
	{
		writer.write("\n");
	}

	@Override
	public void flush() throws IOException
	{
		writer.flush();
	}

	@Override
	public int getNumberOfLinesOutput()
	{
		return numberOfLinesOutput;
	}

	@Override
	public void incrementLinesOfOutput(int numberToIncrementBy)
	{
		numberOfLinesOutput += numberToIncrementBy;
	}

	@Override
	public void close() throws IOException
	{
		writer.close();
	}
}
