#!/bin/sh
# Compile l'app, l'installe et la lance sur l'iPhone branché. Un lien peut être passé en argument :
#   ./build.sh "bustracker://?network-id=1"
set -e
cd "$(dirname "$0")"

# Hors du dépôt : Biome analyserait les artefacts de compilation.
derived="${TMPDIR:-/tmp}/bus-tracker-ios"
configuration="${CONFIGURATION:-Release}"

# La liste compte aussi les simulateurs, dont l'identifiant n'a pas cette forme.
device=$(xcrun devicectl list devices 2>/dev/null | awk '/iPhone/ && /connected|available/ && match($0, /[0-9A-F]{8}-[0-9A-F]{16}/) { print substr($0, RSTART, RLENGTH); exit }')
[ -n "$device" ] || { echo "Aucun iPhone branché." >&2; exit 1; }

xcodebuild -quiet -project BusTracker.xcodeproj -scheme BusTracker -configuration "$configuration" \
	-destination "id=$device" -derivedDataPath "$derived" -allowProvisioningUpdates build
app="$derived/Build/Products/$configuration-iphoneos/BusTracker.app"
xcrun devicectl device install app --device "$device" "$app"
xcrun devicectl device process launch --terminate-existing --device "$device" ${1:+--payload-url "$1"} "$(plutil -extract CFBundleIdentifier raw "$app/Info.plist")"
