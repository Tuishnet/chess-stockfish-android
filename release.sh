#!/bin/zsh
# Выпуск новой версии на GitHub одной командой.
#
#   ./release.sh            — собрать, проверить и опубликовать
#   ./release.sh --dry-run  — всё то же, но без отправки на GitHub
#
# Перед запуском: поднять versionName/versionCode в android/app/build.gradle.kts,
# дописать раздел «## <версия> — <дата>» в CHANGELOG.md и закоммитить всё.
set -e
cd "$(dirname "$0")"
DRY=0; [[ $1 == --dry-run ]] && DRY=1
REPO=Tuishnet/chess-stockfish-android
# Отпечаток своего ключа подписи (сертификат публичный, это не секрет)
CERT_SHA=4e7726cbae4177e10b901600ee8974088b7ef1f1df292e1657b43f898bb31a6b

say() { print -P "%F{blue}▸%f $1"; }
die() { print -P "%F{red}✗ $1%f"; exit 1; }

VERSION=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' android/app/build.gradle.kts)
TAG=v$VERSION
say "Версия $VERSION"

# 1. Проверки до сборки
[[ -z $(git status --porcelain) ]] || die "Есть незакоммиченные изменения — сначала git commit"
[[ $(git branch --show-current) == main ]] || die "Выпускать можно только из ветки main"
git rev-parse -q --verify "refs/tags/$TAG" >/dev/null && die "Метка $TAG уже есть"
gh release view $TAG --repo $REPO >/dev/null 2>&1 && die "Релиз $TAG уже есть на GitHub"
NOTES=$(awk -v v="$VERSION" '$0 ~ "^## "v" " {f=1; next} /^## /{f=0} f' CHANGELOG.md)
[[ -n ${NOTES//[[:space:]]/} ]] || die "В CHANGELOG.md нет раздела «## $VERSION — …»"

# 2. Тесты бэкенда и сборка
say "Тесты бэкенда"
(cd backend && cargo test --release --quiet 2>&1 | grep -E "test result" ) || die "Тесты бэкенда не прошли"
say "Сборка APK"
./build-android.sh >/dev/null
APK="Шахматы-$VERSION.apk"

# 3. Проверка APK: версия и подпись своим ключом
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
BT=$(ls -d ~/Library/Android/sdk/build-tools/* | tail -1)
"$BT/aapt2" dump badging $APK | grep -q "versionName='$VERSION'" || die "В APK не та версия"
"$BT/apksigner" verify --print-certs $APK 2>/dev/null | grep -q "SHA-256 digest: $CERT_SHA" || die "APK подписан не своим ключом"

OUT=$(mktemp -d)
trap 'rm -rf $OUT' EXIT
ASSET=$OUT/chess-stockfish-$VERSION.apk
cp $APK $ASSET
SHA=$(shasum -a 256 $ASSET | cut -d' ' -f1)
{
  echo "Шахматы против Stockfish 19 и вдвоём на одном телефоне."
  echo
  echo "**Установка:** скачайте \`chess-stockfish-$VERSION.apk\` на телефон и откройте его. Нужен Android 10 или новее (64-битный ARM). Android попросит разрешить установку из этого источника — это нормально для приложений не из Google Play. Если игра уже стоит, новая версия встанет поверх, партии и настройки сохранятся."
  echo
  echo "$NOTES"
  echo
  echo "SHA-256 файла: \`$SHA\`"
} > $OUT/notes.md

if (( DRY )); then
  say "Пробный запуск: всё готово, на GitHub ничего не отправлено"
  echo "  APK: $APK ($(( $(stat -f %z $APK) / 1048576 )) МБ), SHA-256 $SHA"
  echo "  Описание релиза:"; sed 's/^/    /' $OUT/notes.md | head -12
  exit 0
fi

# 4. Публикация
say "Метка $TAG и отправка на GitHub"
git tag $TAG
git push -q origin main
git push -q origin $TAG
say "Релиз на GitHub"
gh release create $TAG $ASSET --repo $REPO --title "Шахматы $VERSION" --notes-file $OUT/notes.md --verify-tag >/dev/null

# 5. Проверка: скачать файл обратно и сверить
mkdir $OUT/check
gh release download $TAG --repo $REPO -D $OUT/check
[[ $(shasum -a 256 $OUT/check/*.apk | cut -d' ' -f1) == $SHA ]] || die "Файл на GitHub не совпал с собранным"
say "Готово: https://github.com/$REPO/releases/tag/$TAG"
