package org.rbxslicer.project.manager;

import java.nio.file.Path;
import java.util.UUID;

/**
 * Lightweight listing entry for a project known to {@link ProjectManager} — enough to render a
 * printer's project list without loading the archive's model placements.
 *
 * <p>{@link #getId()} is minted when the project first becomes known to the manager and survives
 * every re-save (the manager replaces the summary, carrying the id over). It is the stable handle
 * for a project's {@link ProjectSession} — a path can't be, since a new project has none until its
 * first save. It is not persisted: a fresh id is minted per run.
 */
public final class ProjectSummary {

	private final String id;
	private final String printerId;
	private final Path path;
	private final String projectName;
	private final String lastModified;

	public ProjectSummary(String printerId, Path path, String projectName, String lastModified) {
		this(UUID.randomUUID().toString(), printerId, path, projectName, lastModified);
	}

	public ProjectSummary(String id, String printerId, Path path, String projectName, String lastModified) {
		this.id = id;
		this.printerId = printerId;
		this.path = path;
		this.projectName = projectName;
		this.lastModified = lastModified;
	}

	/** @return stable per-run id of this project (see the class Javadoc) */
	public String getId() {
		return id;
	}

	/** @return identity ({@link org.rbxslicer.printer.manager.RegisteredPrinter#getIdentity()}) of the printer this project belongs to */
	public String getPrinterId() {
		return printerId;
	}

	/** @return path on the base filesystem to the {@code .rbxproj} archive */
	public Path getPath() {
		return path;
	}

	public String getProjectName() {
		return projectName;
	}

	/** @return ISO-8601 timestamp of the last save, as stored in {@code project.json} */
	public String getLastModified() {
		return lastModified;
	}
}
