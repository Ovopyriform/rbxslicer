package org.rbxslicer.browser;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Set;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.settings.NotificationPreferences;
import org.rbxslicer.settings.NotificationPreferences.Event;

class PrinterEventWatcherTest
{
	private static final String ID = "printer-1";
	private static final String NAME = "RBX-01";

	private Preferences node;
	private NotificationCoordinator notifications;
	private PrinterEventWatcher watcher;

	@BeforeEach
	void setUp()
	{
		node = Preferences.userRoot().node("/org/rbxslicer/watcher-test-" + System.nanoTime());
		notifications = mock(NotificationCoordinator.class);
		watcher = new PrinterEventWatcher(mock(PrinterSubsystem.class), mock(PrinterPanelCoordinator.class),
				notifications, new NotificationPreferences(node));
	}

	@AfterEach
	void tearDown() throws BackingStoreException
	{
		node.removeNode();
	}

	private void connection(ConnectionStatus status)
	{
		watcher.connectionSeen(ID, NAME, false, status);
	}

	private void reel(String filament, float mm)
	{
		watcher.reelReading(ID, NAME, 0, filament, "Atomic Black", mm);
	}

	private void verifyLost(int times)
	{
		verify(notifications, times(times)).post(eq(Event.PRINTER_OFFLINE), eq("warning"), any(),
				eq("Lost connection"), anyString(), eq(NAME), eq(ID), isNull());
	}

	private void verifyReconnected(int times)
	{
		verify(notifications, times(times)).post(eq(Event.PRINTER_OFFLINE), eq("info"), any(),
				eq("Reconnected"), anyString(), eq(NAME), eq(ID), isNull());
	}

	private void verifyReelLow(int times)
	{
		verify(notifications, times(times)).post(eq(Event.REEL_LOW), eq("warning"), eq("reel"),
				eq("Reel running low"), anyString(), eq(NAME), eq(ID), isNull());
	}

	@Test
	void theFirstSightingOfAPrinter_neverNotifies()
	{
		connection(ConnectionStatus.DISCONNECTED);
		connection(ConnectionStatus.CONNECTING);
		connection(ConnectionStatus.CONNECTED); // not a reconnect: it was never reported lost

		verifyNoInteractions(notifications);
	}

	@Test
	void aConnectedPrinterGoingOffline_notifiesOnce_andItsReturnNotifiesOnce()
	{
		connection(ConnectionStatus.CONNECTED);

		connection(ConnectionStatus.DISCONNECTED);
		connection(ConnectionStatus.DISCONNECTED);
		verifyLost(1);

		connection(ConnectionStatus.CONNECTING);
		connection(ConnectionStatus.CONNECTED);
		verifyReconnected(1);
		verifyLost(1);
	}

	@Test
	void aVirtualPrinter_hasNoConnectionToLose()
	{
		watcher.connectionSeen(ID, NAME, true, ConnectionStatus.CONNECTED);
		watcher.connectionSeen(ID, NAME, true, ConnectionStatus.DISCONNECTED);

		verifyNoInteractions(notifications);
	}

	@Test
	void anEjectedPrinter_isForgotten_soItsReturnStartsFresh()
	{
		connection(ConnectionStatus.CONNECTED);
		watcher.forgetAllBut(Set.of());

		connection(ConnectionStatus.DISCONNECTED); // a first sighting again
		connection(ConnectionStatus.CONNECTED);

		verifyNoInteractions(notifications);
	}

	@Test
	void aReelDroppingBelowTheThreshold_notifiesOnce()
	{
		reel("RBX-PLA-1", 50_000);
		reel("RBX-PLA-1", 19_000);
		reel("RBX-PLA-1", 18_000);
		reel("RBX-PLA-1", 5_000);

		verifyReelLow(1);
	}

	@Test
	void aRefilledReel_warnsAgainWhenItRunsLowAgain()
	{
		reel("RBX-PLA-1", 15_000);
		reel("RBX-PLA-1", 60_000);
		reel("RBX-PLA-1", 10_000);

		verifyReelLow(2);
	}

	@Test
	void aDifferentReelFitted_isWatchedFromScratch()
	{
		reel("RBX-PLA-1", 15_000);
		reel("RBX-PETG-2", 12_000);

		verifyReelLow(2);
	}

	@Test
	void aReadingOfZero_meansNoReelOrNotRead_andIsIgnored()
	{
		reel("RBX-PLA-1", 0);
		reel("", 10_000);

		verify(notifications, never()).post(eq(Event.REEL_LOW), any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	void theThreshold_followsThePreference()
	{
		new NotificationPreferences(node).apply(java.util.Map.of(NotificationPreferences.REEL_LOW_THRESHOLD_M, 100));

		reel("RBX-PLA-1", 90_000);

		verifyReelLow(1);
	}
}
