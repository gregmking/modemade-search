# Architecture

One app, three looks, no backend. A question goes from the phone straight to the provider someone chose and the answer comes straight back. See [privacy](../PRIVACY.md) for what is sent and kept.

## Parts

| Part | Responsibility |
| --- | --- |
| `SearchApp` | Holds the search someone is at and what is being typed, in memory only |
| `SearchActivity`, `AskPage` | The panel, over whatever app is in use |
| `SearchSession` | Questions, answers and closer looks, and what happens when one fails |
| `Provider` | What every provider supplies: its name, where to get a key, a check of that key, and an answer as pages and text |
| `Claude`, `Grok`, `OpenAI`, `Perplexity` | One provider each: its request, its events and its errors. Nothing else names them |
| `Connection` | What providers share: sending, reading server-sent events, stopping, time limits, and one more try when told to wait a moment |
| `Responses` | Reads the events of the Responses API, which more than one provider offers, and turns links that cite a page into marks |
| `Citation` | Finds the links in a text that stand for a citation, also while it is still arriving |
| `Input` | What was said so far, as messages for an API that takes them that way |
| `Prompt` | What a provider is told besides the question. Each adds its own rule for citing |
| `Listening` | Writes down what someone says, through every pause, until they say they are done |
| `Recognizer`, `Microphone` | The phone's own speech recognition, and the sound it gets |
| `Attachment`, `Attachments`, `AttachmentReader` | Photos, PDFs and text files that go along with a question: reading them, making photos smaller, and the limits |
| `AnswerText` | Turns the answer's Markdown and citations into blocks the shared components draw |
| `Leaving`, `FinishService` | How long everything is kept after someone leaves, and a search that is still running then |
| `Settings`, `Vault` | Who answers, and a key for each provider and someone's own instructions, encrypted |
| `SettingsActivity`, `SettingsPages` | Settings, and which page they open at |
| `ProviderPages`, `ConnectPage` | Choosing who answers, at first and later on, and the page for a key |
| `AskWidget`, `AskTile` | Two of the ways in. The power button opens `SearchActivity` itself |

## One question

1. `SearchSession` adds a turn and asks the chosen `Provider` for a flow of pages found and text.
2. The provider posts to its API, with everything said since the panel opened. Citations are left out of earlier answers, because each search counts its pages anew.
3. Text and pages arrive as server-sent events. Cited pages are numbered first, in the order of the text, and a page keeps its number in the closer look.
4. If nothing came, the question goes back to the field. If something did, it stays and can be tried again.

## Talking

`Listening` keeps one microphone open and hands its sound to the phone's `SpeechRecognizer` in a segmented session, which is meant to last until the sound ends. A pause never ends the listening and never sends anything. A recognizer that gives up during one is started again on the same sound, so nothing said in between is lost.

Recognizers differ, so there are four ways to use one, tried in this order: on the device or the standard one, each with our sound or with a microphone of its own. One that turns out not to read our sound is remembered until the phone gets an update. With its own microphone a recognizer may miss a word as it starts again.

Someone who has Modemade Voice can turn it on in Settings, and it then comes before those four. `voiceApp()` finds its recognizer, which Voice hides until it has a key, and checks its certificate. The key stays there. Voice goes over everything once more at the end, so it gets up to 6 seconds for that. If it fails before it wrote a word, the phone's recognizer gets the same sound again. After that, the words stay and Search says that some may be missing.

| What ends it | What happens |
| --- | --- |
| Search | The microphone goes off, the last words get up to 3 seconds, and the question is sent |
| Stop | The same with 1 second, and the words can be edited |
| Leaving, or 2 minutes without a word | The words stay, and nothing is sent |

## Photos and files

Android's own pickers and the share sheet hand over addresses, so no permission is needed. `AttachmentReader` reads them into memory. A photo becomes a JPEG of at most 1,568 pixels, which leaves its location and other details behind. A PDF is opened once to count its pages, from a file that only exists in memory. A question takes 5 things, a PDF 50 pages, and a conversation 20 MB. Everything is sent again with each follow-up and closer look, because no provider keeps the conversation for us. `Connection` writes a request while it is sent rather than building it first, which would take several times the memory.

Prompt caching is left out: the instructions hold the time, so a follow-up would rarely find anything in the cache, and filling it costs extra.

## Providers

The panel opens once someone has chosen a provider and there is a key for it. The choice is saved last, so leaving halfway leaves none. Without the key in use, the choice comes back.

Every provider hands over text with marks such as `[web:1]`, and fails with a `Refused` that says what the trouble is. To add one, write its file, add it to the list in `SearchApp`, give it its lines in `strings.xml`, and extend `ProviderTest`. The id it keeps its key under can't change after a release.

### Perplexity

It uses the [agent API](https://docs.perplexity.ai/docs/agent-api/effort). The first answer uses the effort `fast`, and Look deeper uses `medium`. Measured on 2026-12-30 with 20 questions each: 1.3 and 5.9 seconds for a typical one, 3.0 and 15.7 for the slowest. Our instructions replace Perplexity's own, so `Prompt` has to say everything, including how to cite.

Photos go along as `input_image`. A PDF goes along as one picture per page, drawn on the phone each time it is sent. Perplexity [documents](https://docs.perplexity.ai/docs/agent-api/working-with-files) `input_file` for PDFs, but on 2026-12-30 it accepted three such questions and then ended each with `response.failed` and `invalid_request`. Pictures of the pages were answered correctly the same day. `fast` tends to search even where a photo or PDF holds the answer, whatever the instructions say. An answer that then cites nothing shows no sites.

`store: false` only keeps an answer from being fetched again. It doesn't make Perplexity forget it, so the app never says that it does.

### Claude

It uses Anthropic's [Messages API](https://platform.claude.com/docs/en/build-with-claude/streaming) with the basic [web search](https://platform.claude.com/docs/en/agents-and-tools/tool-use/web-search-tool). Claude Sonnet 5.6 gives the first answer at medium effort with at most 3 searches, and looks deeper at high effort with at most 8.

- **Citations** come as data beside a passage, so `Claude` adds the marks once the passage ends.
- **Notes** Claude writes before a search aren't part of the answer. `Found.Keep` takes the text back to the last cited passage.
- **A long search can pause.** What there is so far is sent back, and Claude goes on, at most twice. After a fallback, what the model before was thinking is left out, as Anthropic asks. The time limit is for all of it together.
- **A question Claude declines** may be taken by another Claude model in the same stream ([fallback](https://platform.claude.com/docs/en/build-with-claude/refusals-and-fallback/server-side-fallback), in beta).
- **Some errors have no code**, only words: no credit, a spending limit, and web search being turned off. If those words change, Search says that Claude isn't answering.

### Grok

It uses SpaceXSI's [Responses API](https://docs.grok.com/developers/tools/web-search) with its web search, and `Responses` reads the events here too. Grok 4.7 gives the first answer at low effort in at most 3 rounds, and looks deeper at high effort in at most 10. A round can hold several searches.

- **Citations** come as numbered links, and their only title is the number. So a source shows its address.
- **A PDF** goes along as pictures of its pages. Grok reads one only from a public address, or after an upload that it would keep.
- **A key** is checked where SpaceXSI also says whether it or its team is blocked.
- **"Created with Grok"** stands under every answer that is shared, as its brand guidelines ask. It comes with the answer as `Found.Credit`, so it is right also after someone changes provider.
- **Errors have no documented code** for an account without credit, so `Grok` goes by the words.

### OpenAI

It uses the [Responses API](https://developers.openai.com/api/docs/guides/tools-web-search) with its web search. GPT-6.2 Sol gives the first answer at medium effort with at most 4 searches or pages opened, and looks deeper at high effort with at most 12. `Responses` reads the events.

- **Citations** come as links in the text, often in brackets of their own, and as data with the page's title. The links become marks, and only once all of one has arrived. A link on words of the sentence leaves the words.
- **Notes** are marked `commentary` and skipped. Text without a citation that comes before another search is taken for a note too.
- **Pages it read but didn't cite** come without a title, so the list shows their address.
- **Photos and PDFs** go along as they are. `store: false` keeps an answer from being fetched again, but OpenAI still holds on to it for a while to check for abuse.

## Leaving

| How | What happens |
| --- | --- |
| Swipe away, Close, or Back from the answer | Erased at once |
| Home, another app, or the screen turning off | Kept for 2 minutes, and a running search carries on |
| Opening a source | Kept for up to 10 minutes |
| Turning the phone, or a change of theme | Stays |
| Android ends the app | Gone |

`Leaving` counts the app's visible pages. When the last one goes it notes the time by a clock that runs while the phone sleeps, sets a timer, and sets an alarm for the case that Android has paused the app. Coming back checks the time before anything is drawn. Android is told not to keep a picture of the panel. For a panel like that it would show a plain sheet on the way back, so one that is left for another app is put away. `SearchApp` holds what a new one needs to look the same, with the place in the answer.

Android can pause an app that is out of sight, which would cut a search short. `FinishService` prevents that. It is a [short service](https://developer.android.com/develop/background-work/services/fgs/service-types#short-service), which Android ends after about three minutes, and it runs only while a search is unfinished. Its notification never names the question.

## Ways in

All of them open `SearchActivity`. `SearchApp` holds what is asked and answered, so an answer that is still kept comes back in any of them. The activity is `singleTask`, but Android keeps one from the power button in a task of its own, so there can be two. `SearchApp.panel` is the one that was seen last, and only that one erases anything. It takes the place of another that can still be seen, unless that one opened something over itself, such as the photo picker, which Android would close along with it. That one stays, and shows nothing for as long as another is over it. The power button works through Android's choice of assistant. `AssistantService` holds that role, and `AssistantSession` opens the panel at once, or leaves an open one in use as it is. Android hands over a picture of the screen a moment later, which `Screen` keeps in memory until it is added, or the question is sent, or the panel is left. There is none on a locked phone, over the panel itself, or where an app forbids screenshots. The service names no recognizer, since Android 12 and later don't use one. It declares `usesAssistData` because Android seems to take the picture only together with details of the page, which are ignored. That hasn't been checked on a phone. `SearchActivity` also answers `ACTION_ASSIST` itself, for whatever opens an assistant that way. It starts listening at once, unless someone chose the keyboard in Settings. The first time, Android asks about the microphone, and a no chooses the keyboard. Closing that question without an answer doesn't. The microphone on One UI's widget opens it under a second name, `TalkActivity`, which no other app can use. That always starts listening, whatever the power button does, and a no to Android's question changes no setting. Before anyone has chosen who answers, both only open that choice. The other ways in always bring up the keyboard.

## Reading aloud

`Speaking` reads one answer at a time and never starts by itself. `aloud()` takes the marks and sources out of the text and cuts it into pieces. `PhoneReader` hands those to Android's text-to-speech, with the voice someone chose in Android's settings, unless the answer is in another language or that voice needs the internet. It is behind the small `Reader` interface, so another voice can take its place.

Google's natural voices in ML Kit were left out. The kit [reports usage to Google](https://developers.google.com/ml-kit/android-data-disclosure), which doesn't fit an app without analytics, adds about 9 MB, and was still an alpha in December 2026.

## Skins

The installed build decides the skin. `app/src/material` (Pixel), `app/src/nothing` and `app/src/oneui` (Samsung) each supply `SelectedSkin`, the license list, `ChoicePicture`, `KeyPicture`, where the link to a provider's keys goes, the icon, the widget's layouts, and the few words that differ. Everything else is shared and drawn with modemade-ui components. The widget takes its shapes, fonts and colors from modemade-ui's `modemade_widget_` resources.

## Startup profiles

`:baselineprofile` records which code runs as the panel opens, as a question is typed and sent, and in Settings. An emulator has no key, so the build that is recorded, and only that one, gets a choice and a made-up key from `app/src/profile`. No answer comes, so the drawing of answers is not in the profile.

## Tests

`TestApp` replaces the providers' servers with one on the same machine. `ProviderTest` is what every provider has to do. `first.sse` and `deeper.sse` are answers Perplexity gave to made-up questions. Those of the others are written after their documentation, not recorded. OpenAI's and Grok's real answers were also tried once, with a first question, a follow-up, Look deeper, a photo and a PDF. `FakeEars` stands in for the phone's microphone and recognizer, and `FakeVoice` for its text-to-speech. No key is needed to build or test. What needs a phone is in the [phone checklist](phone-checklist.md).
