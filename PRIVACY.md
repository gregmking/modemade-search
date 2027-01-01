# Modemade Search privacy

Modemade Search has no account system, backend, ads, analytics or crash reporting.

Android backup is disabled. It has four permissions: internet access, two that let a search you have left finish while the app is out of sight, and the microphone, which Android asks you about when you first tap the microphone or hold the power button.

You choose who answers, Claude, Grok, OpenAI or Perplexity, and connect it with your own key. Each key is encrypted with a key from Android Keystore and kept in the app's private storage until you remove it. It is only ever sent to the company it belongs to: with each question, and once to check it. Search never turns to another one by itself.

If you write instructions of your own in Settings, they are encrypted the same way and sent along with each question.

If you make Search your phone's assistant, Android gives it a picture of the screen when you hold the power button. The picture stays on your phone, in memory only, unless you add it to your question. Then it goes along with your question like any other photo. Otherwise it is erased when you send your question, close the panel or leave it. Android also passes on some details about the page you were on, such as its address. Search doesn't look at them. You can turn both off in Android's settings for the assistant.

Holding the power button starts listening right away, unless you choose the keyboard in Settings. So does the microphone on the widget of the One UI version, whatever you chose. If you talk instead of typing, the speech recognition built into your phone writes down what you say. Search uses the one that works on the phone itself where there is one for your language. Otherwise it uses your phone's standard one, which may send what you say to the company that makes it, usually Google. Search shows when the microphone is on, keeps no sound, and turns the microphone off when you tap Stop or Search, when you leave, and after 2 minutes without a word. Nothing you say is sent as a question until you tap Search.

If you have Modemade Voice with its own Gemini key, you can turn on **Use Modemade Voice** in Settings. Search then sends what the microphone hears to that app on your phone, which passes it on to Google with your key and keeps none of it. Search checks that it is the real one, and never sees the key. If Voice can't be reached, your phone's own speech recognition takes over.

You can add photos, PDFs and text files to a question, or share them to Search from another app. Search only sees what you pick or share. Photos are made smaller, and what their file says about where and when they were taken is left out. A PDF or text file is sent as it is, except that Grok and Perplexity get pictures of a PDF’s pages. They go to the company that answers, together with the question and with each follow-up, are kept only in memory, and are erased with the answer.

If you tap Listen, the text-to-speech voice set up on your phone reads the answer aloud. Search picks one that works without the internet where your phone has one for that language. Otherwise that voice may send the answer to the company that makes it. Search works out the language on the phone. Reading stops when you tap Stop, leave, talk or ask something else.

Each question goes straight to the company you chose, Anthropic (`api.anthropic.com`) for Claude, SpaceXSI (`api.grok.com`) for Grok, OpenAI (`api.openai.com`) or Perplexity (`api.perplexity.ai`), together with the date, the time, your time zone, and what was asked, added and answered since the panel opened. If you change provider while an answer is open, a follow-up sends that conversation to the new one. On the phone, questions and answers live only in memory, and closing the panel erases them. If you leave without closing it, they are kept for 2 minutes, or up to 10 if you left to read one of the sources, so that you can come back to them. Then they are erased. Android may have paused the app by then, which can delay that by some minutes, but nothing older is ever shown. Text you copy or share leaves the app and is not erased. A source opens in your browser, which then handles it like any other page.

The company you chose may keep your questions and its answers, even after they're gone from the phone:

- **Anthropic** says it deletes them [within 30 days](https://privacy.claude.com/en/articles/7996866-how-long-do-you-store-my-organization-s-data), with exceptions such as questions flagged for breaking its rules.
- **OpenAI** keeps them [for up to 30 days](https://developers.openai.com/api/docs/guides/your-data) to check for abuse, longer where the law or a safety case requires it. The app asks it not to store them for anything else.
- **SpaceXSI** keeps them for [30 days](https://docs.x.ai/docs/resources/faq-api/security) to check for abuse. The app asks it not to store them for anything else.
- **Perplexity** gives no general time for deleting them. The app asks for them not to be offered for retrieval, which is not the same.
