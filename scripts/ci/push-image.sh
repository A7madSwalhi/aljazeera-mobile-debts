#!/usr/bin/env bash
# يرفع صورة مفحوصة إلى Docker Hub. شغّل check-dockerhub.sh قبله.  <local image> <tag>...
set -euo pipefail
src=$1; shift
repo="${DOCKERHUB_USERNAME:?}/aljazeera-mobile-debts"
for tag in "$@"; do
  docker tag "$src" "$repo:$tag"
  docker push -q "$repo:$tag"
done
{
  echo "### Docker image"; echo
  echo '```'; for tag in "$@"; do echo "docker pull $repo:$tag"; done; echo '```'
} >> "${GITHUB_STEP_SUMMARY:-/dev/stdout}"
