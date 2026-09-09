package org.rbxslicer.model;

import java.nio.file.Path;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;

/**
 * Provides {@link ModelLibraryRegistryStore}, {@link ModelFavouritesStore} and
 * {@link ModelLibraryManager} as container-managed singletons.
 *
 * <p>The user directory is resolved from a system property rather than hardcoded, so a future
 * settings UI can point it elsewhere without touching this class:
 * <ul>
 * <li>{@code rbxslicer.userdir.models} — used directly if set
 * <li>{@code rbxslicer.userdir} — used directly if set (no subdirectory appended — see below)
 * <li>otherwise — {@code ~/.rbxslicer}
 * </ul>
 * Unlike the analogous resolvers in {@code rbxslicer-material}/{@code rbxslicer-printhead}/
 * {@code rbxslicer-printprofile}, {@code rbxslicer.userdir} is used verbatim with no
 * {@code models} subdirectory appended: those modules own a directory of loose per-item files,
 * while the default model library ("My Models", see
 * {@link ModelLibraryManager#DEFAULT_USER_LIBRARY_FILENAME}) is a single archive that must sit
 * as a sibling of {@code materials/} directly under {@code .rbxslicer}. Either property set to
 * the literal {@code "none"} disables the default-library bootstrap (bundled libraries only),
 * matching every current call site's {@code new ModelLibraryManager(store, favouritesStore)}.
 */
@Factory
public class ModelInjectFactory
{
	private static final String NONE = "none";

	private final ObjectMapper mapper = RbxmlibArchive.newObjectMapper();

	@Bean
	public ModelLibraryRegistryStore modelLibraryRegistryStore()
	{
		return new PreferencesModelLibraryRegistryStore(mapper);
	}

	@Bean
	public ModelFavouritesStore modelFavouritesStore()
	{
		return new PreferencesModelFavouritesStore(mapper);
	}

	@Bean
	public ModelLibraryManager modelLibraryManager(ModelLibraryRegistryStore registryStore, ModelFavouritesStore favouritesStore)
	{
		return new ModelLibraryManager(resolveUserDirectory(), registryStore, favouritesStore);
	}

	private static Path resolveUserDirectory()
	{
		String specific = System.getProperty("rbxslicer.userdir.models");
		if (specific != null)
			return NONE.equals(specific) ? null : Path.of(specific);

		String shared = System.getProperty("rbxslicer.userdir");
		if (shared != null)
			return NONE.equals(shared) ? null : Path.of(shared);

		return Path.of(System.getProperty("user.home"), ".rbxslicer");
	}
}
