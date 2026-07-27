package org.rbxslicer.postprocessor;

import org.rbxslicer.postprocessor.stats.PrintJobStatistics;

/**
 * The outcome of {@link PostProcessor#processInput}. Ported verbatim from the legacy
 * {@code postprocessor.RoboxiserResult}.
 */
public class RoboxiserResult
{
	private boolean success = false;
	private PrintJobStatistics printJobStatistics;

	public boolean isSuccess()
	{
		return success;
	}

	public void setSuccess(boolean success)
	{
		this.success = success;
	}

	public PrintJobStatistics getPrintJobStatistics()
	{
		return printJobStatistics;
	}

	public void setPrintJobStatistics(PrintJobStatistics printJobStatistics)
	{
		this.printJobStatistics = printJobStatistics;
	}
}
