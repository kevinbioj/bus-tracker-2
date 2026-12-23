#!/bin/sh
# Compile l'app, l'installe et la lance sur l'appareil Android branché, ou l'émulateur ouvert. Un lien peut être
# passé en argument :
#   ./build.sh "bustracker://?network-id=1"
set -e
cd "$(dirname "$0")"

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
if [ -z "$JAVA_HOME" ] && command -v brew >/dev/null; then
	JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home"
	export JAVA_HOME
fi

adb="$ANDROID_HOME/platform-tools/adb"
"$adb" get-state >/dev/null 2>&1 || { echo "Aucun appareil Android branché, ou plusieurs (préciser ANDROID_SERIAL)." >&2; exit 1; }

./gradlew --quiet ":app:install${CONFIGURATION:-Release}"
"$adb" shell am force-stop fr.kevinbioj.bustracker
if [ -n "$1" ]; then
	"$adb" shell "am start -a android.intent.action.VIEW -d '$1' fr.kevinbioj.bustracker" >/dev/null
else
	"$adb" shell am start -n fr.kevinbioj.bustracker/.MainActivity >/dev/null
fi
