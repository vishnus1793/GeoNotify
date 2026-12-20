#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
kotlinc app/src/main/java/com/geonotify/attendance/Rule.kt tests/RuleTest.kt -include-runtime -d "$tmp/rule-tests.jar"
java -jar "$tmp/rule-tests.jar"
