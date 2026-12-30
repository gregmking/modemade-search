package com.gregmking.modemade.search

import android.content.Context
import com.gregmking.modemade.design.nothing.NothingNotices

internal val skinLicenses: List<Pair<String, (Context) -> String>> = listOf(
    "Geist" to NothingNotices::geistLicense,
    "Geist Serif" to NothingNotices::geistLegacyLicense,
    "Lucide" to NothingNotices::lucideLicense,
)
