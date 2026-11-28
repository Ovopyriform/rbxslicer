package org.rbxslicer.browser;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import com.jetbrains.WindowDecorations.CustomTitleBar;

/**
 * The clickable parts of the page that sit inside the custom title bar strip (Rule J-10), and what
 * the shell does when the pointer is over, or presses, one of them.
 *
 * <p>JBR covers the strip with a native view that takes every mouse event there and hands it to AWT;
 * the browser, a native view underneath, never sees a press or even a hover in it. So the page cannot
 * act on its own clicks in the strip. Instead it reports where its clickable parts are ({@link
 * BridgeContract#CMD_SET_TITLE_BAR_HOTSPOTS}), AWT reports where the mouse is, and a press that lands
 * on a reported part is sent back to the page ({@link BridgeContract#PUSH_TITLE_BAR_PRESS}) to act on.
 * While the pointer is over a part the strip is also marked client area, so a press does not start a
 * native window drag or a double-click zoom; everywhere else in the strip it stays a title bar, and a
 * press there is relayed as {@link #STRIP}. JBR resets the hit test to "title bar" at the start of every
 * mouse event, so "client area" has to be said again on each one, not just when the pointer arrives.
 *
 * <p>Coordinates are CSS pixels from the browser's top-left, which equal AWT points here (no page
 * zoom). Mouse methods are called on the EDT.
 */
final class TitleBarHotspots
{
	/** A rectangle of the page, in CSS pixels from its top-left, that wants clicks. */
	record Hotspot(String id, double x, double y, double width, double height)
	{
		boolean contains(double px, double py)
		{
			return px >= x && px < x + width && py >= y && py < y + height;
		}
	}

	/** The id relayed for a press in the strip that is on no hotspot; the page closes its pop-overs. */
	static final String STRIP = "titlebar";

	/**
	 * One physical press reaches AWT twice, a couple of milliseconds apart (seen on macOS: the native
	 * title bar view and the content view both forward it), which would open the pop-over and close it
	 * again at once. A second press this soon after the last is the same one.
	 */
	private static final long SAME_PRESS_NANOS = 50_000_000L;

	private final CustomTitleBar titleBar;
	private final Consumer<String> onPress;
	private final LongSupplier nanoClock;
	private volatile List<Hotspot> hotspots = List.of();
	private long lastPressNanos;
	private boolean anyPress;

	/**
	 * @param titleBar the frame's custom title bar
	 * @param onPress  told the id of a hotspot a press landed on
	 */
	TitleBarHotspots(CustomTitleBar titleBar, Consumer<String> onPress)
	{
		this(titleBar, onPress, System::nanoTime);
	}

	TitleBarHotspots(CustomTitleBar titleBar, Consumer<String> onPress, LongSupplier nanoClock)
	{
		this.titleBar = titleBar;
		this.onPress = onPress;
		this.nanoClock = nanoClock;
	}

	/** Replaces the reported hotspots. Safe from any thread. */
	void set(List<Hotspot> hotspots)
	{
		this.hotspots = List.copyOf(hotspots);
	}

	/**
	 * A mouse event arrived at {@code (x, y)}: if that is on a hotspot, mark it client area for this event.
	 * Call for every mouse event, whatever its kind or button.
	 */
	void moved(double x, double y)
	{
		if (find(x, y) != null)
			titleBar.forceHitTest(true);
	}

	/** The primary button went down at {@code (x, y)}: if that is in the strip, tell the page what it hit. */
	void pressed(double x, double y)
	{
		moved(x, y); // before the repeat check: the second copy resets the hit test too
		long now = nanoClock.getAsLong();
		if (anyPress && now - lastPressNanos < SAME_PRESS_NANOS)
			return;
		anyPress = true;
		lastPressNanos = now;
		Hotspot hit = find(x, y);
		if (hit != null)
			onPress.accept(hit.id());
		else if (y >= 0 && y < titleBar.getHeight())
			onPress.accept(STRIP);
	}

	private Hotspot find(double x, double y)
	{
		for (Hotspot h : hotspots)
			if (h.contains(x, y))
				return h;
		return null;
	}
}
