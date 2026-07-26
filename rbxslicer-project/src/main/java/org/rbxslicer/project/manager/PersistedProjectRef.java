package org.rbxslicer.project.manager;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Serializable snapshot of a {@link ProjectSummary} for {@link ProjectRegistryStore}.
 */
public final class PersistedProjectRef {

	private final String printerId;
	private final String path;
	private final String projectName;
	private final String lastModified;

	@JsonCreator
	public PersistedProjectRef(
			@JsonProperty("printerId") String printerId,
			@JsonProperty("path") String path,
			@JsonProperty("projectName") String projectName,
			@JsonProperty("lastModified") String lastModified) {
		this.printerId = printerId;
		this.path = path;
		this.projectName = projectName;
		this.lastModified = lastModified;
	}

	public String getPrinterId() { return printerId; }
	public String getPath() { return path; }
	public String getProjectName() { return projectName; }
	public String getLastModified() { return lastModified; }
}
