package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.jetbrains.WindowDecorations.CustomTitleBar;

/**
 * What the shell does about the page's clickable parts of the title bar strip: a press on one is relayed
 * to the page, and the strip is client area only while the pointer is over one, so the rest of it keeps
 * dragging the window natively.
 */
class TitleBarHotspotsTest
{
	private final CustomTitleBar bar = mock(CustomTitleBar.class);
	private final List<String> pressed = new ArrayList<>();
	private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
	private final TitleBarHotspots hotspots = new TitleBarHotspots(bar, pressed::add, nanos::get);

	{
		when(bar.getHeight()).thenReturn(38f);
		hotspots.set(List.of(new TitleBarHotspots.Hotspot("notifications", 900, 5, 28, 28)));
	}

	@Test
	void aPressOnAHotspot_isRelayedToThePageWithItsId()
	{
		hotspots.pressed(910, 20);

		assertThat(pressed).containsExactly("notifications");
	}

	@Test
	void aPressElsewhereInTheStrip_isRelayedAsTheStrip_andLeavesTheWindowDraggable()
	{
		for (int x : new int[] { 300, 899, 928 }) // the far edge is outside
		{
			hotspots.pressed(x, 20);
			nanos.addAndGet(1_000_000_000L);
		}

		assertThat(pressed).containsExactly("titlebar", "titlebar", "titlebar");
		verify(bar, never()).forceHitTest(true);
	}

	@Test
	void aPressBelowTheStrip_isNotRelayed_thePageHearsThatItself()
	{
		hotspots.pressed(300, 38);

		assertThat(pressed).isEmpty();
	}

	/** JBR forgets the answer after each mouse event, so one missed event lets the window drag or zoom. */
	@Test
	void overAHotspot_everyMouseEventKeepsTheStripClientArea()
	{
		hotspots.moved(905, 10);
		hotspots.moved(906, 11);
		hotspots.pressed(906, 11);
		nanos.addAndGet(2_000_000L);
		hotspots.pressed(906, 11); // AWT's second copy of the same press

		verify(bar, times(4)).forceHitTest(true);
	}

	@Test
	void offAHotspot_theStripIsLeftAsATitleBar()
	{
		hotspots.moved(905, 10);
		clearInvocations(bar);

		hotspots.moved(300, 20);

		verify(bar, never()).forceHitTest(true);
	}

	@Test
	void replacingTheHotspots_movesWhereAPressCounts()
	{
		hotspots.set(List.of(new TitleBarHotspots.Hotspot("notifications", 100, 5, 28, 28)));

		hotspots.pressed(910, 20);
		assertThat(pressed).containsExactly("titlebar");
		pressed.clear();
		nanos.addAndGet(1_000_000_000L);

		hotspots.pressed(110, 20);
		assertThat(pressed).containsExactly("notifications");
	}

	@Test
	void withNoHotspots_thePressIsJustOnTheStrip()
	{
		hotspots.set(List.of());

		hotspots.pressed(910, 20);

		assertThat(pressed).containsExactly("titlebar");
	}

	@Test
	void theSamePressArrivingTwiceFromAwt_isRelayedOnce_otherwiseThePopoverOpensAndShutsAtOnce()
	{
		hotspots.pressed(910, 20);
		nanos.addAndGet(2_000_000L); // 2 ms later, as seen on macOS
		hotspots.pressed(910, 20);

		assertThat(pressed).containsExactly("notifications");
	}

	@Test
	void aSecondClickAMomentLater_isARealOne()
	{
		hotspots.pressed(910, 20);
		nanos.addAndGet(300_000_000L);
		hotspots.pressed(910, 20);

		assertThat(pressed).containsExactly("notifications", "notifications");
	}
}
