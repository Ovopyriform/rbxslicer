package org.rbxslicer.material;

import java.nio.file.Path;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;

/**
 * Provides {@link MaterialLibraryManager} and its {@link MaterialFavouritesStore} as
 * container-managed singletons.
 *
 * <p>The user-override directory is resolved from a system property rather than hardcoded, so a
 * future settings UI can point it elsewhere without touching this class:
 * <ul>
 * <li>{@code rbxslicer.userdir.materials} — used directly if set
 * <li>{@code rbxslicer.userdir} — {@code <value>/materials} if set
 * <li>otherwise — {@code ~/.rbxslicer/materials}
 * </ul>
 * Either property set to the literal {@code "none"} disables the user-override layer (bundled
 * defaults only), matching every current call site's {@code new MaterialLibraryManager(null)}.
 * This does <b>not</b> affect favourites — they are a separate, always-on persistence path (a
 * per-user preference, not a per-directory one), backed by {@link PreferencesMaterialFavouritesStore}.
 */
@Factory
public class MaterialInjectFactory
{
	private static final String NONE = "none";

	@Bean
	public MaterialFavouritesStore materialFavouritesStore()
	{
		return new PreferencesMaterialFavouritesStore();
	}

	@Bean
	public MaterialLibraryManager materialLibraryManager(MaterialFavouritesStore favouritesStore)
	{
		return new MaterialLibraryManager(resolveUserDirectory(), favouritesStore);
	}

	private static Path resolveUserDirectory()
	{
		String specific = System.getProperty("rbxslicer.userdir.materials");
		if (specific != null)
			return NONE.equals(specific) ? null : Path.of(specific);

		String shared = System.getProperty("rbxslicer.userdir");
		if (shared != null)
			return NONE.equals(shared) ? null : Path.of(shared, "materials");

		return Path.of(System.getProperty("user.home"), ".rbxslicer", "materials");
	}
}
