package app.agendapapel.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.agendapapel.AgendaApp
import app.agendapapel.data.StrokeEntity
import app.agendapapel.ink.InkRender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Muestra la letra escrita en un renglón, recortada, como miniatura. */
@Composable
fun InkThumb(pageKey: String, row: Int, col: Int?, modifier: Modifier = Modifier, height: Dp = 38.dp, version: Long = 0L) {
    val px = with(LocalDensity.current) { height.roundToPx() }
    val bmp by produceState<ImageBitmap?>(null, pageKey, row, col, version) {
        value = withContext(Dispatchers.Default) {
            val strokes = AgendaApp.instance.repo.strokesOfRow(pageKey, row)
                .filter { (col == null || it.col == col) && it.kind == StrokeEntity.KIND_INK }
            InkRender.toBitmap(strokes, px, maxWidthPx = px * 9)?.asImageBitmap()
        }
    }
    bmp?.let {
        Image(it, contentDescription = null, modifier = modifier.height(height), contentScale = ContentScale.Fit, alignment = androidx.compose.ui.Alignment.CenterStart)
    }
}
