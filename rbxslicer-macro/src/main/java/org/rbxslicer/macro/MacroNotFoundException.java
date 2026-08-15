package org.rbxslicer.macro;

/**
 * Thrown when no bundled macro file matches a request — either the base name is not in the
 * bundled set, or every candidate file is incompatible on some axis (head, nozzle, or safety
 * mode). Replaces the legacy behaviour of silently returning the least-bad-scoring file when
 * nothing matches well; see {@code PORTING_LEDGER.md}, "no least-bad fallback".
 */
public class MacroNotFoundException extends RuntimeException
{
	public MacroNotFoundException(String message)
	{
		super(message);
	}
}
