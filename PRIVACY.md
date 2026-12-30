# Modemade Search privacy

Modemade Search has no account system, backend, ads, analytics or crash reporting.

This early build has the code that asks Perplexity, but no page uses it yet, so it sends nothing and keeps nothing. Android backup is disabled. Its one permission is internet access.

Once a page uses it, each question goes straight to Perplexity (`api.perplexity.ai`) with your own key, together with the date, the time, your time zone, any instructions you wrote yourself, and what was asked and answered since the panel opened. On the phone, questions and answers live only in memory. Perplexity may keep them, even after they're gone from the phone: the app asks for them not to be offered for retrieval, which is not the same as deleting them.
