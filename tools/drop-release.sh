#!/usr/bin/env bash
# Publishes the current version as a GitHub release, from a build signed on this machine.
#
#   tools/drop-release.sh
#
# 1. Builds the browser page (web/dist/Epoch.html) and the signed release APK. The APK is signed
#    with the release key from android/keystore.properties or the EPOCH_KEYSTORE variables (see
#    docs/wiki/Releasing.md). Without a release key it stops: a debug-signed APK would not install
#    over earlier versions.
# 2. Force-pushes both to the apk-drop branch with the version and the current main commit.
# 3. The "Publish APK" workflow on that branch creates the release v<version> with the changelog
#    section as notes, then updates the website.
#
# Run it after the version bump and its CHANGELOG section are pushed to main. A version that
# already has a release is skipped by the workflow.
set -euo pipefail
cd "$(dirname "$0")/.."

version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' android/app/build.gradle.kts)
commit=$(git rev-parse HEAD)
if [ -n "$(git status --porcelain)" ]; then
  echo "There are uncommitted changes; commit and push them first so the release matches main." >&2
  exit 1
fi
# The release is tagged on this commit, so it has to be on GitHub's main already.
remote_head=$(git ls-remote origin refs/heads/main | cut -f1)
if [ "$commit" != "$remote_head" ]; then
  git fetch -q origin "$remote_head" 2>/dev/null || true
  if ! git merge-base --is-ancestor "$commit" "$remote_head" 2>/dev/null; then
    echo "This commit isn't on GitHub's main yet; push it first." >&2
    exit 1
  fi
fi
if [ ! -f android/keystore.properties ] && [ -z "${EPOCH_KEYSTORE:-}" ]; then
  echo "No release key: create android/keystore.properties or set the EPOCH_KEYSTORE variables." >&2
  exit 1
fi

echo "Building Epoch $version from $commit..."
(cd web && node build.mjs >/dev/null)
(cd android && ./gradlew -q assembleRelease)
apk=android/app/build/outputs/apk/release/app-release.apk

# Refuse anything signed with a debug key.
signer=$(keytool -printcert -jarfile "$apk" 2>/dev/null | sed -n 's/^Owner: //p' | head -1)
case "$signer" in
  ""|*"Android Debug"*) echo "The APK isn't signed with the release key ($signer); not publishing." >&2; exit 1 ;;
esac

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/release" "$work/.github/workflows"
cp "$apk" "$work/release/epoch.apk"
cp web/dist/Epoch.html "$work/release/Epoch.html"
echo "$version" > "$work/release/version.txt"
echo "$commit" > "$work/release/commit.txt"
cp tools/publish-apk.yml "$work/.github/workflows/publish-apk.yml"
remote=$(git remote get-url origin)
name=$(git config user.name || echo "Epoch release")
email=$(git config user.email || echo "noreply@users.noreply.github.com")
(
  cd "$work"
  git init -q -b apk-drop
  git add -A
  git -c user.name="$name" -c user.email="$email" commit -q -m "Epoch $version (built from $commit)"
  git push -q -f "$remote" apk-drop:apk-drop
)
echo "Pushed Epoch $version to apk-drop; the Publish APK workflow will release it."
