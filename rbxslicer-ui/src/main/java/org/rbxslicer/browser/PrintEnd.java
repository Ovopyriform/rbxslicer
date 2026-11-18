package org.rbxslicer.browser;

/**
 * How a print the app started came to an end, worked out from what the app saw — the printer reports
 * no reason, only that its running job id went away.
 */
final class PrintEnd
{
	/** The fraction of the file's executable lines the printer must have reached for the print to count as finished. */
	static final double FINISHED_FRACTION = 0.99;

	/** What a job leaving its printer meant. */
	enum Kind
	{
		/** The user cancelled it from the app, which already knows. */
		CANCELLED_BY_USER,
		/** The printer never reported the job, so it never got going. */
		DID_NOT_START,
		/** The printer reached the end of the file. */
		FINISHED,
		/** The printer stopped part way through. */
		STOPPED
	}

	private PrintEnd()
	{
	}

	/**
	 * @param cancelRequested whether the app asked the printer to cancel this job
	 * @param seenRunning     whether the printer was ever seen reporting this job
	 * @param lastLine        the last line number the printer reported (0 if none)
	 * @param totalLines      how many lines the printer will count in all (0 if unknown)
	 */
	static Kind classify(boolean cancelRequested, boolean seenRunning, int lastLine, int totalLines)
	{
		if (cancelRequested)
			return Kind.CANCELLED_BY_USER;
		if (!seenRunning)
			return Kind.DID_NOT_START;
		if (totalLines > 0 && lastLine >= Math.ceil(totalLines * FINISHED_FRACTION))
			return Kind.FINISHED;
		return Kind.STOPPED;
	}

	/** {@code 3h 12m}, {@code 18m} or {@code under a minute}. */
	static String formatElapsed(long millis)
	{
		long minutes = Math.max(millis, 0) / 60_000;
		if (minutes < 1)
			return "under a minute";
		long hours = minutes / 60;
		return hours > 0 ? hours + "h " + minutes % 60 + "m" : minutes + "m";
	}
}
