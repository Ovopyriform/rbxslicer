package org.rbxslicer.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Immutable value object for a single model's catalog metadata, as stored in a {@code .rbxmlib}
 * archive's {@code manifest.json} ({@link RbxmlibManifest}). The model's own bytes are stored
 * separately, at {@code models/<id>/<originalFileName>} inside the archive — see
 * {@link RbxmlibArchive}.
 *
 * <p>JSON field names are a stable wire contract; renaming a field is a breaking change for
 * every bundled and user archive. Mesh content is stored opaquely — this module does not parse
 * geometry, so there is no vertex/face count or format-specific validation here, only the file's
 * declared {@link #getFormat()} extension and size.
 *
 * <p>{@code mutable} is deliberately not a field here: whether a model is user-editable is
 * derived from its load source (bundled archive vs. user archive) by {@link ModelLibraryManager},
 * not from any convention in {@link #getId()}.
 */
public final class RbxModel
{
	private final String id;
	private final String originalFileName;
	private final String displayName;
	private final String description;
	private final List<String> categories;
	private final String format;
	private final long fileSizeBytes;

	/** ISO-8601 instant string ({@code Instant.toString()}); for a bundled model this reflects
	 *  seed-build time, not a meaningful user action. */
	private final String dateAdded;

	/** Archive-relative path to the thumbnail entry (e.g. {@code "models/<id>/thumbnail.png"}),
	 *  or {@code null} if none has been generated yet — see {@link ModelLibrary#saveThumbnail}. */
	private final String thumbnailPath;

	/** ISO-8601 instant string ({@code Instant.toString()}) of the most recent
	 *  {@link ModelLibrary#saveThumbnail}, or {@code null} if no thumbnail has been saved yet.
	 *  Exists purely as a content-derived cache-busting value for a consumer serving
	 *  {@link #thumbnailPath}'s bytes over a stable URL (a saved thumbnail can be replaced in
	 *  place at the same path) — not a meaningful timestamp otherwise. */
	private final String thumbnailUpdatedAt;

	/** File name of the companion {@code .mtl} material file stored alongside an {@code .obj}
	 *  model's own bytes (e.g. {@code "widget.mtl"}), or {@code null} if this model is not an
	 *  {@code .obj} or was imported without a companion file found. */
	private final String companionFileName;

	@JsonCreator
	public RbxModel(
			@JsonProperty("id") String id,
			@JsonProperty("originalFileName") String originalFileName,
			@JsonProperty("displayName") String displayName,
			@JsonProperty("description") String description,
			@JsonProperty("categories") List<String> categories,
			@JsonProperty("format") String format,
			@JsonProperty("fileSizeBytes") long fileSizeBytes,
			@JsonProperty("dateAdded") String dateAdded,
			@JsonProperty("thumbnailPath") String thumbnailPath,
			@JsonProperty("companionFileName") String companionFileName,
			@JsonProperty("thumbnailUpdatedAt") String thumbnailUpdatedAt)
	{
		this.id = id;
		this.originalFileName = originalFileName;
		this.displayName = displayName;
		this.description = description;
		this.categories = categories == null ? List.of() : List.copyOf(categories);
		this.format = format;
		this.fileSizeBytes = fileSizeBytes;
		this.dateAdded = dateAdded;
		this.thumbnailPath = thumbnailPath;
		this.companionFileName = companionFileName;
		this.thumbnailUpdatedAt = thumbnailUpdatedAt;
	}

	/** Library-unique id, e.g. {@code "M..."} for a user model or {@code "SAMPLE-..."} for a bundled one. */
	public String getId() { return id; }

	/** The file name as originally imported, preserved verbatim (e.g. {@code "widget.stl"}). */
	public String getOriginalFileName() { return originalFileName; }

	/** User-facing display name; defaults to the original file name without its extension. */
	public String getDisplayName() { return displayName; }

	public String getDescription() { return description; }

	/** User-assigned categories. Bundled models carry {@link ModelLibraryManager#BUNDLED_CATEGORY}. */
	public List<String> getCategories() { return categories; }

	/** Lower-case file extension without the leading dot, e.g. {@code "stl"}. */
	public String getFormat() { return format; }

	public long getFileSizeBytes() { return fileSizeBytes; }

	public String getDateAdded() { return dateAdded; }

	public String getThumbnailPath() { return thumbnailPath; }

	public String getThumbnailUpdatedAt() { return thumbnailUpdatedAt; }

	/** File name of the companion {@code .mtl} material file stored alongside an {@code .obj}
	 *  model, or {@code null} if none. */
	public String getCompanionFileName() { return companionFileName; }

	/** A copy of this model with edited catalog metadata; id, file name, format, size, date,
	 *  thumbnail and companion file unchanged. */
	public RbxModel copy(String newDisplayName, String newDescription, List<String> newCategories)
	{
		return new RbxModel(id, originalFileName, newDisplayName, newDescription, newCategories,
				format, fileSizeBytes, dateAdded, thumbnailPath, companionFileName, thumbnailUpdatedAt);
	}

	/** A copy of this model with its {@link #getThumbnailPath()}/{@link #getThumbnailUpdatedAt()}
	 *  set; every other field unchanged. */
	public RbxModel withThumbnail(String newThumbnailPath, String newThumbnailUpdatedAt)
	{
		return new RbxModel(id, originalFileName, displayName, description, categories,
				format, fileSizeBytes, dateAdded, newThumbnailPath, companionFileName, newThumbnailUpdatedAt);
	}

	@Override
	public String toString()
	{
		return "RbxModel{"
				+ "id='" + id + '\''
				+ ", originalFileName='" + originalFileName + '\''
				+ ", displayName='" + displayName + '\''
				+ ", categories=" + categories
				+ ", format='" + format + '\''
				+ ", fileSizeBytes=" + fileSizeBytes
				+ '}';
	}
}
