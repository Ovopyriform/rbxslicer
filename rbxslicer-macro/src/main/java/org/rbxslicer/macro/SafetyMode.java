package org.rbxslicer.macro;

/**
 * Which safety-feature variant a macro applies to, matching the legacy {@code #S}/{@code #U}
 * filename token. A {@code null} {@link SafetyMode} elsewhere in this package means "unspecified".
 *
 * <p>Only {@link #SAFETIES_OFF} is ever bundled or requested — see
 * {@code PORTING_LEDGER.md}, "{@code #S} is never selected". {@link #SAFETIES_ON} exists for
 * filename-grammar completeness only.
 */
public enum SafetyMode
{
	SAFETIES_ON("S"),
	SAFETIES_OFF("U");

	private final String code;

	SafetyMode(String code)
	{
		this.code = code;
	}

	public String getCode()
	{
		return code;
	}

	/**
	 * @param token a filename qualifier token, e.g. {@code "U"}
	 * @return the matching {@link SafetyMode}, or {@code null} if the token is not a safety code
	 */
	public static SafetyMode forToken(String token)
	{
		for (SafetyMode mode : values())
			if (mode.code.equalsIgnoreCase(token))
				return mode;
		return null;
	}
}
