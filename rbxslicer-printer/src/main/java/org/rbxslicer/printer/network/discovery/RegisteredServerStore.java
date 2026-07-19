package org.rbxslicer.printer.network.discovery;

import java.util.List;

/**
 * Persists the set of tracked Root servers across restarts.
 *
 * <p>Injected into {@link ServerManager}; {@code null} disables persistence entirely — the same
 * convention {@code MaterialLibraryManager}/{@code PrintHeadLibraryManager} use for "no user
 * overrides" (a {@code null} directory there).
 */
public interface RegisteredServerStore
{
	/** @return the Roots persisted from the previous session, or an empty list if none */
	List<PersistedServer> load();

	/** Replaces the persisted set with {@code servers}. */
	void save(List<PersistedServer> servers);
}
