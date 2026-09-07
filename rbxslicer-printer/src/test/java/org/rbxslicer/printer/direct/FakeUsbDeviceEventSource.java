package org.rbxslicer.printer.direct;

/**
 * Test double for {@link UsbDeviceEventSource} — records {@link #start}/{@link #stop} and lets a
 * test synchronously fire a device-change notification via {@link #fireEvent()}, with no real USB
 * hardware or JavaDoesUSB static state involved.
 */
class FakeUsbDeviceEventSource implements UsbDeviceEventSource
{
	private Runnable onDeviceChange;
	private boolean started;
	private boolean failOnStart;

	/** Makes the next {@link #start} throw, simulating native-access/platform failure. */
	void failOnStart()
	{
		this.failOnStart = true;
	}

	@Override
	public void start(Runnable onDeviceChange)
	{
		if (failOnStart)
			throw new RuntimeException("simulated USB event source start failure");

		this.onDeviceChange = onDeviceChange;
		this.started = true;
	}

	@Override
	public void stop()
	{
		this.started = false;
		this.onDeviceChange = null;
	}

	boolean isStarted()
	{
		return started;
	}

	/** Simulates a matching USB attach or detach event. No-op if not started. */
	void fireEvent()
	{
		if (onDeviceChange != null)
			onDeviceChange.run();
	}
}
