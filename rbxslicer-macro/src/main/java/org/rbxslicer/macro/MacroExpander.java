package org.rbxslicer.macro;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import jakarta.inject.Singleton;

/**
 * Resolves and recursively expands a macro's body, inlining any {@code Macro:<name>} directive
 * lines it contains. Byte-compatible port of legacy {@code GCodeMacros.getMacroContents} /
 * {@code appendMacroContents}.
 */
@Singleton
public final class MacroExpander
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final String DIRECTIVE_PREFIX = "Macro:";

	private final MacroLibrary library;
	private final MacroResolver resolver;

	public MacroExpander(MacroLibrary library)
	{
		this.library = library;
		this.resolver = new MacroResolver(library);
	}

	/**
	 * @param macroName the top-level macro to expand, e.g. {@code "before_print"}
	 * @param printerTypeCode the requesting printer's type code, or {@code null} if unknown
	 * @param headTypeCode the print head's type code, or {@code null} if no head is selected
	 * (defaults to {@link MacroRequest#DEFAULT_HEAD_TYPE_CODE}, and forces {@code useNozzle0}/
	 * {@code useNozzle1} to be ignored — ported verbatim from legacy {@code getMacroContents})
	 * @param useNozzle0 whether nozzle 0 is in use
	 * @param useNozzle1 whether nozzle 1 is in use
	 * @param requireSafetyFeatures whether safety-feature macro variants are required. Ported
	 * verbatim from legacy: {@code true} maps to "don't care" ({@code #S} variants are never
	 * bundled — see {@code PORTING_LEDGER.md}), only {@code false} requests {@code #U} specifically
	 * @return the expanded body, in order, with no trailing newlines
	 * @throws MacroNotFoundException if a referenced macro has no matching bundled file
	 * @throws MacroLoadException if a {@code Macro:} directive chain forms a cycle
	 */
	public List<String> expand(String macroName, String printerTypeCode, String headTypeCode,
			boolean useNozzle0, boolean useNozzle1, boolean requireSafetyFeatures)
	{
		List<String> contents = new ArrayList<>();
		contents.add(requireSafetyFeatures ? "; Printed with safety features ON" : "; Printed with safety features OFF");

		MacroRequest request = buildRequest(printerTypeCode, headTypeCode, useNozzle0, useNozzle1, requireSafetyFeatures);

		Deque<String> parents = new ArrayDeque<>();
		appendMacroContents(contents, parents, request, macroName);

		return contents;
	}

	/**
	 * Non-blank, non-comment line count, recursing through {@code Macro:} directives — legacy
	 * {@code countLinesInMacroFile}. Matching legacy's graceful degradation, a macro that can't be
	 * resolved or loaded (including a circular {@code Macro:} chain) returns {@code -1} rather than
	 * throwing — this is a best-effort estimate, not a critical path.
	 */
	public int operativeLineCount(String macroName, String printerTypeCode, String headTypeCode,
			boolean useNozzle0, boolean useNozzle1, boolean requireSafetyFeatures)
	{
		MacroRequest request = buildRequest(printerTypeCode, headTypeCode, useNozzle0, useNozzle1, requireSafetyFeatures);
		try
		{
			return operativeLineCount(request, new ArrayDeque<>(), macroName);
		}
		catch (MacroNotFoundException | MacroLoadException e)
		{
			LOGGER.warn("Could not compute operative line count for '{}': {}", macroName, e.getMessage());
			return -1;
		}
	}

	private int operativeLineCount(MacroRequest request, Deque<String> parents, String macroName)
	{
		String cleaned = cleanMacroName(macroName);

		if (parents.contains(cleaned))
		{
			StringBuilder chain = new StringBuilder("Macro circular dependency detected in chain: ");
			for (String parent : parents)
				chain.append(parent).append("->");
			chain.append(macroName);
			throw new MacroLoadException(chain.toString());
		}

		parents.addLast(cleaned);

		MacroVariant variant = resolver.resolve(request, cleaned);
		int count = 0;
		for (String line : library.getBody(variant.resourcePath()))
		{
			String trimmed = line.trim();
			if (trimmed.isEmpty() || trimmed.startsWith(";"))
				continue;
			if (isDirective(trimmed))
			{
				count += operativeLineCount(request, parents, trimmed.substring(DIRECTIVE_PREFIX.length()).trim());
				continue;
			}
			count++;
		}

		parents.removeLast();
		return count;
	}

	private static MacroRequest buildRequest(String printerTypeCode, String headTypeCode,
			boolean useNozzle0, boolean useNozzle1, boolean requireSafetyFeatures)
	{
		String effectiveHeadTypeCode = headTypeCode != null ? headTypeCode : MacroRequest.DEFAULT_HEAD_TYPE_CODE;
		NozzleUse nozzleUse = headTypeCode == null ? null : deriveNozzleUse(useNozzle0, useNozzle1);
		SafetyMode safetyMode = requireSafetyFeatures ? null : SafetyMode.SAFETIES_OFF;
		return new MacroRequest(printerTypeCode, effectiveHeadTypeCode, nozzleUse, safetyMode);
	}

	private static NozzleUse deriveNozzleUse(boolean useNozzle0, boolean useNozzle1)
	{
		if (useNozzle0 && useNozzle1)
			return NozzleUse.BOTH;
		if (useNozzle0)
			return NozzleUse.NOZZLE_0;
		if (useNozzle1)
			return NozzleUse.NOZZLE_1;
		return null;
	}

	private void appendMacroContents(List<String> contents, Deque<String> parents, MacroRequest request, String macroName)
	{
		String cleaned = cleanMacroName(macroName);

		if (parents.contains(cleaned))
		{
			StringBuilder chain = new StringBuilder("Macro circular dependency detected in chain: ");
			for (String parent : parents)
				chain.append(parent).append("->");
			chain.append(macroName);
			throw new MacroLoadException(chain.toString());
		}

		contents.add(";");
		contents.add("; Macro Start - " + cleaned);
		contents.add(";");

		parents.addLast(cleaned);

		MacroVariant variant = resolver.resolve(request, cleaned);
		for (String rawLine : library.getBody(variant.resourcePath()))
		{
			String line = rawLine.trim();
			if (isDirective(line))
				appendMacroContents(contents, parents, request, line.substring(DIRECTIVE_PREFIX.length()).trim());
			else
				contents.add(line);
		}

		parents.removeLast();

		contents.add(";");
		contents.add("; Macro End - " + macroName);
		contents.add(";");
	}

	private static boolean isDirective(String line)
	{
		return line.startsWith(DIRECTIVE_PREFIX);
	}

	private static String cleanMacroName(String macroName)
	{
		return macroName.replaceFirst(DIRECTIVE_PREFIX, "").trim();
	}
}
