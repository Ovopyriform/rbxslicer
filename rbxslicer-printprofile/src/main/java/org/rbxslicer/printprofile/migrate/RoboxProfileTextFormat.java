package org.rbxslicer.printprofile.migrate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * A strict reader for the legacy {@code .roboxprofile} text format ({@code key=value}, {@code
 * //}-prefixed comment lines, {@code //====} banner section headers). Deliberately not a reuse of
 * {@code openautomaker-base}'s {@code RoboxProfileSettingsContainer.addOrOverriteSettings} — that
 * method throws {@code ArrayIndexOutOfBoundsException} on a valueless line and silently truncates
 * any value containing {@code =}; this one trims keys, splits on the first {@code =} only, and
 * fails loud (with the offending line number) on anything it can't parse.
 */
final class RoboxProfileTextFormat
{
	private RoboxProfileTextFormat()
	{
	}

	/**
	 * @return the file's {@code key=value} entries in file order; a key repeated later in the
	 *         file overwrites its earlier value, matching the legacy reader's behaviour
	 */
	static LinkedHashMap<String, String> parse(Path path) throws IOException
	{
		List<String> lines = Files.readAllLines(path);
		LinkedHashMap<String, String> result = new LinkedHashMap<>();

		for (int lineNumber = 1; lineNumber <= lines.size(); lineNumber++)
		{
			String line = lines.get(lineNumber - 1).trim();
			if (line.isEmpty() || line.startsWith("//"))
				continue;

			int equals = line.indexOf('=');
			if (equals < 0)
				throw new IOException(path + ":" + lineNumber + ": expected 'key=value', got '" + line + "'");

			String key = line.substring(0, equals).trim();
			String value = line.substring(equals + 1).trim();
			if (key.isEmpty())
				throw new IOException(path + ":" + lineNumber + ": empty key in '" + line + "'");

			result.put(key, value);
		}

		return result;
	}
}
