# Architecture

One app, two looks, no backend. A question goes from the phone straight to Perplexity and the answer comes straight back. See [privacy](../PRIVACY.md) for what is sent and kept.

## Parts

| Part | Responsibility |
| --- | --- |
| `SearchApp` | Holds the search someone is at and what is being typed, in memory only |
| `SearchActivity`, `AskPage` | The panel, over whatever app is in use |
| `SearchSession` | Questions, answers and closer looks, and what happens when one fails |
| `Perplexity`, `EventReader` | The request, and its answer as it arrives |
| `Prompt` | What Perplexity is told besides the question |
| `AnswerText` | Turns the answer's Markdown and citations into blocks the shared components draw |
| `Leaving`, `FinishService` | How long everything is kept after someone leaves, and a search that is still running then |
| `Settings`, `Vault` | The key and someone's own instructions, encrypted |
| `SettingsActivity`, `SettingsPages`, `ConnectPerplexity` | Settings, and the page for the key |
| `AskWidget`, `AskTile` | Two of the ways in. The power button opens `SearchActivity` itself |

## One question

1. `SearchSession` adds a turn and asks `Perplexity` for a flow of pages found and text.
2. `Perplexity` posts to the [agent API](https://docs.perplexity.ai/docs/agent-api/effort) with everything said since the panel opened. Citations are left out of earlier answers, because each search counts its pages anew.
3. Text and pages arrive as server-sent events. Cited pages are numbered first, in the order of the text, and a page keeps its number in the closer look.
4. If nothing came, the question goes back to the field. If something did, it stays and can be tried again.

The first answer uses the effort `fast`, and Look deeper uses `medium`. Measured on 2026-12-30 with 20 questions each: 1.3 and 5.9 seconds for a typical one, 3.0 and 15.7 for the slowest. Our instructions replace Perplexity's own, so `Prompt` has to say everything, including how to cite.

`store: false` only keeps an answer from being fetched again. It doesn't make Perplexity forget it, so the app never says that it does.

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

All of them open `SearchActivity`, which is `singleTask`, so an answer that is still kept comes back. The power button works through Android's choice of assistant: an activity for `ACTION_ASSIST` can hold that role without being a voice service. The extras Android sends along are ignored.

## Skins

The installed build decides the skin. `app/src/material` (Pixel) and `app/src/nothing` each supply `SelectedSkin`, the license list, `KeyPicture`, the icon, the widget's layouts, and the few words that differ. Everything else is shared and drawn with modemade-ui components. The widget takes its shapes, fonts and colors from modemade-ui's `modemade_widget_` resources.

## Startup profiles

`:baselineprofile` records which code runs as the panel opens, as a question is typed and sent, and in Settings. An emulator has no key, so the build that is recorded, and only that one, gets a made-up key from `app/src/profile`. No answer comes, so the drawing of answers is not in the profile.

## Tests

`TestApp` replaces Perplexity with a server on the same machine. `first.sse` and `deeper.sse` are answers Perplexity gave to made-up questions. No key is needed to build or test. What needs a phone is in the [phone checklist](phone-checklist.md).
