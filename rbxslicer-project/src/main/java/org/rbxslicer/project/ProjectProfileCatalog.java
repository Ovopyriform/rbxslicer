package org.rbxslicer.project;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.rbxslicer.printprofile.PrintProfileEntry;
import org.rbxslicer.printprofile.PrintProfileLibraryManager;
import org.rbxslicer.printprofile.PrintProfileOrigin;
import org.rbxslicer.printprofile.ProfileResolver;
import org.rbxslicer.printprofile.RbxPrintProfile;
import org.rbxslicer.project.api.IProject;
import org.rbxslicer.project.data.ProfileRef;

/**
 * Overlays an open project's own print profiles onto a {@link PrintProfileLibraryManager}'s
 * effective library, for presenting one unified, flagged selection list — bundled defaults
 * ({@link PrintProfileOrigin#DEFAULT}), bundled profiles shadowed by a user file
 * ({@link PrintProfileOrigin#OVERRIDDEN}), user library profiles ({@link PrintProfileOrigin#USER}),
 * and this project's own profiles ({@link PrintProfileOrigin#PROJECT}).
 *
 * <p>{@link PrintProfileLibraryManager} itself stays global and context-free — it never produces
 * {@link PrintProfileOrigin#PROJECT} entries — so this composite, not the manager, is where a
 * project's profiles become part of the picture. Deliberately stateless: takes both inputs as
 * parameters rather than holding onto either, so callers decide the manager's and project's
 * lifecycles independently.
 */
public final class ProjectProfileCatalog {

	private ProjectProfileCatalog() {
	}

	/**
	 * All selectable profiles for {@code headType} — the head's own {@code base} profile is
	 * excluded, since it is the merge target for every entry here, not itself an option.
	 */
	public static List<PrintProfileEntry> forHead(PrintProfileLibraryManager library, IProject project, String headType) {
		List<PrintProfileEntry> result = new ArrayList<>();

		for (PrintProfileEntry entry : library.getEntriesForHead(headType))
			if (!entry.getProfile().isBaseProfile())
				result.add(entry);

		for (RbxPrintProfile profile : project.getProfiles())
			if (Objects.equals(headType, profile.getHeadType()))
				result.add(new PrintProfileEntry(profile, PrintProfileOrigin.PROJECT));

		return result;
	}

	/**
	 * Resolve {@code ref} the way a slice needs it: the head's base profile, then the selected
	 * profile's delta, then {@code project}'s {@link IProject#getSettingOverrides() setting
	 * overrides} on top. See {@link #resolveSelectedIgnoringOverrides} for the first two layers.
	 *
	 * @return empty if the head has no known base profile, or {@code ref}'s id resolves nowhere
	 */
	public static Optional<RbxPrintProfile> resolveSelected(PrintProfileLibraryManager library, IProject project, ProfileRef ref) {
		return resolveSelectedIgnoringOverrides(library, project, ref)
				.map(profile -> applyOverrides(profile, project.getSettingOverrides()));
	}

	/**
	 * Resolve {@code ref} against the head's base profile, ignoring the project's setting
	 * overrides — the value each overridden setting reverts to. {@code ref.id()} is looked up
	 * first among {@code project}'s own profiles (a {@code PROJECT} entry is purely additive and
	 * never shadows a library id, so no ambiguity arises from checking project profiles first),
	 * falling back to {@link PrintProfileLibraryManager#resolveEffective(String, String)} for a
	 * bundled quality or user library profile.
	 *
	 * @return empty if the head has no known base profile, or {@code ref}'s id resolves nowhere
	 */
	public static Optional<RbxPrintProfile> resolveSelectedIgnoringOverrides(PrintProfileLibraryManager library, IProject project, ProfileRef ref) {
		if (ref == null)
			return Optional.empty();

		Optional<RbxPrintProfile> base = library.findById(ref.headType(), RbxPrintProfile.BASE_PROFILE_ID);
		if (base.isEmpty())
			return Optional.empty();
		if (RbxPrintProfile.BASE_PROFILE_ID.equals(ref.id()))
			return base;

		Optional<RbxPrintProfile> projectDelta = project.getProfiles().stream()
				.filter(p -> Objects.equals(p.getId(), ref.id()) && Objects.equals(p.getHeadType(), ref.headType()))
				.findFirst();
		if (projectDelta.isPresent())
			return Optional.of(ProfileResolver.resolve(base.get(), projectDelta.get()));

		return library.resolveEffective(ref.headType(), ref.id());
	}

	/**
	 * {@code profile} with {@code overrides} merged over its global {@code settings}; the id and
	 * name are unchanged. {@code profile} itself when there are no overrides.
	 */
	public static RbxPrintProfile applyOverrides(RbxPrintProfile profile, Map<String, Object> overrides) {
		if (overrides == null || overrides.isEmpty())
			return profile;

		RbxPrintProfile delta = new RbxPrintProfile(profile.getId(), profile.getName(), profile.getHeadType(), overrides, null, null);
		return ProfileResolver.resolve(profile, delta);
	}
}
