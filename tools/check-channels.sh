#!/usr/bin/env bash
# Validates that all expected channels are present in channels.js.
# Run by the pre-commit hook to prevent accidental channel removal.
FILE="$(git rev-parse --show-toplevel)/site/channels.js"
[ -f "$FILE" ] || exit 0

# Each pattern matches the exact channel entry: ['Name',
EXPECTED=(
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
  "\\['Série Club',"
  "\\['C Star',"
  "\\['Canal\\+',"
  "\\['TCM Cinéma',"
  "\\['Planète\\+ Aventure',"
  "\\['Planète\\+ Crime',"
  "\\['Novelas TV',"
  "\\['TV5Monde',"
)

NAMES=(
  "ערוץ 13" "ערוץ 14" "i24NEWS"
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
  "Série Club" "C Star" "Canal+" "TCM Cinéma"
  "Planète+ Aventure" "Planète+ Crime" "Novelas TV" "TV5Monde"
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
