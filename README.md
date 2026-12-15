# FeedWatch

Android app to view [NDI®](https://ndi.video/) or UVC (**U**SB **V**ideo **C**lass) feeds on an Android phone, with the
monitoring tools of a field monitor. The same app also runs on [Android TV](#android-tv), operated with the remote.

- **[Try the live demo](https://feedwatch.daubli.de)**: the app runs right in your browser, with virtual sources and all
  monitoring tools.
- **[Download the latest APK](https://github.com/daubli/FeedWatch/releases/latest)** from the releases page. The app
  runs on Android 7.1 (API level 25) and newer, on phones, tablets and Android TV.

## Contents

- [Features](#features)
- [Building from source](#building-from-source)
- [FAQ](#faq)
- [Project status](#project-status)
- [License](#license)

## Features

### Sources

- **NDI® High Bandwidth** and **NDI® HX** (H.264, HEVC) sources from the network. High Bandwidth streams can be
  network-intensive, so a **USB-C Ethernet adapter** is strongly recommended for them. See
  [Is NDI® HX supported?](#is-ndi-hx-supported)
- **Additional NDI® senders** outside mDNS discovery can be added by their IP address in the Settings.
- **NDI® Discovery Server**: enter one or more servers in the Settings to find senders through them in addition to
  mDNS, e.g. on a network that filters multicast. The NDI® library reads the server when the app starts, so the app
  offers a restart after a change.
- **Low Bandwidth Mode** uses the NDI® proxy stream instead of full resolution, for phones on Wi-Fi.
- **UVC capture cards**, such as USB HDMI grabbers, show up as sources as soon as they are plugged in. See
  [Which UVC capture cards work?](#which-uvc-capture-cards-work)
- **Default source**: long-press a source to open it automatically when the app starts, after a short countdown.

### Monitoring tools

Tap a tool button to turn the tool on or off, long-press it for its settings.

| Tool              | What it does                                                                                           |
|-------------------|--------------------------------------------------------------------------------------------------------|
| **Focus peaking** | Marks edges by their sharpness, not by their contrast, in red, yellow or blue, with adjustable sensitivity |
| **Zebra**         | Stripes above a threshold from 50 to 100 IRE, 95 IRE by default                                        |
| **Waveform**      | Luma or RGB; drag to move it, pinch to resize it                                                       |
| **Vectorscope**   | Rec. 709 with targets for the 75% color bars and a skin tone line, trace in color or white, zoom 1× or 2× |
| **Framing guides** | Rule of thirds or center cross, frame lines for 2.39:1, 4:3 or 9:16, a 90% title safe area, in white, yellow or red |

### Stream

- **NDI® tally**: red for program, green for preview, in the top bar and as a border around the picture.
- **PTZ camera control**: NDI® cameras that can be steered get a PTZ button. Tap it to steer the camera, long-press it
  to pick how and the top speed (10 to 100%):
  - **Buttons**: a direction pad with auto focus in its middle, zoom on its left and focus on its right. A move lasts
    while the button is held. Drag the panel by its grip to place it anywhere over the picture.
  - **Gestures**: drag on the picture like a joystick, the camera moves the way the finger went and faster the further
    it goes. Pinch to zoom, double-tap for auto focus.

  Every move stops when the control is turned off, the stream is closed or it shrinks into picture-in-picture.
- **Audio**: NDI® audio in sync with the picture, with a stereo level meter and a jitter buffer of 50 to 200 ms. Muted,
  the picture is shown with the lowest latency. For UVC sources the card's USB audio input is played and metered as
  well. This needs the microphone permission, which the app asks for together with the camera permission.
- **Audio settings** (long-press AUDIO):
  - **NDI® level**: senders differ in which of their levels they put at NDI®'s reference, so the level can be picked
    as in NDI® Studio Monitor: +20 dB (full scale), +10 dB, +6 dB (EBU), +2 dB (EBU R68, e.g. Avid Media Composer
    at -18 dBFS) or 0 dB (SMPTE). It is kept per source.
  - **Meter**: Peak shows the sample peaks in dBFS with peak hold, VU the average level with VU ballistics, with 0 VU at
    -20 dBFS (SMPTE RP 155) or -18 dBFS (EBU R 68). Off leaves its place to the tools.
  - **Show**: with the controls, or always, so the meter stays over the picture when the controls hide.
  - **Place and orientation**: drag the meter off the bar to let it float over the picture, lying or upright; Place
    puts it back on the bar or sets it free.
- **Resolution** (UVC only): tap the resolution chip in the top bar to pick 480p, 576p, 720p or 1080p. The choice is
  stored and the stream is reopened with it; if the card does not offer that height, the closest one is used.
- **Stream statistics**: frame rates, dropped and skipped frames, bandwidth and audio buffer, updated twice a second.
  For UVC sources also the data rate and the time to copy a frame.
- **Viewer mode**: only the picture, with the close and audio buttons.
- **Touch lock**: the lock at the end of the top bar blocks all touches on the stream, the back gesture included, e.g.
  while the phone sits on a rig. A touch only brings up the lock; hold it for a second to unlock.
- **Split screen, pop-up window and picture-in-picture**: the stream can sit next to the source list in a split screen
  or a pop-up window, and a source picked in the list switches the open stream. When you leave the app, e.g. with the
  home button, the stream shrinks into a picture-in-picture window (Android 8 and newer) that shows only the picture
  and the tally.
- **Receiver control**: with an NDI® Discovery Server set, FeedWatch registers there as a receiver under the device's
  name. Controllers such as NDI® Discovery see which source it shows and can switch it to another source or disconnect
  it. Two switches in the Settings turn the advertising and the control off.

### Android TV

FeedWatch shows up in the Android TV launcher and works entirely with the D-pad remote, so a TV can serve as a large
NDI® monitor.

- **Viewer mode is on by default** on a TV, since it shows the feed rather than being used to set up the shot. Once
  turned off in the Settings, it stays off.
- **In the stream**, OK or an arrow key brings up the monitoring tools, long-press OK opens a tool's settings, and Back
  hides the tools before it closes the stream.
- **In the source list**, long-press OK to set the default source. Any key cancels its countdown.
- **Touch lock and picture-in-picture** are for phones and tablets. A TV has no touch lock, and the stream keeps the
  TV's own behavior when the app is left.
- **The audio meter stays on the bar** on a TV, since it is placed by dragging.
- **PTZ cameras are steered with the remote**: the arrow keys pan and tilt while held, OK switches them to zoom (up and
  down) and focus (right is closer), holding OK focuses automatically. Channel up and down zoom at any time, Back ends
  the control. Gestures are not offered on a TV. The PTZ button shows once viewer mode is turned off.

Tested on a Philips TV with Android 12. The APK is the same as for phones; install it on the TV by sideloading.

## Building from source

### Requirements

- Java Development Kit (JDK) 17
- Android SDK Platform 36, NDK 27.3.13750724 and CMake 3.22.1
- NDI SDK for Android

### 1. Set up JDK 17

Build the project with JDK 17, like the release workflow does. If your default JDK is a different one, point Gradle to
JDK 17:

```sh
./gradlew -Dorg.gradle.java.home=<JDK_17_HOME> assembleDebug
```

The JDK only runs the build. The app itself is compiled for Java 8.

### 2. Install the Android SDK components

Install Android SDK Platform 36 and, from the SDK Manager's SDK Tools, NDK 27.3.13750724 and CMake 3.22.1. See
[Set up the Android 16 SDK](https://developer.android.com/about/versions/16/setup-sdk).

### 3. Add the NDI SDK for Android

`libndi.so` and the NDI headers are not part of this repository. Download the NDI SDK for Android from the
[official site](https://ndi.video/for-developers/ndi-sdk/download/) and run its installer, which asks you to accept the
NDI SDK license. Then copy the headers and the libraries of the Android ABIs into the project:

```sh
cp "<NDI_SDK_INSTALL_DIR>/NDI SDK for Android/include/"* app/src/main/cpp/include/
cp -R "<NDI_SDK_INSTALL_DIR>/NDI SDK for Android/lib/"* app/src/main/jniLibs/
```

### 4. Build

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

## FAQ

### Is NDI® HX supported?

Yes, with the standard NDI® SDK, for H.264 and HEVC video and AAC audio. The device's own hardware decoders do the
decoding.

libndi does not decode NDI® HX itself. It loads FFmpeg at runtime, as `libavcodec-ndi.so.61` and
`libavutil-ndi.so.59`, and hands it the compressed frames. FeedWatch brings a small FFmpeg build under these names that
contains none of FFmpeg's own decoders, only its wrappers around Android's MediaCodec. So FFmpeg passes each frame on
to the device's decoder and returns the decoded picture to libndi, which delivers it like any other NDI® frame. Two
patches fit FFmpeg to what libndi passes:

- The AAC wrapper answers to the name `aac` and reads sample rate and channels from the stream's configuration.
- Some cameras send extradata of nothing but zero bytes, because their parameter sets come in the stream. FFmpeg
  ignores it instead of rejecting every frame.

An APK only carries files that end in `.so`, so the app loads both libraries before libndi. The dynamic linker then
matches libndi's lookup by their SONAME.

The FFmpeg libraries are not part of this repository. Build them with `ffmpeg/build-android.sh` (see
[ffmpeg/README.md](ffmpeg/README.md)); without them, HX sources show libndi's "decoder not found" picture. FFmpeg and
the two patches are licensed under the LGPL 2.1 or later.

### Do I need Ethernet, or does Wi-Fi work?

NDI® High Bandwidth streams need a lot of bandwidth, so a USB-C Ethernet adapter gives the most stable picture. On
Wi-Fi, turn on **Low Bandwidth Mode** to receive the sender's proxy stream instead. NDI® HX streams are compressed and
need far less bandwidth.

### My NDI® sender does not show up in the source list

Sources are found by mDNS. Some networks, especially Wi-Fi networks with multicast filtering, do not pass mDNS traffic.
Add the sender by its IP address in the Settings, or, if the network has an NDI® Discovery Server, enter the server
there.

### Which UVC capture cards work?

Capture goes through [libuvc](https://github.com/libuvc/libuvc), so cards that stream over isochronous endpoints work
as well as bulk-only ones. The frame size is chosen from the formats the card actually reports, and MJPEG is preferred.
Tested with a low-cost UGREEN Video Capture Card and a MACROSILICON MS2109 based HDMI grabber.

### A UVC card shows no picture and logcat says `failed start_streaming (-5)`

The card got stuck, usually because an app was killed while it was streaming. Unplug the card and plug it in again; it
needs its power cycled.

### A UVC card does not open at all

Another app that opens USB cameras when they are attached can hold the card. Close it or keep it from opening the card.

## License

This project is licensed under the Apache License 2.0. See the included [LICENSE](LICENSE) file.

The app shows the licenses of the libraries it bundles under About → Third-party licenses: the NDI® SDK, Bonjour,
FFmpeg, the USB capture libraries and the rest.

NDI® is a registered trademark of Vizrt NDI AB. Visit [ndi.video](https://ndi.video/) for details.
