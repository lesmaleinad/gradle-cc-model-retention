#!/bin/bash
cd "$(dirname "$0")" || exit 1
for release in "" clear snapshot; do
  rm -rf .gradle/configuration-cache
  echo "./gradlew :p300:countProjects ${release:+-Drelease=$release}"
  for run in miss hit; do
    ./gradlew -q :p300:countProjects ${release:+-Drelease=$release} 2>&1 | sed "s/^/  $run: /"
  done
done
