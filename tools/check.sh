#!/usr/bin/env bash
# Runs every check there is, in the order that fails fastest. Run it before you push.
#
#   tools/check.sh           wiki links, web tests, shared test data, web build, Android tests
#   tools/check.sh --e2e     the above, plus the browser walkthrough (needs `npm install` in web/ and Chrome)
#
# The same checks run on GitHub for every push (.github/workflows/build.yml), apart from the walkthrough.
set -euo pipefail
cd "$(dirname "$0")/.."

step() { printf '\n== %s\n' "$1"; }

step "Wiki links"
python3 tools/check_docs.py

step "Web: core tests and the parity check against web/test/golden"
(cd web && npm test --silent)

step "Shared test data is identical in web/test and the Android test resources"
for d in fixture year-history; do
  diff -rq "web/test/$d" "android/app/src/test/resources/$d" || {
    echo "Shared test data differs. Copy it across:  cp -r web/test/$d android/app/src/test/resources/"; exit 1; }
done

step "Web: build dist/Epoch.html"
(cd web && node build.mjs)

if [[ "${1:-}" == "--e2e" ]]; then
  step "Web: browser walkthrough (screenshots in web/shots/)"
  (cd web && node test/e2e.mjs)
fi

step "Android: unit tests, parity check and walkthrough (screenshots in android/build/test-out/)"
(cd android && ./gradlew :app:testDebugUnitTest --console=plain -q)

printf '\nAll checks passed.\n'
