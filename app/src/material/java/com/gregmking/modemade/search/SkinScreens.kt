package com.gregmking.modemade.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import com.gregmking.modemade.design.api.AppSymbol
import com.gregmking.modemade.design.api.Modemade
import com.gregmking.modemade.design.api.UiSlot
import com.gregmking.modemade.design.api.UiSymbol
import com.gregmking.modemade.design.material.lobed

/** Over the title of the page where someone chooses who answers. */
internal val ChoicePicture: UiSlot? = { Picture(UiSymbol.Search) }

/** Over the title of the page that asks for a key. */
internal val KeyPicture: UiSlot? = { Picture(UiSymbol.Key) }

/** The link to a provider's keys is under the field. Otherwise it is a button at the bottom. */
internal const val KEY_LINK_ON_PAGE = true

@Composable
private fun Picture(symbol: UiSymbol) {
    val colors = Modemade.tokens.colors
    Box(Modifier.padding(start = Modemade.tokens.spacing.textInset, top = 12.dp).size(72.dp).drawBehind {
        drawPath(Path().apply { lobed(9, 0.1f, size.width / 2, center) }, colors.selected)
    }, Alignment.Center) { AppSymbol(symbol, modifier = Modifier.size(30.dp), tint = colors.onSelected) }
}
