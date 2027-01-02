# Modemade Search

**Ask anything, get an answer, and leave nothing behind.**

Modemade Search is a small search panel for Android. It opens over the app you are in, answers with sources from the web, and forgets it all when you close it. It is free and open source, and uses your own Claude, Grok, OpenAI or Perplexity API key.

[![Latest release](https://img.shields.io/github/v/release/gregmking/modemade-search?style=flat-square&label=release&color=3DDC84)](https://github.com/gregmking/modemade-search/releases/latest) [![Android 13+](https://img.shields.io/badge/Android-13%2B-3DDC84?style=flat-square)](#get-the-app) [![MIT license](https://img.shields.io/badge/license-MIT-222222?style=flat-square)](LICENSE) [![Build status](https://github.com/gregmking/modemade-search/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/gregmking/modemade-search/actions/workflows/ci.yml)

## Three looks

Every release comes in three versions with the same features. One follows Google's Material 3 Expressive design for Pixel phones, one is made for Nothing phones, and one follows Samsung's One UI. Each of them runs on any phone with Android 13 or newer.

### Pixel

<img src="docs/readme/pixel-ask.png" width="240" alt="The panel, ready for a question, in the Pixel look"> <img src="docs/readme/pixel-answer.png" width="240" alt="An answer with its sources in the Pixel look"> <img src="docs/readme/pixel-settings.png" width="240" alt="Settings in the Pixel look">

### Nothing

<img src="docs/readme/nothing-ask.png" width="240" alt="The panel, ready for a question, in the Nothing look"> <img src="docs/readme/nothing-answer.png" width="240" alt="An answer with its sources in the Nothing look"> <img src="docs/readme/nothing-settings.png" width="240" alt="Settings in the Nothing look">

### One UI

<img src="docs/readme/oneui-ask.png" width="240" alt="The panel, ready for a question, in the One UI look"> <img src="docs/readme/oneui-answer.png" width="240" alt="An answer with its sources in the One UI look"> <img src="docs/readme/oneui-settings.png" width="240" alt="Settings in the One UI look">

## Features

- Ask over any app, and read the answer as it arrives
- See which sites it came from, and open them
- Add photos, PDFs and text files, or share them from another app
- Ask about what's on your screen: hold the power button and add it to your question
- Talk instead of typing, and take your time: a pause never sends anything
- Let [Modemade Voice](https://github.com/gregmking/modemade-voice) write down what you say, if you use it
- Listen to an answer instead of reading it
- Look deeper when the first answer isn't enough
- Ask follow-up questions
- Start with the power button, a widget, a Quick Settings tile or the app icon
- Say how you want to be answered, such as shorter or in metric

## Get the app

1. Open the [latest release](https://github.com/gregmking/modemade-search/releases/latest).
2. Download the file ending in `Pixel.apk`, `Nothing.apk` or `OneUI.apk`.
3. Open it on your phone and allow the install if Android asks.

Modemade Search needs Android 13 or newer and a [key](#your-key).

You can switch looks at any time by installing another file over the one you have. Your keys and settings stay.

## Your key

You choose who answers when you first open Search, and can change it later in Settings. Whoever it is, you need a key, and your account there is charged for each question:

- **Claude:** a [Claude API key](https://platform.claude.com/keys/api-keys) that belongs to one workspace. The Claude Max plan includes [monthly API credit](https://support.claude.com/en/articles/17154008), which you claim on claude.ai first.
- **Grok:** a [Grok API key](https://console.x.ai/team/default/api-keys). SpaceXSI offers this API for business use and bills it separately from a Grok subscription.
- **OpenAI:** an [OpenAI API key](https://platform.openai.com/api-keys). ChatGPT Pro and Business include [monthly API credit](https://developers.openai.com/api/docs/guides/chatgpt-api-credits), which you claim in ChatGPT’s billing settings first.
- **Perplexity:** a [Perplexity API key](https://console.perplexity.ai).

## Privacy

There are no accounts, ads or analytics. Your questions go from your phone to the company you chose, which may keep them. On the phone they live only in memory: closing the panel erases them, and leaving it does so after 2 minutes, or up to 10 while you read a source. The [privacy notes](PRIVACY.md) say what is sent and what is kept.

## Build it yourself

```sh
git clone --recurse-submodules https://github.com/gregmking/modemade-search.git
cd modemade-search
./gradlew :app:installMaterialDebug :app:installNothingDebug :app:installOneuiDebug
```

This needs JDK 21 and Android SDK 37.2. `material` is the Pixel look. The [contributing guide](CONTRIBUTING.md) covers setup, tests and pull requests.

## More from Modemade

[Music](https://github.com/gregmking/modemade-music) · [Podcasts](https://github.com/gregmking/modemade-podcasts) · [Voice](https://github.com/gregmking/modemade-voice) · [Reader](https://github.com/gregmking/modemade-reader) · [Shared design system](https://github.com/gregmking/modemade-ui)

[MIT license](LICENSE) · [Third-party notices](NOTICE.md) · Not affiliated with Anthropic, Google, Nothing, OpenAI, Perplexity, Samsung or SpaceXSI.
