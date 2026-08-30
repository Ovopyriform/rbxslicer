package org.rbxslicer.printhead;

import java.nio.file.Path;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;

/**
 * Provides {@link PrintHeadLibraryManager} as a container-managed singleton.
 *
 * <p>The user-override directory is resolved from a system property rather than hardcoded, so a
 * future settings UI can point it elsewhere without touching this class:
 * <ul>
 * <li>{@code rbxslicer.userdir.printheads} — used directly if set
 * <li>{@code rbxslicer.userdir} — {@code <value>/printheads} if set
 * <li>otherwise — {@code ~/.rbxslicer/printheads}
 * </ul>
 * Either property set to the literal {@code "none"} disables the user-override layer (bundled
 * defaults only), matching every current call site's {@code new PrintHeadLibraryManager(null)}.
 */
@Factory
public class PrintHeadInjectFactory
{
	private static final String NONE = "none";

	@Bean
	public PrintHeadLibraryManager printHeadLibraryManager()
	{
		return new PrintHeadLibraryManager(resolveUserDirectory());
	}

	private static Path resolveUserDirectory()
	{
		String specific = System.getProperty("rbxslicer.userdir.printheads");
		if (specific != null)
			return NONE.equals(specific) ? null : Path.of(specific);

		String shared = System.getProperty("rbxslicer.userdir");
		if (shared != null)
			return NONE.equals(shared) ? null : Path.of(shared, "printheads");

		return Path.of(System.getProperty("user.home"), ".rbxslicer", "printheads");
	}
}
