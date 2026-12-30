# Modemade Search

**Ask anything, get an answer, and leave nothing behind.**

Modemade Search is a small search panel for Android. It opens over the app you are in, answers with sources from the web, and forgets it all when you close it. It is free and open source, and uses your own Claude or Perplexity API key.

There is no release yet. Until there is, you can [build it yourself](#build-it-yourself).

## Two looks

It comes in two versions with the same features. One follows Google's Material 3 Expressive design for Pixel phones. The other is made for Nothing phones. Either one runs on any phone with Android 13 or newer.

### Pixel

<img src="docs/readme/pixel-ask.png" width="240" alt="The panel, ready for a question, in the Pixel look"> <img src="docs/readme/pixel-answer.png" width="240" alt="An answer with its sources in the Pixel look"> <img src="docs/readme/pixel-settings.png" width="240" alt="Settings in the Pixel look">

### Nothing

<img src="docs/readme/nothing-ask.png" width="240" alt="The panel, ready for a question, in the Nothing look"> <img src="docs/readme/nothing-answer.png" width="240" alt="An answer with its sources in the Nothing look"> <img src="docs/readme/nothing-settings.png" width="240" alt="Settings in the Nothing look">

## Features

- Ask over any app, and read the answer as it arrives
- See which sites it came from, and open them
- Look deeper when the first answer isn't enough
- Ask follow-up questions
- Start with the power button, a widget, a Quick Settings tile or the app icon
- Say how you want to be answered, such as shorter or in metric

## Your key

You choose who answers when you first open Search, and can change it later in Settings. Either way you need a key, and your account there is charged for each question:

- **Claude:** a [Claude API key](https://platform.claude.com/keys/api-keys) that belongs to one workspace. The Claude Max plan includes [monthly API credit](https://support.claude.com/en/articles/17154008), which you claim on claude.ai first.
- **Perplexity:** a [Perplexity API key](https://console.perplexity.ai).

## Privacy

There are no accounts, ads or analytics. Your questions go from your phone to the company you chose, which may keep them. On the phone they live only in memory: closing the panel erases them, and leaving it does so after 2 minutes, or up to 10 while you read a source. The [privacy notes](PRIVACY.md) say what is sent and what is kept.

## Build it yourself

```sh
git clone --recurse-submodules https://github.com/gregmking/modemade-search.git
cd modemade-search
./gradlew :app:installMaterialDebug :app:installNothingDebug
```

This needs JDK 21 and Android SDK 37.2. `material` is the Pixel look. The [contributing guide](CONTRIBUTING.md) covers setup, tests and pull requests.

## More from Modemade

[Music](https://github.com/gregmking/modemade-music) · [Podcasts](https://github.com/gregmking/modemade-podcasts) · [Voice](https://github.com/gregmking/modemade-voice) · [Shared design system](https://github.com/gregmking/modemade-ui)

[MIT license](LICENSE) · [Third-party notices](NOTICE.md) · Not affiliated with Anthropic, Google, Nothing or Perplexity.
