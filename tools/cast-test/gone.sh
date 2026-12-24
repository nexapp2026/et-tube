#!/bin/bash
# The owner sends something to the television and then turns the phone off: does the television go on by itself?
#   gone.sh <tv address> <youtube id> <channel address> [seconds alone, default 120]
# Four rounds: a video and a channel, each once with a phone that dies at once (the app is killed, the phone is
# switched off) and once with a phone that falls silent with its line left open (asleep in a pocket). Each round ends
# by taking the television over again, checking that it played on by itself all that time, and stopping it.
# The television is made silent for the test and gets its sound back at the end of every round.
here="$(cd "$(dirname "$0")" && pwd)"
tv="$1"; yt="$2"; ch="$3"; alone="${4:-120}"
fail=0
for kind in yt channel; do
  what="$yt"; [ "$kind" = channel ] && what="$ch"
  echo "=== $kind: the phone dies at once"
  out="$(bash "$here/run.sh" vanish "$tv" "$kind" "$what" 2>&1)"; echo "$out" | grep -v "^ALL GOOD"
  left="$(echo "$out" | sed -n 's/^LEFT at=\([0-9.]*\) loud=\([0-9.]*\).*/\1 \2/p')"
  if [ -z "$left" ]; then echo "BAD  nothing was sent"; fail=1; continue; fi
  echo "     the television is alone for $alone seconds..."; sleep "$alone"
  out="$(bash "$here/run.sh" still "$tv" "$kind" "$what" ${left% *} "$alone" ${left#* } 2>&1)"; echo "$out"
  echo "$out" | grep -q "^ALL GOOD" || fail=1
  echo "=== $kind: the phone falls asleep with its line open"
  out="$(bash "$here/run.sh" asleep "$tv" "$kind" "$what" "$alone" 2>&1)"; echo "$out"
  echo "$out" | grep -q "^ALL GOOD" || fail=1
done
[ $fail = 0 ] && echo "GONE: ALL GOOD" || echo "GONE: BAD"
