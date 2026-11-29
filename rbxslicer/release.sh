#!/usr/bin/env bash
#
# Cuts an rbxslicer release.
#
#   ./release.sh [releaseVersion] [nextVersion]
#
# 1. sets every module to the release version      (mvn versions:set)
# 2. builds + tests the library reactor            (mvn -f rbxslicer-build clean install)
# 3. commits "Release rbxslicer <v>" and tags       rbxslicer-<v>
# 4. sets every module to the next -SNAPSHOT        and commits "Prepare rbxslicer <next>"
#
# Defaults: release = current version minus -SNAPSHOT; next = release with its last numeric part
# incremented, plus -SNAPSHOT (1.0-SNAPSHOT -> 1.0 -> 1.1-SNAPSHOT).
#
# Does NOT push. rbxslicer-curaengine, rbxslicer-occt and rbxslicer-jvm keep their pinned upstream versions
# (CuraEngine release / JBR build); only their <parent> reference moves.
#
# If anything fails before the release commit, the POMs are restored and nothing is committed.

set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO"

TAG_PREFIX="rbxslicer-"
GROUP_ID="org.rbxslicer"
BUILD_ARTIFACT="rbxslicer-build"

die() { echo "release: $*" >&2; exit 1; }

armed=0      # set once the tree is known clean, so the rollback can never discard the user's own edits
committed=0
cleanup() {
	local status=$?
	if [[ $status -ne 0 && $armed -eq 0 ]]; then
		echo "release: refused, nothing changed" >&2
	elif [[ $status -ne 0 && $committed -eq 0 ]]; then
		echo "release: failed — restoring POMs, nothing committed or tagged" >&2
		git checkout -- 'rbxslicer*/pom.xml' || true
	elif [[ $status -ne 0 ]]; then
		echo "release: failed AFTER the release commit/tag — inspect 'git log' and 'git status'" >&2
	fi
}
trap cleanup EXIT

# The version a module declares for itself: the first <version> outside its <parent> block.
own_version() {
	awk '/<parent>/ {p=1} !p && /<version>/ {gsub(/.*<version>|<\/version>.*/, ""); print; exit} /<\/parent>/ {p=0}' "$1"
}

# The version a module's <parent> block points at.
parent_version() {
	awk '/<parent>/ {p=1} p && /<version>/ {gsub(/.*<version>|<\/version>.*/, ""); print; exit} /<\/parent>/ {p=0}' "$1"
}

# Set every module still at $1 to $2, then verify nothing was missed and the pinned modules held.
set_version() {
	local from="$1" to="$2"
	echo "release: $from -> $to"

	# rbxslicer-build + its <modules>. Not run from rbxslicer/: that module has no version of its own
	# ("Project version is inherited from parent"), which versions:set refuses to handle.
	mvn -q -f rbxslicer-build/pom.xml versions:set \
		-DgroupId="$GROUP_ID" -DartifactId="$BUILD_ARTIFACT" \
		-DoldVersion="$from" -DnewVersion="$to" \
		-DprocessAllModules=true -DgenerateBackupPoms=false

	# The modules outside its <modules> (rbxslicer, curaengine, occt, jvm): repoint the parent only.
	# skipResolution because the new version is not in any repository yet.
	local pom
	for pom in rbxslicer*/pom.xml; do
		[[ "$(parent_version "$pom")" == "$from" ]] || continue
		mvn -q -N -f "$pom" versions:update-parent \
			-DparentVersion="$to" -DskipResolution=true -DgenerateBackupPoms=false
	done

	for pom in rbxslicer*/pom.xml; do
		if [[ "$pom" == "$BUILD_ARTIFACT/pom.xml" ]]; then
			[[ "$(own_version "$pom")" == "$to" ]] || die "$pom is not at $to"
			continue
		fi
		[[ "$(parent_version "$pom")" == "$to" ]] || die "$pom parent is '$(parent_version "$pom")', expected $to"
	done

	[[ "$(own_version rbxslicer-curaengine/pom.xml)" == "$curaengine_version" ]] \
		|| die "rbxslicer-curaengine's pinned version changed"
	[[ "$(own_version rbxslicer-occt/pom.xml)" == "$occt_version" ]] \
		|| die "rbxslicer-occt's pinned version changed"
	[[ "$(own_version rbxslicer-jvm/pom.xml)" == "$jvm_version" ]] \
		|| die "rbxslicer-jvm's pinned version changed"
}

[[ -z "$(git status --porcelain)" ]] || die "working tree is not clean; commit or stash first"

current="$(own_version rbxslicer-build/pom.xml)"
[[ "$current" == *-SNAPSHOT ]] || die "rbxslicer-build is at '$current', not a -SNAPSHOT"

release="${1:-${current%-SNAPSHOT}}"
if [[ -n "${2:-}" ]]; then
	next="$2"
else
	last="${release##*.}"
	[[ "$last" =~ ^[0-9]+$ ]] || die "cannot derive next version from '$release'; pass it explicitly"
	if [[ "$release" == *.* ]]; then
		next="${release%.*}.$((last + 1))-SNAPSHOT"
	else
		next="$((last + 1))-SNAPSHOT"
	fi
fi

# BuildPackage hands the version to jpackage, which accepts 1-3 numeric parts only.
[[ "$release" =~ ^[0-9]+(\.[0-9]+){0,2}$ ]] || die "release '$release' must be 1-3 numeric parts (jpackage limit)"
[[ "$next" == *-SNAPSHOT ]] || die "next version '$next' must end in -SNAPSHOT"
[[ "$release" != "$current" ]] || die "release equals current version"

tag="${TAG_PREFIX}${release}"
git rev-parse -q --verify "refs/tags/$tag" >/dev/null && die "tag $tag already exists"
branch="$(git rev-parse --abbrev-ref HEAD)"

curaengine_version="$(own_version rbxslicer-curaengine/pom.xml)"
occt_version="$(own_version rbxslicer-occt/pom.xml)"
jvm_version="$(own_version rbxslicer-jvm/pom.xml)"

echo "release: branch $branch, releasing $release (tag $tag), then $next"

armed=1

set_version "$current" "$release"

echo "release: building + testing the library reactor"
mvn -f rbxslicer-build/pom.xml clean install

git commit -qam "Release rbxslicer $release"
committed=1
git tag -a "$tag" -m "rbxslicer $release"

set_version "$release" "$next"
git commit -qam "Prepare rbxslicer $next"

echo
echo "release: done. $tag points at the release commit; $branch is at $next."
echo "release: not pushed. To publish:  git push origin $branch $tag"
