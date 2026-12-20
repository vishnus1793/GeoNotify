#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to Android SDK directory}"
export PATH="$(go env GOPATH)/bin:$PATH"
if [[ ! -f go.mod ]]; then go mod init geonotify.local/native; fi
go get go.mau.fi/whatsmeow@latest github.com/mattn/go-sqlite3@latest
go install golang.org/x/mobile/cmd/gomobile@latest
go install golang.org/x/mobile/cmd/gobind@latest
go mod tidy
gomobile init
mkdir -p ../app/libs
gomobile bind -target=android/arm64,android/arm,android/amd64 -androidapi=29 -javapkg=com.geonotify.nativewa -o ../app/libs/whatsapp.aar ./bridge
