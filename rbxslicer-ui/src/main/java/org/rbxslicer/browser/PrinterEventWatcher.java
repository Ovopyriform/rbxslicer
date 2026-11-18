package org.rbxslicer.browser;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.rbxslicer.printer.ConnectionStatus;
import org.rbxslicer.printer.manager.ConnectionType;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.printer.state.ReelState;
import org.rbxslicer.settings.NotificationPreferences;
import org.rbxslicer.settings.NotificationPreferences.Event;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Turns what the printers do into notifications: a printer losing (and getting back) its connection,
 * and a reel running low. Print and slice results are posted where they are known, by
 * {@link PrintJobCoordinator} and {@link ProjectCoordinator}.
 *
 * <p>Neither has an event of its own in {@code rbxslicer-printer}, so both are worked out by
 * comparing one report with the last: the printer set's change listener for the connection, and each
 * tracked printer's state tick for the reels. Both run on the printer manager's event thread; the
 * decision methods are synchronised so a test (or another thread) can drive them too. Virtual
 * printers are ignored — they have no connection to lose and no real reel to run out.
 *
 * <p>The first sighting of a printer never notifies: only a change from what was seen before does.
 */
@Singleton
public class PrinterEventWatcher
{
	private static final Logger LOGGER = LogManager.getLogger();

	/** The reel level, per metre, in the units the printer's EEPROM reports. */
	private static final float MM_PER_M = 1000f;

	/** One reel slot's last reading, to tell a refill or a new reel from the same one still draining. */
	private record ReelWatch(String filamentId, boolean armed)
	{
	}

	private final PrinterSubsystem subsystem;
	private final PrinterPanelCoordinator panelCoordinator;
	private final NotificationCoordinator notifications;
	private final NotificationPreferences preferences;
	/** Held so {@link #stop} removes the very listener {@link #start} added. */
	private final BiConsumer<RegisteredPrinter, PrinterState> stateListener = this::onPrinterState;

	/** Printer identity → the status last seen. */
	private final Map<String, ConnectionStatus> statuses = new HashMap<>();
	/** Identities that were told "lost connection" and have not been told "reconnected" yet. */
	private final Set<String> lostNoticed = new HashSet<>();
	/** {@code identity#slot} → the reel's last reading. */
	private final Map<String, ReelWatch> reels = new HashMap<>();

	@Inject
	public PrinterEventWatcher(PrinterSubsystem subsystem, PrinterPanelCoordinator panelCoordinator,
			NotificationCoordinator notifications, NotificationPreferences preferences)
	{
		this.subsystem = subsystem;
		this.panelCoordinator = panelCoordinator;
		this.notifications = notifications;
		this.preferences = preferences;
	}

	/** Subscribes to printer changes and state ticks. Call once, at app startup. */
	public void start()
	{
		subsystem.addPrinterChangeListener(this::onPrintersChanged);
		panelCoordinator.addPrinterStateListener(stateListener);
		LOGGER.info("PrinterEventWatcher started");
	}

	/** Unsubscribes from state ticks. Call on window close. */
	public void stop()
	{
		panelCoordinator.removePrinterStateListener(stateListener);
	}

	private void onPrintersChanged()
	{
		List<RegisteredPrinter> printers = subsystem.registeredPrinters();
		Set<String> present = new HashSet<>();
		for (RegisteredPrinter printer : printers)
		{
			present.add(printer.getIdentity());
			connectionSeen(printer.getIdentity(), PrinterJson.displayName(printer),
					printer.getType() == ConnectionType.VIRTUAL, printer.getStatus());
		}
		forgetAllBut(present);
	}

	private void onPrinterState(RegisteredPrinter printer, PrinterState state)
	{
		if (printer.getType() == ConnectionType.VIRTUAL)
			return;
		String name = PrinterJson.displayName(printer);
		reelSeen(printer.getIdentity(), name, 0, state.getReel0());
		reelSeen(printer.getIdentity(), name, 1, state.getReel1());
	}

	/**
	 * Records {@code status} for {@code identity} and posts "lost connection" when a printer that was
	 * connected no longer is, or "reconnected" when one that was reported lost is back.
	 */
	synchronized void connectionSeen(String identity, String name, boolean virtual, ConnectionStatus status)
	{
		if (virtual)
			return;
		ConnectionStatus previous = statuses.put(identity, status);
		if (previous == null || previous == status)
			return;

		if (previous == ConnectionStatus.CONNECTED)
		{
			lostNoticed.add(identity);
			notifications.post(Event.PRINTER_OFFLINE, "warning", null, "Lost connection",
					name + " is no longer connected.", name, identity, null);
		}
		else if (status == ConnectionStatus.CONNECTED && lostNoticed.remove(identity))
			notifications.post(Event.PRINTER_OFFLINE, "info", null, "Reconnected",
					name + " is connected again.", name, identity, null);
	}

	/** Forgets every printer not in {@code present} (one that was ejected), so a later one starts fresh. */
	synchronized void forgetAllBut(Set<String> present)
	{
		statuses.keySet().retainAll(present);
		lostNoticed.retainAll(present);
		reels.keySet().removeIf(key -> !present.contains(key.substring(0, key.lastIndexOf('#'))));
	}

	private void reelSeen(String identity, String printerName, int slot, ReelState reel)
	{
		if (reel == null)
			return;
		reelReading(identity, printerName, slot, reel.getFilamentId(), reel.getFriendlyName(),
				reel.getRemainingFilamentMm());
	}

	/**
	 * Posts "reel running low" once when a reel's reading is below the threshold, then not again until
	 * it has been above it or a different reel is fitted. A reading of 0 means "no reel / not read"
	 * and is ignored.
	 */
	synchronized void reelReading(String identity, String printerName, int slot, String filamentId,
			String reelName, float remainingMm)
	{
		String key = identity + "#" + slot;
		if (filamentId == null || filamentId.isBlank() || remainingMm <= 0)
		{
			reels.remove(key);
			return;
		}
		float thresholdMm = preferences.getReelLowThresholdM() * MM_PER_M;
		ReelWatch last = reels.get(key);
		boolean armed = last == null || !last.filamentId().equals(filamentId) || last.armed();
		if (remainingMm >= thresholdMm)
			armed = true;
		else if (armed)
		{
			armed = false;
			String label = reelName == null || reelName.isBlank() ? "Reel " + (slot + 1) : reelName;
			notifications.post(Event.REEL_LOW, "warning", "reel", "Reel running low",
					label + " has " + Math.round(remainingMm / MM_PER_M) + " m left.", printerName, identity, null);
		}
		reels.put(key, new ReelWatch(filamentId, armed));
	}
}
