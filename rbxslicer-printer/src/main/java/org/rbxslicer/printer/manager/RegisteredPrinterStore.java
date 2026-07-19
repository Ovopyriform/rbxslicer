package org.rbxslicer.printer.manager;

import java.util.List;

/**
 * Persists the set of tracked printers across restarts.
 *
 * <p>Injected into {@link PrinterManager}; {@code null} disables persistence entirely — the same
 * convention {@code MaterialLibraryManager}/{@code PrintHeadLibraryManager} use for "no user
 * overrides" (a {@code null} directory there).
 */
public interface RegisteredPrinterStore
{
	/** @return the printers persisted from the previous session, or an empty list if none */
	List<PersistedPrinter> load();

	/** Replaces the persisted set with {@code printers}. */
	void save(List<PersistedPrinter> printers);
}
