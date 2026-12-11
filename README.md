# Moonlight Android

[![CI](https://github.com/moonlight-stream/moonlight-android/actions/workflows/ci.yml/badge.svg)](https://github.com/moonlight-stream/moonlight-android/actions/workflows/ci.yml)
[![Translation Status](https://hosted.weblate.org/widgets/moonlight/-/moonlight-android/svg-badge.svg)](https://hosted.weblate.org/projects/moonlight/moonlight-android/)

[Moonlight for Android](https://moonlight-stream.org) is an open source client for NVIDIA GameStream and [Sunshine](https://github.com/LizardByte/Sunshine).

Moonlight for Android will allow you to stream your full collection of games from your Windows PC to your Android device,
whether in your own home or over the internet.

Moonlight also has a [PC client](https://github.com/moonlight-stream/moonlight-qt) and [iOS/tvOS client](https://github.com/moonlight-stream/moonlight-ios).

You can follow development on our [Discord server](https://moonlight-stream.org/discord) and help translate Moonlight into your language on [Weblate](https://hosted.weblate.org/projects/moonlight/moonlight-android/).

## Downloads
* [Google Play Store](https://play.google.com/store/apps/details?id=com.limelight)
* [Amazon App Store](https://www.amazon.com/gp/product/B00JK4MFN2)
* [F-Droid](https://f-droid.org/packages/com.limelight)
* [APK](https://github.com/moonlight-stream/moonlight-android/releases)

## Building
* Install Android Studio and the Android NDK
* Run ‘git submodule update --init --recursive’ from within moonlight-android/
* In moonlight-android/, create a file called ‘local.properties’. Add an ‘ndk.dir=’ property to the local.properties file and set it equal to your NDK directory.
* Build the APK using Android Studio or gradle (prebuilt native dependencies are downloaded automatically by Gradle during the build)

## Authors

* [Cameron Gutman](https://github.com/cgutman)  
* [Diego Waxemberg](https://github.com/dwaxemberg)  
* [Aaron Neyer](https://github.com/Aaronneyer)  
* [Andrew Hennessy](https://github.com/yetanothername)

Moonlight is the work of students at [Case Western](http://case.edu) and was
started as a project at [MHacks](http://mhacks.org).

## Native GameStream microphone

On Android 6 or later, enable **Forward microphone to NVIDIA GameStream
for this run** in streaming settings and grant microphone permission.
This setting starts off for each app process. Capture starts after successful
native GameStream negotiation, shows a stream indicator, and stops when the
activity pauses or the connection ends. Reconnect to enable it again after
leaving the foreground.

Use a compatible [Windows NVIDIA GameStream host](https://github.com/Bargs/native-gamestream-microphone-host)
on a trusted private IPv4 network or separately secured tunnel. The legacy
CBC mode does not authenticate microphone packets. This path is distinct
from Sunshine microphone extensions.

The arm64 non-root debug app builds with SDK 37 and NDK 29. Physical
microphone, permission, route changes, pause and native host delivery
still need device verification.
