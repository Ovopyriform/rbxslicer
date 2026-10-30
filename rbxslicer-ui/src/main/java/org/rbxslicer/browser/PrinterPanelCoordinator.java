package org.rbxslicer.browser;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.rbxslicer.material.MaterialLibraryManager;
import org.rbxslicer.printer.manager.PrinterSubsystem;
import org.rbxslicer.printer.manager.ReelMaterialEvent;
import org.rbxslicer.printer.manager.RegisteredPrinter;
import org.rbxslicer.printer.state.PrinterState;
import org.rbxslicer.settings.SettingsStore;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

/**
 * Bridges {@link PrinterSubsystem}'s registered-printer set to the JS layer: JSON mapping (see
 * {@link PrinterJson}), the panel's active-printer selection, and per-printer live-state
 * listeners. Split out of what used to be {@code PrinterDiscoveryCoordinator} — that class now
 * owns only the dialog-scoped Add Printer discovery session (see its own Javadoc); this class
 * owns everything the printers panel itself shows. {@link AppBridge}'s printer-panel handlers
 * call this class, never {@code PrinterSubsystem}/{@code PrinterManager} directly.
 *
 * <h3>App-lifetime vs. dialog-scoped</h3>
 * {@link #start()}/{@link #stop()} run once, for the app's whole lifetime, registering this
 * class's own push listeners against {@link PrinterSubsystem}. There is nothing dialog-scoped
 * here — that lives entirely in {@code PrinterDiscoveryCoordinator} now.
 *
 * <h3>Push</h3>
 * {@link #setStateSink} wires a {@code Consumer<String>} to {@code BrowserPanel#pushStateUpdate}
 * once the browser exists. {@link PrinterSubsystem#addPrinterChangeListener} pushes the affected
 * state slice (Rule B-6) — every registered printer reaches the UI without it ever polling.
 * Before the sink is wired, pushes are silently dropped; {@code CMD_GET_APP_STATE}'s handshake-time
 * hydration (see {@link AppBridge#handleGetAppState}) is what covers that gap, not a queue.
 * {@link #addPrinterStateListener} exposes each tracked printer's live-state tick to
 * {@link MonitorCoordinator}, which adds one more, dialog-scoped push slice of its own for the
 * Monitor idle status page — this class doesn't otherwise know that page exists (see that class's
 * own Javadoc for why it's a separate coordinator rather than more of this one).
 *
 * <h3>Active printer</h3>
 * {@link #activePrinterId()}/{@link #selectPrinter} own the printers panel's selection from the
 * JS layer's point of view — persisted via {@link SettingsStore} (Rule P-1), and pushed through to
 * {@link PrinterSubsystem#setActivePrinter} so {@code rbxslicer-printer}'s own polling cadence
 * (see {@code PrinterStatePollService}) can bias itself toward whichever printer is actually being
 * looked at. {@code PrinterSubsystem} is the one source of truth for the value itself — this class
 * holds no field of its own, only the JS-facing selection semantics (push/persist) and the 404
 * validation {@code PrinterSubsystem#setActivePrinter} deliberately skips. Unlike the coordinator
 * this was split from, there is no implicit re-pointing to {@code printers.get(0)} on every read:
 * the selection only changes on an explicit select or when the selected printer is ejected, in
 * which case the first remaining printer is selected (or {@code null} if none remain) — see
 * {@link #onPrinterSetChanged()}'s own Javadoc, which also covers auto-selecting a sole printer
 * when nothing is selected. {@code ProjectCoordinator} is the one real
 * {@link #addActivePrinterListener} subscriber, keeping the active printer's project list in sync
 * without this class knowing anything about projects.
 *
 * <h3>Threading</h3>
 * Callback registration (this class's own methods) always runs on {@code AppBridge}'s
 * {@code printer-io} thread, so no synchronization is needed here beyond what
 * {@link PrinterSubsystem} already does internally. The few methods below that read-then-write
 * {@link #activePrinterId()} are {@code synchronized} against each other for the same reason
 * {@link PrinterSubsystem#probe} is — a concurrent printer-set change reconciling the active id
 * must not race an explicit {@link #selectPrinter} call.
 */
@Singleton
public class PrinterPanelCoordinator extends APushCoordinator
{
	private static final Logger LOGGER = LogManager.getLogger();
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final PrinterSubsystem subsystem;
	private final SettingsStore settingsStore;

	private final Runnable onPrinterManagerChanged = this::pushPrinters;

	/** Pushes a reel-created/overridden material to the UI as a one-off notice — see {@link #pushMaterialNotice}. */
	private final Consumer<ReelMaterialEvent> onReelMaterial = this::pushMaterialNotice;

	/** Distinguishes one {@code materialNotice} from the next, since two can be otherwise identical. */
	private final AtomicLong materialNoticeSeq = new AtomicLong();

	private final List<Runnable> activePrinterListeners = new CopyOnWriteArrayList<>();

	/** Notified on every tracked printer's live {@link PrinterState} tick — see
	 *  {@link #addPrinterStateListener}. */
	private final List<BiConsumer<RegisteredPrinter, PrinterState>> printerStateListeners =
		new CopyOnWriteArrayList<>();

	/** One {@link PrinterState} listener per tracked printer, so {@link #pushPrinters} picks up
	 *  live status without polling — see {@link #reconcileStateListeners}. Keyed by identity
	 *  ({@code RegisteredPrinter} has no {@code equals}/{@code hashCode} override, same reasoning
	 *  {@code ProjectManager}'s own identity-keyed live-project map uses). Guarded by this
	 *  instance's monitor. */
	private final Map<RegisteredPrinter, Consumer<PrinterState>> stateListeners = new IdentityHashMap<>();

	/** The last {@code printers}+{@code activePrinterId} actually pushed, as one concatenated key —
	 *  {@link #pushPrinters} pushes only when this differs, since {@code PrinterStatePollService}
	 *  ticks every connected printer roughly once a second and most ticks change nothing
	 *  {@link PrinterJson} serializes (a degree of temperature drift, say). Keeping both halves in
	 *  one dedup key (rather than the printers array alone) is what makes an {@code activePrinterId}
	 *  -only change — e.g. {@link #onPrinterSetChanged()}'s ejected-selection fallback — still reach
	 *  the JS layer even when the printers array itself is byte-identical to the last push. */
	private String lastPushedKey;

	/** Each tracked printer's own last-serialized {@link PrinterJson#printerSummaryJson} — lets
	 *  {@link #onPrinterStateTick} decide a single printer's tick changed nothing without
	 *  re-serializing every other tracked printer to find out (see that method's own Javadoc).
	 *  Keyed by identity, same reasoning as {@link #stateListeners}. Guarded by this instance's
	 *  monitor. */
	private final Map<RegisteredPrinter, String> lastPrinterSummaryJson = new IdentityHashMap<>();

	/** Resolves a reel material's full length for the reel card's remaining bar; may be {@code null}. */
	private final MaterialLibraryManager materials;

	@Inject
	public PrinterPanelCoordinator(PrinterSubsystem subsystem, SettingsStore settingsStore,
			MaterialLibraryManager materials)
	{
		this.materials = materials;
		this.subsystem = subsystem;
		this.settingsStore = settingsStore;
		subsystem.setActivePrinter(settingsStore.getActivePrinterId());
	}

	// -------------------------------------------------------------------------
	// App lifetime
	// -------------------------------------------------------------------------

	/** Registers this class's push listener against {@link PrinterSubsystem}. Does not start the
	 *  subsystem itself — {@code PrinterDiscoveryCoordinator#start()} owns that, since exactly one
	 *  caller must. */
	public void start()
	{
		subsystem.addPrinterChangeListener(onPrinterManagerChanged);
		subsystem.addReelMaterialListener(onReelMaterial);
		LOGGER.info("PrinterPanelCoordinator started");
	}

	/** Unregisters this class's push listener and every per-printer state listener. Does not stop
	 *  the subsystem itself — see {@link #start()}'s own note. */
	public synchronized void stop()
	{
		subsystem.removePrinterChangeListener(onPrinterManagerChanged);
		subsystem.removeReelMaterialListener(onReelMaterial);
		for (Map.Entry<RegisteredPrinter, Consumer<PrinterState>> entry : stateListeners.entrySet())
			entry.getKey().removeStateListener(entry.getValue());
		stateListeners.clear();
		lastPrinterSummaryJson.clear();
		LOGGER.info("PrinterPanelCoordinator stopped");
	}

	// -------------------------------------------------------------------------
	// Removal ("eject")
	// -------------------------------------------------------------------------

	/**
	 * Removes a tracked printer entirely — see {@link PrinterSubsystem#removePrinter}. The
	 * printers panel itself updates via the existing {@link #pushPrinters} listener, same as every
	 * other printer-set change; this response is only the caller's own confirmation.
	 *
	 * @throws NoSuchElementException  if {@code identity} isn't currently tracked
	 * @throws IllegalArgumentException if the printer is USB (see {@link PrinterSubsystem#removePrinter})
	 */
	public ObjectNode removePrinter(String identity)
	{
		RegisteredPrinter printer = findByIdentity(identity)
				.orElseThrow(() -> new NoSuchElementException("Unknown printer: " + identity));
		subsystem.removePrinter(printer);
		ObjectNode response = MAPPER.createObjectNode();
		response.set("printers", printersArrayJson());
		return response;
	}

	/**
	 * Registers a listener notified on every tracked printer's live {@link PrinterState} tick —
	 * {@link MonitorCoordinator} is the one real subscriber, deciding for itself whether the ticked
	 * printer is the one its Monitor page is currently watching. Called synchronously on whatever
	 * thread the tick fired on, same convention as {@link #addActivePrinterListener}.
	 */
	public void addPrinterStateListener(BiConsumer<RegisteredPrinter, PrinterState> listener)
	{
		printerStateListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addPrinterStateListener}. */
	public void removePrinterStateListener(BiConsumer<RegisteredPrinter, PrinterState> listener)
	{
		printerStateListeners.remove(listener);
	}

	// -------------------------------------------------------------------------
	// Active printer
	// -------------------------------------------------------------------------

	/**
	 * @return the printers panel's current selection, or {@code null} if nothing is selected —
	 *         delegates to {@link PrinterSubsystem#activePrinterId()}, the source of truth (see
	 *         class Javadoc's "Active printer" section)
	 */
	public synchronized String activePrinterId()
	{
		return subsystem.activePrinterId();
	}

	/** @return the selected printer, or empty if nothing is selected or the selection is stale */
	public synchronized Optional<RegisteredPrinter> activePrinter()
	{
		return findByIdentity(subsystem.activePrinterId());
	}

	/**
	 * Selects a printer in the panel. Pushes the new {@code activePrinterId} to the JS layer (see
	 * {@link #setActivePrinterIdInternal}) — matching {@link BridgeContract#CMD_SET_ACTIVE_PRINTER}'s
	 * contract that the selection reaches every mounted component via {@code PUSH_STATE_UPDATE}.
	 *
	 * @throws NoSuchElementException if {@code identity} isn't currently tracked
	 */
	public synchronized void selectPrinter(String identity)
	{
		if (findByIdentity(identity).isEmpty())
			throw new NoSuchElementException("Unknown printer: " + identity);
		setActivePrinterIdInternal(identity);
	}

	/**
	 * Registers a listener notified whenever {@link #activePrinterId()} actually changes — by
	 * {@link #selectPrinter} or by {@link #onPrinterSetChanged()}'s own fallback. Called
	 * synchronously on whatever thread the change happened on, same convention as
	 * {@link PrinterSubsystem#addPrinterChangeListener}.
	 */
	public void addActivePrinterListener(Runnable listener)
	{
		activePrinterListeners.add(listener);
	}

	/** Removes a listener registered via {@link #addActivePrinterListener}. */
	public void removeActivePrinterListener(Runnable listener)
	{
		activePrinterListeners.remove(listener);
	}

	/**
	 * Reconciles the selection against the current tracked set — called from {@link #pushPrinters}
	 * on every printer-set change. A selection that went stale (the selected printer was ejected)
	 * falls back to the first remaining printer, or {@code null} if none remain. A never-set
	 * selection stays {@code null} until something explicitly selects a printer (S3 — "no printer
	 * selected" is a real, persisted state), with one convenience exception: if nothing is
	 * selected and exactly one printer is tracked, that printer is auto-selected.
	 */
	private void onPrinterSetChanged()
	{
		List<RegisteredPrinter> printers = subsystem.registeredPrinters();
		String activePrinterId = subsystem.activePrinterId();

		if (activePrinterId != null && findByIdentity(activePrinterId).isPresent())
			return;

		if (activePrinterId == null && printers.size() == 1)
			setActivePrinterIdInternal(printers.get(0).getIdentity(), false);
		else if (activePrinterId != null)
			setActivePrinterIdInternal(printers.isEmpty() ? null : printers.get(0).getIdentity(), false);
	}

	private void setActivePrinterIdInternal(String identity)
	{
		setActivePrinterIdInternal(identity, true);
	}

	/**
	 * @param push whether a resulting change should push its own standalone {@code
	 *             activePrinterId} patch. {@link #onPrinterSetChanged} passes {@code false} — it
	 *             runs from inside {@link #pushPrinters}, which already sends one unified {@code
	 *             printers}+{@code activePrinterId} patch right after this runs, so a standalone
	 *             patch here would just be a redundant, out-of-order partial state the JS layer
	 *             would briefly apply first (an ejected printer's card would still be in that stale
	 *             {@code printers} array when this patch landed).
	 */
	private void setActivePrinterIdInternal(String identity, boolean push)
	{
		if (Objects.equals(subsystem.activePrinterId(), identity))
			return;

		subsystem.setActivePrinter(identity);
		settingsStore.setActivePrinterId(identity);

		if (push)
		{
			ObjectNode patch = MAPPER.createObjectNode();
			patch.put("activePrinterId", identity);
			push(patch.toString());
		}

		for (Runnable listener : activePrinterListeners)
			listener.run();
	}

	/** Package-private so {@link MonitorCoordinator} can resolve identities the same way this
	 *  class does, and so {@code PrinterDiscoveryCoordinator} can look up a printer without a
	 *  second copy of this lookup. */
	Optional<RegisteredPrinter> findByIdentity(String identity)
	{
		return subsystem.registeredPrinters().stream()
				.filter(p -> p.getIdentity().equals(identity))
				.findFirst();
	}

	// -------------------------------------------------------------------------
	// Snapshots
	// -------------------------------------------------------------------------

	/** The registered-printers panel's data. */
	public ArrayNode printersArrayJson()
	{
		return PrinterJson.printersArray(subsystem.registeredPrinters());
	}

	// -------------------------------------------------------------------------
	// Push callbacks
	// -------------------------------------------------------------------------

	/**
	 * Fires on add/remove, on any tracked printer's connection status change (see
	 * {@link PrinterSubsystem#addPrinterChangeListener}'s own Javadoc), and on any tracked
	 * printer's live {@link PrinterState} change (see {@link #reconcileStateListeners}) —
	 * synchronously on whatever thread the change happened on. Also reconciles the active
	 * selection ({@link #onPrinterSetChanged()}), so an ejected printer that happened to be
	 * selected is never left dangling. Skips the push only when both the serialized {@code
	 * printers} array and {@code activePrinterId} are identical to the last push (see
	 * {@link #lastPushedKey}) — comparing both, not just the array, is what fixed the bug where an
	 * {@code activePrinterId}-only change (the ejected-selection fallback landing on an otherwise
	 * unchanged printer set) was silently swallowed.
	 */
	private synchronized void pushPrinters()
	{
		onPrinterSetChanged();
		reconcileStateListeners();

		String activePrinterId = subsystem.activePrinterId();
		ArrayNode printers = printersArrayJson();
		String pushedKey = activePrinterId + " " + printers;
		if (pushedKey.equals(lastPushedKey))
			return;
		lastPushedKey = pushedKey;

		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("printers", printers);
		patch.put("activePrinterId", activePrinterId);
		push(patch.toString());
	}

	/**
	 * Pushes {@code materialNotice} — a reel's EEPROM just added a material to the library (see
	 * {@link ReelMaterialEvent}). Carries a {@code seq} so the UI can tell a new notice from the
	 * one it already showed; the UI shows it as an OK-only dialog and refreshes the Materials list.
	 */
	private void pushMaterialNotice(ReelMaterialEvent event)
	{
		String printerName = findByIdentity(event.printerIdentity())
				.map(p -> PrinterJson.resolveName(p.getDiscoveredPrinter(), p.getDefinition(), p.getIdentity()))
				.orElse(event.printerIdentity());

		ObjectNode notice = MAPPER.createObjectNode()
				.put("seq", materialNoticeSeq.incrementAndGet())
				.put("kind", event.kind().name())
				.put("materialId", event.materialId())
				.put("materialName", event.materialName())
				.put("printerName", printerName)
				.put("reelNumber", event.reelNumber());
		ObjectNode patch = MAPPER.createObjectNode();
		patch.set("materialNotice", notice);
		push(patch.toString());
	}

	/**
	 * Fires on one tracked printer's live {@link PrinterState} tick (see
	 * {@link #reconcileStateListeners}). Cheap-checks just {@code p}'s own serialized summary
	 * against what was last pushed for it before falling through to a full {@link #pushPrinters()}
	 * rebuild — a single printer's tick, as is typical, changes nothing
	 * {@link PrinterJson#printerSummaryJson} reports for it (a degree of temperature drift, say),
	 * so most ticks now cost one printer's serialization instead of re-serializing every tracked
	 * printer just to find that out.
	 */
	private synchronized void onPrinterStateTick(RegisteredPrinter p)
	{
		String summary = PrinterJson.printerSummaryJson(p, materials).toString();
		if (summary.equals(lastPrinterSummaryJson.put(p, summary)))
			return;
		pushPrinters();
	}

	/**
	 * Attaches a {@link PrinterState} listener to every currently-tracked printer that doesn't
	 * already have one, and detaches any listener whose printer is no longer tracked. Called from
	 * {@link #pushPrinters}, so it runs on every printer-set change, not on a timer.
	 */
	private void reconcileStateListeners()
	{
		List<RegisteredPrinter> current = subsystem.registeredPrinters();

		Iterator<Map.Entry<RegisteredPrinter, Consumer<PrinterState>>> it = stateListeners.entrySet().iterator();
		while (it.hasNext())
		{
			// Read key/value into locals before it.remove() — IdentityHashMap's entry iterator
			// hands back a live view onto the slot, so touching entry.getKey()/getValue() after
			// removal throws IllegalStateException("Entry was removed").
			Map.Entry<RegisteredPrinter, Consumer<PrinterState>> entry = it.next();
			RegisteredPrinter printer = entry.getKey();
			Consumer<PrinterState> listener = entry.getValue();
			if (current.contains(printer))
				continue;

			printer.removeStateListener(listener);
			it.remove();
			lastPrinterSummaryJson.remove(printer);
		}

		for (RegisteredPrinter p : current)
		{
			if (!stateListeners.containsKey(p))
			{
				Consumer<PrinterState> listener = state ->
				{
					onPrinterStateTick(p);
					for (BiConsumer<RegisteredPrinter, PrinterState> l : printerStateListeners)
						l.accept(p, state);
				};
				p.addStateListener(listener);
				stateListeners.put(p, listener);
			}
		}
	}
}
