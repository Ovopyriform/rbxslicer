package org.rbxslicer.project.manager;

import java.util.List;

/**
 * Persists the set of known projects (per printer) across restarts.
 *
 * <p>Injected into {@link ProjectManager}; {@code null} disables persistence entirely — the same
 * convention {@code org.rbxslicer.printer.manager.RegisteredPrinterStore} uses.
 */
public interface ProjectRegistryStore {

	/** @return the project refs persisted from the previous session, or an empty list if none */
	List<PersistedProjectRef> load();

	/** Replaces the persisted set with {@code refs}. */
	void save(List<PersistedProjectRef> refs);
}
