#!/bin/sh
# One-off tool: has Finder lay out the .dmg window and saves what it wrote as ./DS_Store, which
# BuildPackage copies into every .dmg. Not run at build time. Rerun after changing the window size,
# icon positions, background file name, volume name or app name (keep BuildPackage in step).
#
# Needs a desktop session, and permission for the calling terminal to control Finder
# (System Settings > Privacy & Security > Automation).
set -eu

here=$(cd "$(dirname "$0")" && pwd)
volume=rbxslicer
mounted=/Volumes/$volume

if [ -e "$mounted" ]; then
	echo "$mounted is already mounted: eject it first, else this image mounts under another name" >&2
	exit 1
fi

work=$(mktemp -d)
cleanup()
{
	[ -e "$mounted" ] && hdiutil detach -quiet "$mounted"
	rm -r "$work"
}
trap cleanup EXIT

mkdir -p "$work/root/$volume.app" "$work/root/.background"
cp "$here/background.tiff" "$work/root/.background/"
ln -s /Applications "$work/root/Applications"
hdiutil create -quiet -volname "$volume" -fs HFS+ -format UDRW -srcfolder "$work/root" "$work/layout.dmg"
hdiutil attach -quiet -noautoopen "$work/layout.dmg"

# Bounds are {left, top, right, bottom} and include the title bar: 660x400 of background plus 28.
# Positions are icon centres.
osascript <<EOF
tell application "Finder"
	tell disk "$volume"
		open
		set current view of container window to icon view
		set toolbar visible of container window to false
		set statusbar visible of container window to false
		set bounds of container window to {400, 100, 1060, 528}
		set viewOptions to the icon view options of container window
		set arrangement of viewOptions to not arranged
		set icon size of viewOptions to 128
		set background picture of viewOptions to file ".background:background.tiff"
		set position of item "$volume.app" of container window to {165, 200}
		set position of item "Applications" of container window to {495, 200}
		update without registering applications
		delay 5
		close
	end tell
end tell
EOF

# Finder writes .DS_Store on its own schedule.
sleep 3
sync
cp "$mounted/.DS_Store" "$here/DS_Store"
echo "wrote $here/DS_Store"
