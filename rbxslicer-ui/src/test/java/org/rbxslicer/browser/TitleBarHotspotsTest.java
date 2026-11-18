package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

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
		hotspots.set(List.of(new TitleBarHotspots.Hotspot("notifications", 900, 5, 28, 28)));
	}

	@Test
	void aPressOnAHotspot_isRelayedToThePageWithItsId()
	{
		hotspots.pressed(910, 20);

		assertThat(pressed).containsExactly("notifications");
	}

	@Test
	void aPressElsewhereInTheStrip_isNotRelayed_soTheWindowStillDrags()
	{
		for (int x : new int[] { 300, 899, 928 }) // the far edge is outside
		{
			hotspots.pressed(x, 20);
			nanos.addAndGet(1_000_000_000L);
		}

		assertThat(pressed).isEmpty();
	}

	@Test
	void overAHotspot_theStripIsClientArea_andTitleBarAgainOnceTheMouseLeaves()
	{
		hotspots.moved(910, 20);
		verify(bar).forceHitTest(true);

		hotspots.moved(300, 20);
		verify(bar).forceHitTest(false);
	}

	@Test
	void movingWithinTheSameState_doesNotTouchTheTitleBarAgain()
	{
		hotspots.moved(300, 20);
		hotspots.moved(310, 20);
		verifyNoMoreInteractions(bar);

		hotspots.moved(905, 10);
		hotspots.moved(906, 11);
		hotspots.moved(907, 12);
		verify(bar).forceHitTest(true);
		verify(bar, never()).forceHitTest(false);
	}

	@Test
	void replacingTheHotspots_movesWhereAPressCounts()
	{
		hotspots.set(List.of(new TitleBarHotspots.Hotspot("notifications", 100, 5, 28, 28)));

		hotspots.pressed(910, 20);
		assertThat(pressed).isEmpty();
		nanos.addAndGet(1_000_000_000L);

		hotspots.pressed(110, 20);
		assertThat(pressed).containsExactly("notifications");
	}

	@Test
	void withNoHotspots_nothingIsRelayed()
	{
		hotspots.set(List.of());

		hotspots.pressed(910, 20);

		assertThat(pressed).isEmpty();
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
