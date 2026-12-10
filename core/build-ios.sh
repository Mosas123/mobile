#!/bin/bash
set -euo pipefail
export PATH="$HOME/.cargo/bin:$PATH"
CORE="$(cd "$(dirname "$0")" && pwd)"
export RUSTFLAGS="${RUSTFLAGS:-} --remap-path-prefix=$HOME=/h --remap-path-prefix=$HOME/.cargo=/cargo --remap-path-prefix=$HOME/.rustup=/rustup --remap-path-prefix=$CORE=/core"
export CFLAGS="${CFLAGS:-} -ffile-prefix-map=$HOME=/h" CXXFLAGS="${CXXFLAGS:-} -ffile-prefix-map=$HOME=/h"
PKG="$CORE/apple"
BUILD="$CORE/target/apple"
cd "$CORE"
export IPHONEOS_DEPLOYMENT_TARGET="${IPHONEOS_DEPLOYMENT_TARGET:-17.0}"
for t in aarch64-apple-ios aarch64-apple-ios-sim x86_64-apple-ios; do
  cargo build --release -p mono_core --target "$t"
done
cargo build -p mono_core
mkdir -p "$BUILD/headers" "$BUILD/sim" "$PKG/Sources/MonochromeCore"
cargo run -q -p uniffi-bindgen -- generate --library target/debug/libmono_core.dylib --language swift --out-dir "$BUILD/gen"
cp "$BUILD/gen/MonoCoreFFI.h" "$BUILD/headers/"
cp "$BUILD/gen/MonoCoreFFI.modulemap" "$BUILD/headers/module.modulemap"
cp "$BUILD/gen/MonochromeCore.swift" "$PKG/Sources/MonochromeCore/"
lipo -create target/aarch64-apple-ios-sim/release/libmono_core.a target/x86_64-apple-ios/release/libmono_core.a -output "$BUILD/sim/libmono_core.a"
XCF="$(mktemp -d)/MonoCoreFFI.xcframework"
xcodebuild -create-xcframework \
  -library target/aarch64-apple-ios/release/libmono_core.a -headers "$BUILD/headers" \
  -library "$BUILD/sim/libmono_core.a" -headers "$BUILD/headers" \
  -output "$XCF"
cp -R "$XCF" "$PKG/"
