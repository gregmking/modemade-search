package com.gregmking.modemade.search

import android.content.Context
import com.gregmking.modemade.design.oneui.OneUiNotices

internal val skinLicenses: List<Pair<String, (Context) -> String>> = listOf(
    "Figtree" to OneUiNotices::figtreeLicense,
)
