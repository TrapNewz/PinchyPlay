#!/bin/bash
# Takes pictures of the app in a simulator: tools/pictures.sh <RustTube.app> <folder> <phone|pad|duo>
set -euo pipefail
app=$1
out=$2
kind=$3
id=com.trapnewz.rusttube
mkdir -p "$out"

case $kind in
  phone) name=iPhone best="Pro Max" ;;
  pad) name=iPad best=11-inch ;;
  duo) name=Duo best=Duo ;;
esac
phone=$(xcrun simctl list devices available -j | python3 -c '
import json, sys
name, best = sys.argv[1:]
all = [d for r, devices in json.load(sys.stdin)["devices"].items() if "iOS" in r for d in devices if name in d["name"]]
print(([d for d in all if best in d["name"]] or all)[-1]["udid"])' "$name" "$best")
xcrun simctl boot "$phone" || true
xcrun simctl bootstatus "$phone" -b > /dev/null
xcrun simctl status_bar "$phone" override --time 9:41 --batteryLevel 100 --cellularBars 4 || true
xcrun simctl install "$phone" "$app"

# An iPhone Duo has two screens, and simctl wants to know which. Their names change with every start.
screens=""
if [ "$kind" = duo ]; then
  xcrun simctl io "$phone" enumerate > "$out/duo-screens.txt" 2>&1 || true
  screens=$(python3 -c '
import re, sys
for port in open(sys.argv[1]).read().split("Port:\n"):
    if "Display class: 0" in port:
        print(re.search(r"UUID: (\S+)", port)[1] + "=" + re.search(r"Default width: (\d+)", port)[1])' "$out/duo-screens.txt")
fi

shoot() {
  if [ -z "$screens" ]; then
    xcrun simctl io "$phone" screenshot "$out/$1.png" 2> /dev/null
    return
  fi
  for screen in $screens; do
    xcrun simctl io "$phone" screenshot --display="${screen%=*}" "$out/$1-${screen#*=}.png" || echo "no picture of $1 on $screen"
  done
}

picture() {
  local name=$1 wait=$2
  shift 2
  xcrun simctl terminate "$phone" $id 2> /dev/null || true
  xcrun simctl launch "$phone" $id "$@" > /dev/null
  sleep "$wait"
  shoot "$name"
}

if [ "$kind" = phone ]; then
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
picture report 4 -mode dark -tab you -page report
picture lists 4 -mode dark -tab you -page lists
picture shorts-rules 4 -mode dark -tab you -page shorts -breakAfter 20
picture break-asks 7 -mode dark -breakAfter 20 -asks YES
picture you-profiles 5 -mode dark -tab you -family YES -account YES
picture you-profiles-light 5 -mode light -color green -tab you -family YES
picture profiles 5 -mode dark -tab you -page profiles -family YES
picture profiles-glass 5 -mode dark -style glass -tab you -family YES
picture profiles-mono 5 -mode dark -color mono -tab you -family YES
picture profiles-asks 5 -mode dark -family YES -whois YES
picture profiles-asks-light 5 -mode light -family YES -whois YES
picture anonymous-home 8 -mode dark -watcher anonymous
picture anonymous-you 5 -mode dark -tab you -family YES -watcher anonymous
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
picture ambient 14 -mode dark -black YES -ambient YES -demo YES
picture french 6 -mode dark -tab you -page watching -AppleLanguages "(fr)"
picture chinese 6 -mode light -tab you -AppleLanguages "(zh-Hans)"
# Last: the break goes on, whatever is started
picture break 7 -mode dark -rest YES
fi

if [ "$kind" = pad ]; then
picture pad-home 25 -mode dark
picture pad-channels 14 -mode dark -tab subscriptions -account YES
picture pad-player 10 -mode dark -demo YES
picture pad-turned 8 -mode dark -landscape YES
picture pad-player-turned 10 -mode dark -demo YES -landscape YES
picture pad-player-full 10 -mode dark -demo YES -landscape YES -full YES
picture pad-ambient 14 -mode dark -black YES -ambient YES -demo YES
picture pad-ambient-turned 14 -mode dark -black YES -ambient YES -demo YES -landscape YES
picture pad-look 5 -mode light -tab you -page look
fi

if [ "$kind" = duo ]; then
picture duo-home 30 -mode dark
picture duo-player 12 -mode dark -demo YES
picture duo-player-full 10 -mode dark -demo YES -full YES
picture duo-ambient 14 -mode dark -black YES -ambient YES -demo YES
picture duo-small 10 -mode light -demo YES -small YES
picture duo-shorts 12 -mode dark -shortsTab YES -tab shorts
picture duo-asks 5 -mode dark -family YES -whois YES
picture duo-you 5 -mode light -tab you
picture duo-look 5 -mode dark -tab you -page look
picture duo-break 7 -mode dark -rest YES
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
