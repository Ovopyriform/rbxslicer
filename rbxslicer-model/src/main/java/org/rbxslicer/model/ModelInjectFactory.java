package org.rbxslicer.model;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;

/**
 * Provides {@link ModelLibraryRegistryStore} — {@link ModelLibraryManager} itself is a
 * {@code @Singleton} taking that interface directly, so no bean method is needed for it.
 */
@Factory
public class ModelInjectFactory
{
	private final ObjectMapper mapper = new ObjectMapper();

	@Bean
	public ModelLibraryRegistryStore modelLibraryRegistryStore()
	{
		return new PreferencesModelLibraryRegistryStore(mapper);
	}
}
