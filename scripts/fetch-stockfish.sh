#!/bin/zsh
# Скачивает официальную сборку Stockfish 19 для Android (arm64) с GitHub Stockfish
# и кладёт её в jniLibs как libstockfish.so. Контрольные суммы проверяются:
# если архив или движок не совпадают с ожидаемыми, сборка останавливается.
set -e
cd "$(dirname "$0")/.."

URL="https://github.com/official-stockfish/Stockfish/releases/download/sf_19/stockfish-android-arm64-universal.tar.gz"
ARCHIVE_SHA="ebb24051aa4a222b4daaf049b882ecf1163d370c128fe02316602643f4d5e426"
ENGINE_SHA="ffd8fc2004d3d19f9fdab95d84c92709aea92e8d3af405eda0b281b23cf1daf8"
OUT=android/app/src/main/jniLibs/arm64-v8a/libstockfish.so

if [[ -f $OUT && $(shasum -a 256 $OUT | cut -d' ' -f1) == $ENGINE_SHA ]]; then
  exit 0   # уже на месте
fi

TMP=$(mktemp -d)
trap 'rm -rf $TMP' EXIT
echo "Скачиваю Stockfish 19 (80 МБ)…"
curl -fsSL --retry 3 -o $TMP/sf.tar.gz "$URL"
[[ $(shasum -a 256 $TMP/sf.tar.gz | cut -d' ' -f1) == $ARCHIVE_SHA ]] || { echo "Ошибка: контрольная сумма архива не совпала"; exit 1; }
mkdir $TMP/x
tar -xzf $TMP/sf.tar.gz -C $TMP/x
BIN=$(find $TMP/x -type f -name 'stockfish-android-*' ! -name '*.tar*' | head -1)
[[ -n $BIN ]] || { echo "Ошибка: в архиве нет движка"; exit 1; }
[[ $(shasum -a 256 $BIN | cut -d' ' -f1) == $ENGINE_SHA ]] || { echo "Ошибка: контрольная сумма движка не совпала"; exit 1; }
mkdir -p ${OUT:h}
cp $BIN $OUT
chmod 755 $OUT
echo "Stockfish 19 на месте: $OUT"
