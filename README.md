# Modemade Search

**Ask anything, get an answer, and leave nothing behind.**

A small search panel for Android that opens over the app you are in and answers with sources from the web. It is being built: you can ask, read the answer and its sources, look deeper and ask a follow-up, and open it with the power button, a widget or a tile. There is no release yet.

It needs a Perplexity API key of your own, and Perplexity charges your account for each question.

Like the other Modemade apps, it comes in two looks with the same features. One follows Google's Material 3 Expressive design for Pixel phones. The other is made for Nothing phones.

## Build it yourself

```sh
git clone --recurse-submodules https://github.com/gregmking/modemade-search.git
cd modemade-search
./gradlew :app:installMaterialDebug :app:installNothingDebug
```

This needs JDK 21 and Android SDK 37.2. `material` is the Pixel look. The [contributing guide](CONTRIBUTING.md) covers setup, tests and pull requests.

## More from Modemade

[Music](https://github.com/gregmking/modemade-music) · [Podcasts](https://github.com/gregmking/modemade-podcasts) · [Voice](https://github.com/gregmking/modemade-voice) · [Shared design system](https://github.com/gregmking/modemade-ui)

[MIT license](LICENSE) · [Third-party notices](NOTICE.md) · Not affiliated with Google, Nothing or Perplexity.
