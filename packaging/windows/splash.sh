#!/bin/bash
# Заставка Rumb для Windows (packaging/windows/splash.png) из значка программы. Нужен ImageMagick.
set -euo pipefail
cd "$(dirname "$0")"
convert -size 280x280 xc:none -fill '#FCFCFA' -stroke '#C9CEC8' -draw 'roundrectangle 1,1 278,278 24,24' \
  \( ../../app-desktop/src/main/resources/icon/app.png -resize 150x150 \) -geometry +65+40 -composite \
  -stroke none -fill '#2B3A31' -font DejaVu-Sans -pointsize 30 -gravity south -annotate +0+34 Rumb -strip splash.png
