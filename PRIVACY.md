# Modemade Search privacy

Modemade Search has no account system, backend, ads, analytics or crash reporting.

Android backup is disabled. Its one permission is internet access.

Your Perplexity key is encrypted with a key from Android Keystore and kept in the app's private storage until you remove it. It is only ever sent to Perplexity: with each question, and once to check it.

Each question goes straight to Perplexity (`api.perplexity.ai`) with your own key, together with the date, the time, your time zone, and what was asked and answered since the panel opened. On the phone, questions and answers live only in memory, and closing the panel erases them. If you leave without closing it, this early build keeps them until you close it or Android ends the app. Text you copy or share leaves the app and is not erased. A source opens in your browser, which then handles it like any other page. Perplexity may keep them, even after they're gone from the phone: the app asks for them not to be offered for retrieval, which is not the same as deleting them.
