package org.rbxslicer.browser;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The gcode file of a print in progress, addressable by the printer's own line number.
 *
 * <p>The printer counts the lines that survive {@link GcodeToolpath#isExecutable}: a {@code ;}
 * comment is dropped before sending, and so is a line that is then empty. This indexes where each
 * such line starts in the file, in one pass, so {@link #window} can read the few lines around the
 * one the printer is on without holding the file in memory. Line numbers are 1-based counts, as
 * {@code PrinterState#getPrintJobLineNumber} reports them. The file is read as ISO-8859-1: gcode is
 * ASCII, and a byte-for-byte decode keeps the byte offsets honest.
 */
final class PrintJobGcode
{
	/** One executable line: its number (1-based count) and its text, comment included. */
	record Line(int line, String text)
	{
	}

	private final Path file;
	private final int[] starts;

	private PrintJobGcode(Path file, int[] starts)
	{
		this.file = file;
		this.starts = starts;
	}

	/** Indexes {@code file}; fails for one over 2 GiB, which no print comes near. */
	static PrintJobGcode index(Path file) throws IOException
	{
		if (Files.size(file) > Integer.MAX_VALUE)
			throw new IOException(file + " is too large to index");
		int[] starts = new int[4096];
		int count = 0;
		try (InputStream in = Files.newInputStream(file))
		{
			byte[] buffer = new byte[1 << 16];
			int position = 0;
			int lineStart = 0;
			boolean content = false; // a non-blank byte before any ';' on this line
			boolean comment = false;
			int read;
			while ((read = in.read(buffer)) > 0)
			{
				for (int i = 0; i < read; i++)
				{
					int b = buffer[i];
					position++;
					if (b == '\n')
					{
						if (content)
						{
							if (count == starts.length)
								starts = Arrays.copyOf(starts, count * 2);
							starts[count++] = lineStart;
						}
						lineStart = position;
						content = false;
						comment = false;
					}
					else if (b == ';')
						comment = true;
					else if (!comment && b > ' ')
						content = true;
				}
			}
			if (content) // a last line with no newline
			{
				if (count == starts.length)
					starts = Arrays.copyOf(starts, count + 1);
				starts[count++] = lineStart;
			}
		}
		return new PrintJobGcode(file, Arrays.copyOf(starts, count));
	}

	/** How many executable lines the file has. */
	int lineCount()
	{
		return starts.length;
	}

	/**
	 * The executable lines from {@code before} lines ahead of {@code line} to {@code after} lines
	 * past it, clipped to the file. {@code line} 0 (nothing taken yet) windows the first lines.
	 */
	List<Line> window(int line, int before, int after) throws IOException
	{
		int first = Math.max(line - before, 1);
		int last = Math.min(Math.max(line, 1) + after, starts.length);
		List<Line> lines = new ArrayList<>();
		if (first > last)
			return lines;
		try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r"))
		{
			for (int n = first; n <= last; n++)
			{
				in.seek(starts[n - 1]);
				String text = in.readLine(); // byte-per-char, ends at \n or \r\n
				lines.add(new Line(n, text == null ? "" : text.strip()));
			}
		}
		return lines;
	}
}
