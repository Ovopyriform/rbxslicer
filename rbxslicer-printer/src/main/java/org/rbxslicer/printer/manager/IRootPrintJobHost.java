package org.rbxslicer.printer.manager;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/**
 * Optional capability of an {@link IPrinterConnection} to a printer behind a Root print server:
 * hand the Root a whole print job to run itself, instead of streaming it packet by packet.
 *
 * <p>This is how legacy printed over the network — the finished gcode is copied onto the Root
 * and the Root is then told to print it, streaming it to its own USB-attached printer. Streaming
 * a large job through {@code writeData} instead would cost one HTTP round trip per 512 characters.
 * {@code PrinterSubsystem#startPrintJob} checks for this capability the way it checks for
 * {@link IStatePushSource}.
 *
 * <p>All methods block on network I/O; call them off the printer's comms channel thread (a
 * multi-minute upload there would starve the status poll).
 */
public interface IRootPrintJobHost
{
	/**
	 * Copies the post-processed gcode to the Root's print-job spool, as
	 * {@code <spool>/<jobId>/<jobId>_robox.gcode}.
	 *
	 * @param jobId            the 16-character job id
	 * @param gcodeFile        the local post-processed gcode
	 * @param bytesTransferred receives the cumulative number of bytes sent
	 * @param cancelled        polled during the transfer; once {@code true} the upload stops and
	 *                         this method throws
	 * @throws PrinterConnectionException if the Root can't be reached, rejects the login or the
	 *                                    transfer fails or is cancelled
	 */
	void uploadJobFile(String jobId, Path gcodeFile, LongConsumer bytesTransferred, BooleanSupplier cancelled)
			throws PrinterConnectionException;

	/**
	 * Sends the job's statistics ({@code PrintJobStatistics} as JSON) so the Root can store them
	 * beside the gcode.
	 *
	 * @throws PrinterConnectionException if the Root can't be reached or answers non-2xx
	 */
	void sendStatistics(String statisticsJson) throws PrinterConnectionException;

	/**
	 * Tells the Root to print a job previously placed by {@link #uploadJobFile}. Returns once the
	 * Root has accepted the request; the print itself then runs on the Root.
	 *
	 * @throws PrinterConnectionException if the Root can't be reached or answers non-2xx
	 */
	void startPrintJob(String jobId) throws PrinterConnectionException;

	/**
	 * Cancels whatever the Root's printer is doing — the Root runs the full cancel sequence
	 * (heaters off, abort, the cancel macro) itself.
	 *
	 * @param safetyOn whether safety features are enabled (selects the cancel macro variant)
	 * @throws PrinterConnectionException if the Root can't be reached or answers non-2xx
	 */
	void cancelPrint(boolean safetyOn) throws PrinterConnectionException;
}
