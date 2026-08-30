package org.rbxslicer.project.manager;

import java.nio.file.Path;

import org.rbxslicer.project.RbxprojReader;
import org.rbxslicer.project.api.IProjectFactory;
import org.rbxslicer.project.api.IProjectReader;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.avaje.inject.Bean;
import io.avaje.inject.Factory;

/**
 * Provides the {@code rbxslicer-project} collaborators that take an {@link ObjectMapper} or a
 * {@link Path} and so can't be plain {@code @Singleton} classes.
 */
@Factory
public class ProjectInjectFactory
{
	private final ObjectMapper mapper = new ObjectMapper();

	@Bean
	public ProjectRegistryStore projectRegistryStore()
	{
		return new PreferencesProjectRegistryStore(mapper);
	}

	/**
	 * {@link RbxprojReader#readGcode} writes its output file into this directory; every other
	 * {@code IProjectReader} method ignores it. Resolved from {@code rbxslicer.tempdir} if set,
	 * otherwise {@code <java.io.tmpdir>/rbxslicer}.
	 */
	@Bean
	public IProjectReader projectReader(IProjectFactory projectFactory)
	{
		return new RbxprojReader(projectFactory, resolveTempDirectory());
	}

	private static Path resolveTempDirectory()
	{
		String configured = System.getProperty("rbxslicer.tempdir");
		if (configured != null)
			return Path.of(configured);

		return Path.of(System.getProperty("java.io.tmpdir"), "rbxslicer");
	}
}
