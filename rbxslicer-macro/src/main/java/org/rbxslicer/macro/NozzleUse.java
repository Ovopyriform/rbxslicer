package org.rbxslicer.macro;

/**
 * Which nozzle(s) a macro variant applies to, matching the legacy {@code #N0}/{@code #N1}/
 * {@code #NB} filename token. A {@code null} {@code NozzleUse} elsewhere in this package means
 * "unspecified" — either a filename with no nozzle token, or a request that does not care which
 * nozzle is in use.
 */
public enum NozzleUse
{
	NOZZLE_0("N0"),
	NOZZLE_1("N1"),
	BOTH("NB");

	private final String code;

	NozzleUse(String code)
	{
		this.code = code;
	}

	public String getCode()
	{
		return code;
	}

	/**
	 * @param token a filename qualifier token, e.g. {@code "N0"}
	 * @return the matching {@link NozzleUse}, or {@code null} if the token is not a nozzle code
	 */
	public static NozzleUse forToken(String token)
	{
		for (NozzleUse use : values())
			if (use.code.equalsIgnoreCase(token))
				return use;
		return null;
	}
}
