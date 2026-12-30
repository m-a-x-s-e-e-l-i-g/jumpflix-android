#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
set -euo pipefail
cd "$(dirname "$0")"
out="${JUMPFLIX_OUT:-../build/rust-preview4}"
mkdir -p "$out"
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT
case "$(uname -s)" in
  Linux)
    cargo build --locked --release
    mkdir "$stage/Jumpflix"
    cp "${CARGO_TARGET_DIR:-target}/release/jumpflix" "$stage/Jumpflix/"
    cp README.md ../LICENSE vendor/hls-LICENSE.txt ../app/src/main/assets/licenses/BebasNeue-OFL.txt "$stage/Jumpflix/"
    tar -C "$stage" -czf "$out/jumpflix-rust-linux-$(uname -m).tar.gz" Jumpflix
    ;;
  Darwin)
    bundle="$stage/Jumpflix.app/Contents"
    mkdir -p "$bundle/MacOS" "$bundle/Resources"
    for arch in aarch64 x86_64; do
      cargo build --locked --release --target "$arch-apple-darwin"
    done
    lipo -create "${CARGO_TARGET_DIR:-target}"/{aarch64,x86_64}-apple-darwin/release/jumpflix -output "$bundle/MacOS/jumpflix"
    cp README.md ../LICENSE vendor/hls-LICENSE.txt ../app/src/main/assets/licenses/BebasNeue-OFL.txt "$bundle/Resources/"
    cp Info.plist "$bundle/Info.plist"
    plutil -lint "$bundle/Info.plist"
    codesign --force --sign - "$stage/Jumpflix.app"
    codesign --verify --strict "$stage/Jumpflix.app"
    ditto -c -k --keepParent "$stage/Jumpflix.app" "$out/jumpflix-rust-macos-universal.zip"
    ;;
  *) echo "Use package.ps1 for Windows" >&2; exit 1 ;;
esac
