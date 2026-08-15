package org.rbxslicer.macro;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Enforces the bundled-resource naming convention (base name lowercase, qualifier tokens
 * uppercase, no brackets, printer-type directory uppercase) so a hand-added file can't
 * reintroduce the legacy casing. See {@code PORTING_LEDGER.md}, "Filenames canonicalised".
 */
class CanonicalMacroNamesTest
{
	private static final Pattern PRINTER_TYPE_DIR = Pattern.compile("^[A-Z0-9]+$");
	private static final Pattern QUALIFIER_TOKEN = Pattern.compile("^[A-Z0-9-]+$");
	private static final String DIRECTIVE_PREFIX = "Macro:";

	@Test
	void everyBundledPathIsCanonical()
	{
		MacroLibrary library = new MacroLibrary();

		for (MacroVariant variant : library.getAll())
		{
			if (variant.printerTypeCode() != null)
				assertThat(variant.printerTypeCode()).matches(PRINTER_TYPE_DIR);

			assertThat(variant.baseName())
					.as("base name of %s", variant.resourcePath())
					.doesNotContain("(", ")")
					.isEqualTo(variant.baseName().toLowerCase(Locale.ROOT));

			if (variant.headTypeCode() != null)
				assertThat(variant.headTypeCode()).as("head token of %s", variant.resourcePath()).matches(QUALIFIER_TOKEN);
		}
	}

	@Test
	void everyDirectiveTargetInEveryBundledBodyIsCanonicalAndResolves()
	{
		MacroLibrary library = new MacroLibrary();

		for (MacroVariant variant : library.getAll())
		{
			List<String> body = library.getBody(variant.resourcePath());
			for (String rawLine : body)
			{
				String line = rawLine.trim();
				if (!line.startsWith(DIRECTIVE_PREFIX))
					continue;

				String target = line.substring(DIRECTIVE_PREFIX.length()).trim();
				String[] parts = target.split("#");
				String targetBase = parts[0];

				assertThat(targetBase)
						.as("directive target base in %s: '%s'", variant.resourcePath(), line)
						.doesNotContain("(", ")")
						.isEqualTo(targetBase.toLowerCase(Locale.ROOT));

				boolean resolves = library.getAll().stream()
						.anyMatch(v -> targetBase.equalsIgnoreCase(v.baseName()));
				assertThat(resolves)
						.as("directive '%s' in %s should resolve to a bundled base name", target, variant.resourcePath())
						.isTrue();
			}
		}
	}
}
