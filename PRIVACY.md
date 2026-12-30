# Modemade Search privacy

Modemade Search has no account system, backend, ads, analytics or crash reporting.

Android backup is disabled. It has three permissions: internet access, and two that let a search you have left finish while the app is out of sight.

Your Perplexity key is encrypted with a key from Android Keystore and kept in the app's private storage until you remove it. It is only ever sent to Perplexity: with each question, and once to check it.

If you write instructions of your own in Settings, they are encrypted the same way and sent to Perplexity with each question.

If you make Search your phone's assistant, holding the power button only opens it. It doesn't read what is on the screen.

Each question goes straight to Perplexity (`api.perplexity.ai`) with your own key, together with the date, the time, your time zone, and what was asked and answered since the panel opened. On the phone, questions and answers live only in memory, and closing the panel erases them. If you leave without closing it, they are kept for 2 minutes, or up to 10 if you left to read one of the sources, so that you can come back to them. Then they are erased. Android may have paused the app by then, which can delay that by some minutes, but nothing older is ever shown. Text you copy or share leaves the app and is not erased. A source opens in your browser, which then handles it like any other page. Perplexity may keep them, even after they're gone from the phone: the app asks for them not to be offered for retrieval, which is not the same as deleting them.
