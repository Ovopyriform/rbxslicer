package org.rbxslicer.macro;

/**
 * Thrown when a macro body cannot be loaded, or when its {@code Macro:} directives form a cycle
 * — ported from the legacy {@code GCodeMacros.appendMacroContents} circular-dependency check.
 */
public class MacroLoadException extends RuntimeException
{
	public MacroLoadException(String message)
	{
		super(message);
	}
}
