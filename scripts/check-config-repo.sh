#!/usr/bin/env bash
# config-repo'da anahtarı password/secret/token/key ile BİTEN her satırın değeri ${...} olmalı.
# (access-token-minutes gibi sabitler "minutes" ile bittiği için etkilenmez.)
cd "$(dirname "$0")/.." || exit 1
bad=$(grep -rnE '^\s*[A-Za-z0-9._-]*(password|secret|token|key)\s*:\s*[^[:space:]#]' config-repo --include='*.yml' \
  | grep -vE ':\s*"?\$\{[^}]+\}"?\s*$')
if [ -n "$bad" ]; then echo "Gizli değer gibi görünen düz metin:"; echo "$bad"; exit 1; fi
echo "ok: config-repo'da düz metin gizli değer yok"
