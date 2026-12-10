# Monochrome Mobile

This repository contains the native mobile apps for Monochrome for Android & iOS.

## Install

### Android

[<img src="https://github.com/ImranR98/Obtainium/blob/main/assets/graphics/badge_obtainium.png?raw=true" alt="Get it on Obtainium" height="54">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/monochrome-music/mobile)

Or download the latest APK from [Releases](https://github.com/monochrome-music/mobile/releases/latest).

### iOS

Download the unsigned IPA from [Releases](https://github.com/monochrome-music/mobile/releases/latest) and sideload it with AltStore/SideStore/etc.

## Build

| Part | Command |
| --- | --- |
| Core tests | `cd core && cargo test` |
| Android | `cd android && ./gradlew assembleRelease` |
| iOS core | `core/build-ios.sh` |
| iOS app | `cd ios && xcodegen generate`, then build the `Monochrome` scheme |

Pushing a `v*` tag builds both apps and publishes to GitHub Releases.
