package org.rbxslicer.printer.direct;

/**
 * Notifies {@link UsbPrinterMonitor} that a matching USB device has been attached or detached, so
 * it can re-run its jSerialComm port scan.
 *
 * <p>Deliberately does not report <em>which</em> device changed or what its port path is — see
 * {@link JavaDoesUsbEventSource} for why. {@link UsbPrinterMonitor} treats every notification as
 * "something changed, rescan", never as "here is the device".
 */
interface UsbDeviceEventSource
{
	/**
	 * Registers {@code onDeviceChange} and begins watching for matching attach/detach events.
	 *
	 * <p>{@code onDeviceChange} may be invoked from a background thread owned by this event
	 * source, and must return immediately — it should only schedule work, never perform it
	 * inline. Called at most once per {@link UsbPrinterMonitor#start()}.
	 *
	 * @param onDeviceChange invoked once per matching attach or detach event
	 */
	void start(Runnable onDeviceChange);

	/** Deregisters and stops watching. Idempotent — safe to call even if {@link #start} never succeeded. */
	void stop();
}
