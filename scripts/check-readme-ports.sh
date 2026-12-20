#!/usr/bin/env bash
# docker-compose.yml'deki her host portunun README'de geçtiğini doğrular.
cd "$(dirname "$0")/.." || exit 1
ports=$(grep -oE '\$\{[A-Z_]+:-[0-9]+\}:[0-9]+' docker-compose.yml | sed -E 's/.*:-([0-9]+)\}.*/\1/' | sort -u)
fail=0
for p in $ports; do
  if ! grep -q "$p" README.md; then echo "README'de eksik port: $p"; fail=1; fi
done
[ $fail -eq 0 ] && echo "ok: README portları tutarlı ($(echo $ports | tr '\n' ' '))"
exit $fail
