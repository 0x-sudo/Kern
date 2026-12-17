# Kern

**An offline Android keyboard for typing and optional dictation.**

Android 12+ · ARM64 · No account · Offline typing · Optional downloads

[![Kern APK build](https://github.com/0x-sudo/Kern/actions/workflows/kern-apk.yml/badge.svg?branch=main)](https://github.com/0x-sudo/Kern/actions/workflows/kern-apk.yml) · **[Download Kern.apk from Releases](https://github.com/0x-sudo/Kern/releases/latest/download/Kern.apk)**

<p align="center">
  <a href=".github/assets/kern/lagoon.png"><img src=".github/assets/kern/lagoon.png" width="48%" alt="Lagoon with suggestions for dream"></a>
  <a href=".github/assets/kern/iris.png"><img src=".github/assets/kern/iris.png" width="48%" alt="Iris suggesting moonlight"></a>
</p>
<p align="center">
  <a href=".github/assets/kern/fern.png"><img src=".github/assets/kern/fern.png" width="48%" alt="Fern with pill-shaped keys"></a>
  <a href=".github/assets/kern/apricot.png"><img src=".github/assets/kern/apricot.png" width="48%" alt="Apricot suggesting warmth"></a>
</p>

## Why Hex?

[Hex](https://github.com/anomalyco/hex) already handles the hard parts of typing. It supports swipe typing, uses where you tap to fix typos, and turns speech into text on your phone. We chose it so we could keep those features and focus on privacy, comfort and control.

## What Kern adds

| You want to… | Kern lets you… |
| --- | --- |
| Type with one hand | Move the keys to either side, split the layout or adjust it to your thumb. |
| Make keys easier to read | Use Android’s colors, change key shapes and size, or reduce motion. |
| Type differently in each app | Set up Chat, Work, Code and Private profiles. Turn on Shield to pause learning and clipboard history. |
| Fix text quickly | Slide on Space to move the cursor. Preview edits and undo them. |
| Stay offline | Type without Network or microphone access. Add voice only if you need it. |

## Get started

1. Install the signed `Kern.apk` and open **Kern**.
2. Enable Kern in Android’s keyboard settings and select it.
3. Open **Appearance** to choose a font or **Reach and gestures** to adjust the fit.

Kern follows Android’s colors and light or dark mode by default. In **Appearance → Font**, choose **Google Sans Flex**, **System**, or import a trusted TTF or OTF file for the keyboard. Kern stores one local font up to 8 MB. **Appearance → Colors** lets you pick a palette for each profile.

**Appearance → Icons** switches between six [Solar](https://github.com/saoudi-h/solar-icons) styles. Bold Duotone is the default. Icons by [480 Design](https://www.figma.com/community/file/1166831539721848736), adapted for Android under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

Under **Keyboard**, turn **Key sounds** and **Haptics** on or off independently. Key sounds start off unless you previously chose a custom click volume.

## Languages & models

These controls are in the 0.2.5 build on `main`. The [0.2.3 release](https://github.com/0x-sudo/Kern/releases/tag/v0.2.3) still bundles dictionaries and Whisper Tiny and has no internet permission.

English typing and Polish suggestions are included. **Settings → Languages & models** lets you choose any combination of dictionaries, dictation and rewriting. Tap **Review** to see the total size. Nothing downloads until you confirm.

- **Typing:** German, Spanish, French, Italian, Norwegian Bokmål and Portuguese. Choose the matching keyboard layout to use a dictionary.
- **Voice:** start with **Whisper Tiny**. Whisper Small takes priority if enabled. Parakeet is for English only.
- **Writing:** Qwen needs about 6 GB of RAM. Review its suggestions before use.

**Upgrading from 0.2.3 or 0.2.4?** Your settings stay. Install any previously bundled language or voice packs you want to keep using. Existing compatible imports stay on device.

## Privacy

Android grants internet access to the whole app, including the keyboard. Kern contacts GitHub only for a batch you approve. GitHub sees your IP address and requested files. Typing and voice processing stay on device. The app you type into still receives your text.

Use **App permissions** to turn Network off on GrapheneOS after downloading. For offline import, transfer a [verified pack](https://github.com/0x-sudo/Kern/releases/tag/packs-v1) to Downloads. Select that one pack, then **Review → Import**. Kern checks each file against a SHA-256 hash in the app.

On **GrapheneOS**, you can keep Network and Sensors off. Secure Paste can block clipboard previews. Use the receiving app’s **Paste** action if needed.

[Privacy details](android/app/src/privatePolicy/privacy-policy.txt) · [Build and sync](android/KERN.md) · [Credits](android/app/src/main/assets/licenses/credits.txt) · [MIT license](LICENSE)
