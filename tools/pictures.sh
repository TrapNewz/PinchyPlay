#!/bin/bash
# Takes pictures of the app in a simulator: tools/pictures.sh <RustTube.app> <folder>
set -euo pipefail
app=$1
out=$2
id=com.trapnewz.rusttube
mkdir -p "$out"

phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
phones = [d for r, all in json.load(sys.stdin)["devices"].items() if "iOS" in r for d in all if "iPhone" in d["name"]]
best = [d for d in phones if "Pro Max" in d["name"]] or phones
print(best[-1]["udid"])')
xcrun simctl boot "$phone" || true
xcrun simctl bootstatus "$phone" -b > /dev/null
xcrun simctl status_bar "$phone" override --time 9:41 --batteryLevel 100 --cellularBars 4 || true
xcrun simctl install "$phone" "$app"

picture() {
  local name=$1 wait=$2
  shift 2
  xcrun simctl terminate "$phone" $id 2> /dev/null || true
  xcrun simctl launch "$phone" $id "$@" > /dev/null
  sleep "$wait"
  xcrun simctl io "$phone" screenshot "$out/$name.png" 2> /dev/null
}

# The very first start takes long on a new simulator
picture home-dark 30 -mode dark
picture home-light 8 -mode light -color green
picture search 6 -mode dark -tab search
picture subscriptions 5 -mode dark -tab subscriptions
picture shorts 12 -mode dark -shortsTab YES -tab shorts
picture you 4 -mode dark -tab you
picture look 5 -mode dark -tab you -page look -color violet
picture watching 4 -mode dark -tab you -page watching
picture sponsor 4 -mode dark -tab you -page sponsor -sponsorBlock YES
picture about 4 -mode dark -tab you -page about
picture lists 4 -mode dark -tab you -page lists
picture shorts-rules 4 -mode dark -tab you -page shorts -breakAfter 20
picture break-asks 7 -mode dark -breakAfter 20 -asks YES
picture break 7 -mode dark -rest YES
picture updates 4 -mode dark -tab you -page updates
picture privacy 4 -mode light -tab you -page privacy
picture glass-home 6 -mode dark -style glass
picture glass-look 5 -mode light -style glass -tab you -page look
picture glass-player 12 -mode dark -style glass -demo YES
picture glass-small 10 -mode light -style glass -demo YES -small YES
picture player 12 -mode dark -demo YES
picture player-light 10 -mode light -color red -demo YES
picture small-player 10 -mode dark -demo YES -small YES
picture channels 15 -mode dark -tab subscriptions -account YES
picture you-account 5 -mode dark -tab you -account YES
picture black 6 -mode dark -black YES
picture french 6 -mode dark -tab you -page watching -AppleLanguages "(fr)"
picture chinese 6 -mode light -tab you -AppleLanguages "(zh-Hans)"

xcrun simctl shutdown "$phone" || true

# An iPad for what a large screen shows
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
pads = [d for r, all in json.load(sys.stdin)["devices"].items() if "iOS" in r for d in all if "iPad" in d["name"]]
best = [d for d in pads if "11-inch" in d["name"]] or pads
print(best[-1]["udid"] if best else "")')
if [ -n "$phone" ]; then
  xcrun simctl boot "$phone" || true
  xcrun simctl bootstatus "$phone" -b > /dev/null
  xcrun simctl install "$phone" "$app"
  picture pad-home 25 -mode dark
  picture pad-channels 14 -mode dark -tab subscriptions -account YES
  picture pad-player 10 -mode dark -demo YES
  picture pad-turned 8 -mode dark -landscape YES
  picture pad-player-turned 10 -mode dark -demo YES -landscape YES
  picture pad-player-full 10 -mode dark -demo YES -landscape YES -full YES
  picture pad-look 5 -mode light -tab you -page look
fi

# An iPhone Duo, on both of its screens
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
all = [d for r, devices in json.load(sys.stdin)["devices"].items() if "iOS" in r for d in devices if "Duo" in d["name"]]
print(all[-1]["udid"] if all else "")')
if [ -n "$phone" ]; then
  xcrun simctl boot "$phone" || true
  xcrun simctl bootstatus "$phone" -b > /dev/null
  xcrun simctl install "$phone" "$app"
  xcrun simctl io "$phone" enumerate > "$out/duo-screens.txt" 2>&1 || true
  picture duo-home 30 -mode dark
  xcrun simctl io "$phone" screenshot --display=external "$out/duo-home-other.png" 2> /dev/null || true
  picture duo-player 12 -mode dark -demo YES
  xcrun simctl io "$phone" screenshot --display=external "$out/duo-player-other.png" 2> /dev/null || true
  picture duo-player-full 10 -mode dark -demo YES -full YES
  picture duo-small 10 -mode light -demo YES -small YES
  picture duo-shorts 12 -mode dark -shortsTab YES -tab shorts
  picture duo-you 5 -mode light -tab you
  xcrun simctl shutdown "$phone" || true
fi

# A crash leaves a report behind
reports=$(find ~/Library/Logs/DiagnosticReports -name 'RustTube*' 2> /dev/null || true)
if [ -n "$reports" ]; then
  cp $reports "$out/"
  echo "The app crashed:"
  head -c 6000 "$(echo "$reports" | head -1)"
  exit 1
fi
ls "$out"
