package org.rbxslicer.printer.direct;

import net.codecrete.usb.Usb;
import net.codecrete.usb.UsbDevice;

/**
 * {@link UsbDeviceEventSource} backed by JavaDoesUSB's {@link Usb} attach/detach notifications.
 *
 * <p>{@link Usb#setOnDeviceConnected}/{@link Usb#setOnDeviceDisconnected} are <b>static,
 * process-global, single-handler</b> registrations — not per-instance. Starting a second instance
 * of this class in the same JVM silently replaces the first's handlers. This is safe today because
 * {@code PrinterInjectFactory} provides exactly one {@code UsbPrinterMonitor} as a container
 * singleton; if that ever changes, this class must change with it.
 *
 * <p>JavaDoesUSB enumerates raw USB devices, not serial port paths — a {@link UsbDevice} carries
 * vendor/product/serial-number/product-name but no {@code /dev/tty*} or {@code COM*} path. This
 * class is therefore used purely as a trigger: it filters events down to the Robox VID/PID and
 * hands off to {@code onDeviceChange}, which re-runs the existing jSerialComm-based port scan to
 * actually resolve a port and its printer identity.
 */
final class JavaDoesUsbEventSource implements UsbDeviceEventSource
{
	@Override
	public void start(Runnable onDeviceChange)
	{
		Usb.setOnDeviceConnected(device -> notifyIfRobox(device, onDeviceChange));
		Usb.setOnDeviceDisconnected(device -> notifyIfRobox(device, onDeviceChange));
	}

	@Override
	public void stop()
	{
		Usb.setOnDeviceConnected(null);
		Usb.setOnDeviceDisconnected(null);
	}

	private static void notifyIfRobox(UsbDevice device, Runnable onDeviceChange)
	{
		if (device.getVendorId() == UsbPrinterMonitor.ROBOX_VID
				&& device.getProductId() == UsbPrinterMonitor.ROBOX_PID)
			onDeviceChange.run();
	}
}
