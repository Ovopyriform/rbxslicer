package org.rbxslicer.project.manager;

import java.nio.file.Path;

/**
 * Lightweight listing entry for a project known to {@link ProjectManager} — enough to render a
 * printer's project list without loading the archive's model placements.
 */
public final class ProjectSummary {

	private final String printerId;
	private final Path path;
	private final String projectName;
	private final String lastModified;

	public ProjectSummary(String printerId, Path path, String projectName, String lastModified) {
		this.printerId = printerId;
		this.path = path;
		this.projectName = projectName;
		this.lastModified = lastModified;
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
