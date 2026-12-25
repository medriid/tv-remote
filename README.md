<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/art/banner-dark.svg">
  <img src="docs/art/banner-light.svg" width="100%" alt="TV Remote: your phone, for the big screen">
</picture>

<br><br>

[![Download](https://img.shields.io/badge/Download_APK-F2F2F3?style=for-the-badge&logo=android&logoColor=0C0C0D)](https://github.com/medriid/tv-remote/releases)
&nbsp;
![Android 8+](https://img.shields.io/badge/Android-8%2B-1C1C1F?style=for-the-badge)
&nbsp;
[![GPL-3.0](https://img.shields.io/badge/GPL--3.0-1C1C1F?style=for-the-badge)](LICENSE)

<br>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/art/phones-dark.webp">
  <img src="docs/art/phones-light.webp" width="88%" alt="The Apps, Remote and Controls pages">
</picture>

<br><br>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/art/tiles-dark.svg">
  <img src="docs/art/tiles-light.svg" width="100%" alt="Swipe, tap and hold. Exact volume. Type with a real keyboard. Talk to it. Lock screen remote. Apps. Share links. Sleep timer. Many TVs. No ads, no account, no tracking.">
</picture>

<br><br>

## Three steps

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/art/steps-dark.svg">
  <img src="docs/art/steps-light.svg" width="100%" alt="1. Install. 2. Pick your TV. 3. Type its code.">
</picture>

<br><br>

## Which TVs

| | Google TV, Android TV | Sony BRAVIA |
|:--|:-:|:-:|
| Pad, keys, power, playback | ● | ● |
| Typing and voice | ● | ● |
| Volume | in steps | to the exact level |
| Apps | the ones you add or open | the TV's own list |
| HDMI inputs, sound output, picture off | | ● |

No developer mode, no cable, nothing to install on the TV.

<br>

<details>
<summary><b>Everything it does</b></summary>

<br>

<div align="left">

**Pad** · swipe to move, further for more, rest to keep going · tap for OK, hold for a long OK · or arrows and OK as buttons

**Keys** · Back, Home, Mute and Power with real long presses · numbers, channels, guide, info, colours · play, skip, rewind, subtitles, audio

**Volume** · drag to a level or tap to step · the phone's own volume buttons

**Typing** · the keyboard opens when the TV asks for text · recent texts, never passwords

**Voice** · hold the microphone and talk to the TV's assistant

**Apps** · open, pin, add by package name or link · share a link from any app to open it on the TV

**Without opening the app** · lock screen, Quick Settings tile, home screen widget, sleep timer

**TVs** · several, found by themselves, found again at a new address, woken over the network

**Yours** · light, dark, black · swipe speed · volume on either side · vibration · screen kept on

</div>
</details>

<details>
<summary><b>Build it</b></summary>

<br>

JDK 21 and the Android SDK, then:

```sh
./gradlew assembleDebug testDebugUnitTest
```

</details>

<br>

<sub>
<a href="LICENSE">GPL-3.0</a> · Icons by <a href="https://lucide.dev">Lucide</a> · DM Sans and Space Grotesk (<a href="licenses">licences</a>)<br>
Protocol learned from <a href="https://github.com/tronikos/androidtvremote2">androidtvremote2</a> · Not affiliated with Google or Sony
</sub>

</div>
