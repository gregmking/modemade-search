# Modemade Search privacy

Modemade Search has no account system, backend, ads, analytics or crash reporting.

Android backup is disabled. It has three permissions: internet access, and two that let a search you have left finish while the app is out of sight.

You choose who answers, Claude or Perplexity, and connect it with your own key. Each key is encrypted with a key from Android Keystore and kept in the app's private storage until you remove it. It is only ever sent to the company it belongs to: with each question, and once to check it. Search never turns to the other one by itself.

If you write instructions of your own in Settings, they are encrypted the same way and sent along with each question.

If you make Search your phone's assistant, holding the power button only opens it. It doesn't read what is on the screen.

Each question goes straight to the company you chose, Anthropic (`api.anthropic.com`) for Claude or Perplexity (`api.perplexity.ai`), together with the date, the time, your time zone, and what was asked and answered since the panel opened. If you change provider while an answer is open, a follow-up sends that conversation to the new one. On the phone, questions and answers live only in memory, and closing the panel erases them. If you leave without closing it, they are kept for 2 minutes, or up to 10 if you left to read one of the sources, so that you can come back to them. Then they are erased. Android may have paused the app by then, which can delay that by some minutes, but nothing older is ever shown. Text you copy or share leaves the app and is not erased. A source opens in your browser, which then handles it like any other page.

The company you chose may keep your questions and its answers, even after they're gone from the phone:

- **Anthropic** says it deletes them [within 30 days](https://privacy.claude.com/en/articles/7996866-how-long-do-you-store-my-organization-s-data), with exceptions such as questions flagged for breaking its rules.
- **Perplexity** gives no general time for deleting them. The app asks for them not to be offered for retrieval, which is not the same.
