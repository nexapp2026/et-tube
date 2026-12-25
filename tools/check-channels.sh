#!/usr/bin/env bash
# Validates that all expected channels are present in channels.js,
# that their stream URLs have not been tampered with,
# and that this hook file itself has not been shortened.
# Run by the pre-commit hook to prevent accidental channel removal or breakage.
ROOT="$(git rev-parse --show-toplevel)"
FILE="$ROOT/site/channels.js"
HOOK="$ROOT/tools/check-channels.sh"
[ -f "$FILE" ] || exit 0

# --- 1. Check that this hook file has not been shortened or deleted ---
if [ ! -f "$HOOK" ]; then
  echo ""
  echo "  ⛔ tools/check-channels.sh has been deleted!"
  echo "  This file protects the channels. Restore it."
  echo ""
  exit 1
fi
HOOK_LINES=$(wc -l < "$HOOK")
if [ "$HOOK_LINES" -lt 150 ]; then
  echo ""
  echo "  ⛔ tools/check-channels.sh has been shortened ($HOOK_LINES lines, expected 150+)."
  echo "  Someone may have removed channel protections. Restore the file."
  echo ""
  exit 1
fi

# --- 2. Check that all channels exist ---
# Each pattern matches the exact channel entry: ['Name',
EXPECTED=(
  "\\['ערוץ 12',"
  "\\['ערוץ 13',"
  "\\['ערוץ 14',"
  "\\['i24NEWS',"
  "\\['13 קומדיה',"
  "\\['ערוץ הריאליטי',"
  "\\['הידברות',"
  "\\['TF1',"
  "\\['TMC',"
  "\\['TFX',"
  "\\['TF1 Séries Films',"
  "\\['M6',"
  "\\['W9',"
  "\\['6ter',"
  "\\['CNEWS',"
  "\\['franceinfo',"
  "\\['Euronews',"
  "\\['RMC Story',"
  "\\['RMC Découverte',"
  "\\['RMC Life',"
  "\\['France 2',"
  "\\['France 3',"
  "\\['France 4',"
  "\\['France 5',"
  "\\['Syfy',"
  "\\['RTL9',"
  "\\['Téva',"
  "\\['Paris Première',"
  "\\['Ushuaïa TV',"
  "\\['T18',"
  "\\['NOVO19',"
  "\\['Canal\\+ Foot',"
  "\\['13ème Rue',"
  "\\['Crime District',"
  "\\['Warner TV',"
  "\\['TV Breizh',"
  "\\['C Star',"
  "\\['Canal\\+',"
  "\\['TCM Cinéma',"
  "\\['Planète\\+ Aventure',"
  "\\['Novelas TV',"
  "\\['TV5Monde',"
  "\\['Polar\\+',"
  "\\['Canal\\+ Sport',"
)

NAMES=(
  "ערוץ 12" "ערוץ 13" "ערוץ 14" "i24NEWS"
  "13 קומדיה" "ערוץ הריאליטי" "הידברות"
  "TF1" "TMC" "TFX" "TF1 Séries Films" "M6" "W9" "6ter"
  "CNEWS" "franceinfo"
  "Euronews"
  "RMC Story" "RMC Découverte" "RMC Life"
  "France 2" "France 3" "France 4" "France 5"
  "Syfy" "RTL9" "Téva" "Paris Première"
  "Ushuaïa TV" "T18" "NOVO19"
  "Canal+ Foot"
  "13ème Rue" "Crime District" "Warner TV" "TV Breizh"
  "C Star" "Canal+" "TCM Cinéma"
  "Planète+ Aventure" "Novelas TV" "TV5Monde"
  "Polar+" "Canal+ Sport"
)

MISSING=()
for i in "${!EXPECTED[@]}"; do
  if ! grep -qE "${EXPECTED[$i]}" "$FILE"; then
    MISSING+=("${NAMES[$i]}")
  fi
done

if [ ${#MISSING[@]} -gt 0 ]; then
  echo ""
  echo "  ⛔ ערוצים חסרים ב-channels.js:"
  for m in "${MISSING[@]}"; do
    echo "     - $m"
  done
  echo ""
  echo "  channels.js מוגן. אם באמת צריך לשנות — Elie חייב לבקש במפורש."
  echo ""
  exit 1
fi

# --- 3. Check that stream URLs have not been tampered with ---
# Each channel must still point to its original domain/path.
URL_CHECKS=(
  "ערוץ 12:keshet_12/live"
  "ערוץ 13:d198ztbnlup2iq.cloudfront.net"
  "ערוץ 14:cdn-redge.media"
  "i24NEWS:i24news"
  "13 קומדיה:d15ds134q59udk.cloudfront.net"
  "ערוץ הריאליטי:d2dffl3588mvfk.cloudfront.net"
  "הידברות:cybercdn.live"
  "TF1:tf1/live"
  "TMC:tmc_fr/live"
  "TFX:tfx/live"
  "TF1 Séries Films:tf1_series_films"
  "M6:m6_fr/live"
  "W9:w9_fr/live"
  "6ter:6ter_fr/live"
  "France 2:france_2/live"
  "France 3:france_3/live"
  "France 4:france_4/live"
  "France 5:france_5/live"
  "CNEWS:x3b68jn"
  "franceinfo:x9rji6o"
  "Euronews:wurl.com"
  "RMC Story:RMC_Story"
  "RMC Découverte:RMC_Decouverte"
  "RMC Life:RMC_Life"
  "Syfy:syfy/live"
  "RTL9:rtl_9/live"
  "Téva:teva/live"
  "Paris Première:paris_premiere"
  "Ushuaïa TV:ushuaia/live"
  "T18:t18/live"
  "NOVO19:novo_19/live"
  "Canal+ Foot:unit/foot"
  "13ème Rue:1295685361"
  "Crime District:crime_district"
  "Warner TV:warner_tv_next"
  "TV Breizh:tv_breizh"
  "C Star:cstar/live"
  "Canal+:unit/canal/"
  "TCM Cinéma:tcm_cinema"
  "Planète+ Aventure:planete_a_e"
  "Novelas TV:novelas_tv"
  "TV5Monde:tv5_monde"
  "Polar+:polar_hd"
  "Canal+ Sport:canal_sport"
)

BROKEN=()
for check in "${URL_CHECKS[@]}"; do
  name="${check%%:*}"
  url_part="${check#*:}"
  if ! grep -q "$url_part" "$FILE"; then
    BROKEN+=("$name")
  fi
done

if [ ${#BROKEN[@]} -gt 0 ]; then
  echo ""
  echo "  ⛔ כתובות שידור שונו ב-channels.js:"
  for b in "${BROKEN[@]}"; do
    echo "     - $b"
  done
  echo ""
  echo "  אסור לשנות כתובות שידור בלי בקשה מפורשת של Elie."
  echo ""
  exit 1
fi

# --- 4. Check that CLAUDE.md still contains channel protection instructions ---
CLAUDEMD="$ROOT/CLAUDE.md"
if [ -f "$CLAUDEMD" ]; then
  if ! grep -q "added by Elie" "$CLAUDEMD" || ! grep -q "do not change without" "$CLAUDEMD" || ! grep -q "protected file" "$CLAUDEMD"; then
    echo ""
    echo "  ⛔ CLAUDE.md — הוראות הגנת הערוצים נמחקו או שונו!"
    echo "  CLAUDE.md חייב להכיל את ההוראות על הגנת הערוצים."
    echo ""
    exit 1
  fi
else
  echo ""
  echo "  ⛔ CLAUDE.md נמחק!"
  echo "  הקובץ הזה מכיל את ההוראות לכל המודלים. אסור למחוק אותו."
  echo ""
  exit 1
fi
