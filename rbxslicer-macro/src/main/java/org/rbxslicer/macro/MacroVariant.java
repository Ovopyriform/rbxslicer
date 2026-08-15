package org.rbxslicer.macro;

/**
 * One bundled macro file, as classified from its classpath-relative resource path.
 *
 * <p>Filename grammar: {@code <baseName>[#<headTypeCode>][#<nozzle>][#<safety>].gcode}, optionally
 * under a {@code <printerTypeCode>/} subdirectory — e.g. {@code "before_print#RBX01-DM#N0.gcode"}
 * or {@code "RBX10/remove_head#RBXDV-S1#U.gcode"}. Qualifier tokens after the base name are
 * order-independent and classified by value: a token matching {@link NozzleUse#forToken} is the
 * nozzle, a token matching {@link SafetyMode#forToken} is the safety mode, and anything else is
 * the head type code — mirroring the legacy {@code scoreMacroFilename} classification order.
 *
 * @param printerTypeCode the printer-type subdirectory this file lives under (e.g. {@code "RBX10"}),
 * or {@code null} if it is in the base directory
 * @param baseName the macro's logical name, lowercase (e.g. {@code "before_print"})
 * @param headTypeCode the head type this file is specific to (e.g. {@code "RBX01-DM"}), or
 * {@code null} if unqualified
 * @param nozzleUse the nozzle this file is specific to, or {@code null} if unqualified
 * @param safetyMode the safety mode this file is specific to, or {@code null} if unqualified
 * @param resourcePath the classpath-relative path under {@code /macros/} used to load this file's
 * body, e.g. {@code "before_print#RBX01-DM#N0.gcode"} or {@code "RBX10/remove_head#RBXDV-S1#U.gcode"}
 */
public record MacroVariant(
		String printerTypeCode,
		String baseName,
		String headTypeCode,
		NozzleUse nozzleUse,
		SafetyMode safetyMode,
		String resourcePath)
{
	private static final String EXTENSION = ".gcode";

	/**
	 * Parses a classpath-relative resource path (as listed in {@code index.json}) into its
	 * component fields.
	 *
	 * @param resourcePath e.g. {@code "before_print#RBX01-DM#N0.gcode"} or
	 * {@code "RBX10/remove_head#RBXDV-S1#U.gcode"}
	 * @return the parsed variant
	 * @throws IllegalArgumentException if {@code resourcePath} does not end in {@value #EXTENSION}
	 */
	public static MacroVariant parse(String resourcePath)
	{
		if (!resourcePath.endsWith(EXTENSION))
			throw new IllegalArgumentException("Macro resource path must end in " + EXTENSION + ": " + resourcePath);

		int slash = resourcePath.indexOf('/');
		String printerTypeCode = slash < 0 ? null : resourcePath.substring(0, slash);
		String filename = slash < 0 ? resourcePath : resourcePath.substring(slash + 1);

		String withoutExtension = filename.substring(0, filename.length() - EXTENSION.length());
		String[] parts = withoutExtension.split("#");

		String baseName = parts[0];
		String headTypeCode = null;
		NozzleUse nozzleUse = null;
		SafetyMode safetyMode = null;

		for (int i = 1; i < parts.length; i++)
		{
			String token = parts[i];
			NozzleUse asNozzle = NozzleUse.forToken(token);
			SafetyMode asSafety = SafetyMode.forToken(token);

			if (asNozzle != null)
				nozzleUse = asNozzle;
			else if (asSafety != null)
				safetyMode = asSafety;
			else
				headTypeCode = token;
		}

		return new MacroVariant(printerTypeCode, baseName, headTypeCode, nozzleUse, safetyMode, resourcePath);
	}
}
