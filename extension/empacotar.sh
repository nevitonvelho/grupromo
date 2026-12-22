#!/bin/sh
# Gera o zip que os clientes baixam em Configurações → Extensão do navegador.
# Rode sempre que mudar a extensão (aumente a versão no manifest.json) e publique o frontend.
set -eu
cd "$(dirname "$0")"
OUT=../frontend/public/downloads
VERSION=$(sed -n 's/.*"version": "\([0-9.]*\)".*/\1/p' manifest.json)
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$OUT" "$TMP/grupromo-extensao"
cp -R manifest.json background.js assets batch lib page panel "$TMP/grupromo-extensao/"
rm -f "$OUT/grupromo-extensao.zip"
(cd "$TMP" && zip -qrX grupromo-extensao.zip grupromo-extensao)
install -m 644 "$TMP/grupromo-extensao.zip" "$OUT/grupromo-extensao.zip"
printf '{ "version": "%s" }\n' "$VERSION" > ../frontend/src/features/settings/extension.json
echo "Extensão $VERSION empacotada em frontend/public/downloads/grupromo-extensao.zip"
