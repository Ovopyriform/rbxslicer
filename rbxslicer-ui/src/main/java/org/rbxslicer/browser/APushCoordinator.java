package org.rbxslicer.browser;

import java.util.function.Consumer;

/**
 * Shared push-sink plumbing for the coordinators that patch state to the JS layer via
 * {@code BrowserPanel::pushStateUpdate} — {@link PrinterDiscoveryCoordinator},
 * {@link ProjectCoordinator}, {@link MonitorCoordinator}. Each subclass is still its own
 * {@code @jakarta.inject.Singleton}; this only removes the byte-identical field/setter every one
 * of them used to carry on its own.
 */
abstract class APushCoordinator
{
	/** Pushes a JSON state patch to the JS layer. No-op until {@link #setStateSink} is called. */
	private volatile Consumer<String> stateSink = json -> {};

	/**
	 * Wires the sink pushes go through — {@code BrowserPanel::pushStateUpdate}, set once the
	 * browser exists. Safe to call from any thread; {@code null} restores the no-op default.
	 */
	public void setStateSink(Consumer<String> stateSink)
	{
		this.stateSink = stateSink != null ? stateSink : (json -> {});
	}

	/** Pushes {@code json} through the current sink — a no-op before {@link #setStateSink}. */
	protected void push(String json)
	{
		stateSink.accept(json);
	}
}
