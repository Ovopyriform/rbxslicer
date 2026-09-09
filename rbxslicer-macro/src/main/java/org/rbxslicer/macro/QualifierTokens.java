package org.rbxslicer.macro;

/**
 * Classifies {@code #}-separated qualifier tokens (order-independent, classified by value) into
 * head/nozzle/safety axes — shared by {@link MacroVariant#parse} (classifying a bundled filename)
 * and {@link MacroResolver#resolve} (classifying a requested macro name's own qualifiers). Both
 * must agree on classification order, since a {@code Macro:} directive's qualifiers are matched
 * against the filenames these same tokens produced.
 */
record QualifierTokens(String headTypeCode, NozzleUse nozzleUse, SafetyMode safetyMode)
{
	/**
	 * @param tokens the {@code #}-split name, including the base name at index 0
	 * @param fromIndex the first qualifier token's index (i.e. 1, past the base name)
	 */
	static QualifierTokens classify(String[] tokens, int fromIndex)
	{
		String headTypeCode = null;
		NozzleUse nozzleUse = null;
		SafetyMode safetyMode = null;

		for (int i = fromIndex; i < tokens.length; i++)
		{
			String token = tokens[i];
			NozzleUse asNozzle = NozzleUse.forToken(token);
			SafetyMode asSafety = SafetyMode.forToken(token);

			if (asNozzle != null)
				nozzleUse = asNozzle;
			else if (asSafety != null)
				safetyMode = asSafety;
			else
				headTypeCode = token;
		}

		return new QualifierTokens(headTypeCode, nozzleUse, safetyMode);
	}
}
