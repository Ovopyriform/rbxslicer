package org.rbxslicer.printer.protocol.packet.rx;

/**
 * Bitmask flags for error handler user-facing options.
 *
 * <p>Adapted from {@code org.openautomaker.base.SystemErrorHandlerOptions}.
 */
public enum SystemErrorHandlerOptions
{
	ABORT(1),
	CLEAR_CONTINUE(2),
	RETRY(4),
	OK(8),
	OK_ABORT(16),
	OK_CONTINUE(32);

	private final int flag;

	private SystemErrorHandlerOptions(int flag)
	{
		this.flag = flag;
	}

	public String getErrorTitleKey()
	{
		return "error.handler." + name() + ".title";
	}

	public String getErrorMessageKey()
	{
		return "error.handler." + name() + ".message";
	}

	public int getFlag()
	{
		return flag;
	}
}
