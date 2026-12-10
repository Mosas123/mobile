# Monochrome Mobile

This repository contains the native mobile apps for Monochrome for Android & iOS.

## Install

### Android

[<img src="https://github.com/ImranR98/Obtainium/blob/main/assets/graphics/badge_obtainium.png?raw=true" alt="Get it on Obtainium" height="54">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/monochrome-music/mobile)

Or download the latest APK from [Releases](https://github.com/monochrome-music/mobile/releases/latest).

### iOS

[<img src="https://img.shields.io/badge/Add_to-AltStore-018084?style=for-the-badge" alt="Add to AltStore" height="40">](https://intradeus.github.io/http-protocol-redirector?r=altstore://source?url=https://github.com/monochrome-music/mobile/releases/latest/download/source.json) [<img src="https://img.shields.io/badge/Add_to-SideStore-7D4BC8?style=for-the-badge" alt="Add to SideStore" height="40">](https://intradeus.github.io/http-protocol-redirector?r=sidestore://source?url=https://github.com/monochrome-music/mobile/releases/latest/download/source.json)

Or add this source manually in AltStore, SideStore or Feather to install and get updates:

```
https://github.com/monochrome-music/mobile/releases/latest/download/source.json
```

Or download the unsigned IPA from [Releases](https://github.com/monochrome-music/mobile/releases/latest) and sideload it manually.

## Build

| Part | Command |
| --- | --- |
| Core tests | `cd core && cargo test` |
| Android | `cd android && ./gradlew assembleRelease` |
| iOS core | `core/build-ios.sh` |
| iOS app | `cd ios && xcodegen generate`, then build the `Monochrome` scheme |

Pushing a `v*` tag builds both apps and publishes to GitHub Releases.
