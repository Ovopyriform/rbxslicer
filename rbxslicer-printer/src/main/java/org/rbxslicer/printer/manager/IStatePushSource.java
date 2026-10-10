package org.rbxslicer.printer.manager;

import java.util.function.Consumer;

/**
 * Optional capability of an {@link IPrinterConnection} that pushes its own state changes instead
 * of being asked for them. {@link PrinterManager} applies each pushed
 * {@linkplain PrinterStateSnapshot snapshot} as it arrives, and {@link PrinterStatePollService}
 * never polls such a printer — so its liveness is the connection being open, not poll results.
 *
 * <p>Implemented by {@link org.rbxslicer.printer.virtual.VirtualPrinterConnection}, whose state
 * is held in-process.
 */
public interface IStatePushSource
{
	/** @return the current state; read once when the printer connects, before any push */
	PrinterStateSnapshot snapshot();

	/**
	 * Sets the receiver of every later state change; replaces any previous one.
	 *
	 * @param listener called from any thread, or {@code null} to stop pushing
	 */
	void setStateListener(Consumer<PrinterStateSnapshot> listener);
}
