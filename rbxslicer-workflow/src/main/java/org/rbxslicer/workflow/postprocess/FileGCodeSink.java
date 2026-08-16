package org.rbxslicer.workflow.postprocess;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;

import org.rbxslicer.postprocessor.IGCodeSink;

/**
 * An {@link IGCodeSink} over a plain {@link Writer}. {@code rbxslicer-postprocessor} ships an
 * equivalent ({@code output.BufferedGCodeWriter}), but that package is deliberately not exported
 * from that module (internal writer plumbing) — this is the same handful of lines, kept local so
 * this module doesn't need a package it has no other reason to depend on.
 */
final class FileGCodeSink implements IGCodeSink
{
	private final BufferedWriter writer;
	private int numberOfLinesOutput = 0;

	FileGCodeSink(Writer writer)
	{
		this.writer = new BufferedWriter(writer);
	}

	@Override
	public void writeOutput(String text) throws IOException
	{
		writer.write(text);
		if (!text.trim().startsWith(";") && !text.trim().isEmpty())
			numberOfLinesOutput++;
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
