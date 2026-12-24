package io.github.yada912.cardscanner.ui.icons

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yada912.cardscanner.ui.theme.LocalUiConfig

object SfIconRegistry {

    private fun buildOutlineIcon(
        name: String,
        strokeWidth: Float = 1.75f,
        block: PathBuilder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathFillType = PathFillType.NonZero,
            pathBuilder = block,
        )
    }.build()

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, cx + r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, cx - r, cy)
        close()
    }

    private fun PathBuilder.roundRect(l: Float, t: Float, r: Float, b: Float, rx: Float) {
        moveTo(l + rx, t)
        lineTo(r - rx, t)
        quadTo(r, t, r, t + rx)
        lineTo(r, b - rx)
        quadTo(r, b, r - rx, b)
        lineTo(l + rx, b)
        quadTo(l, b, l, b - rx)
        lineTo(l, t + rx)
        quadTo(l, t, l + rx, t)
        close()
    }

    val allSymbols: Map<String, ImageVector> by lazy {
        linkedMapOf(
            "wave.3.right.circle" to buildOutlineIcon("wave.3.right.circle") {
                circle(12f, 12f, 9.5f)
                moveTo(9f, 9.5f)
                arcTo(3.5f, 3.5f, 0f, false, true, 9f, 14.5f)
                moveTo(12f, 7.5f)
                arcTo(6f, 6f, 0f, false, true, 12f, 16.5f)
                moveTo(15f, 6f)
                arcTo(8.5f, 8.5f, 0f, false, true, 15f, 18f)
            },
            "antenna.radiowaves.left.and.right" to buildOutlineIcon("antenna.radiowaves.left.and.right") {
                circle(12f, 10f, 1.5f)
                moveTo(12f, 11.5f)
                lineTo(12f, 20f)
                moveTo(8.5f, 6.5f)
                arcTo(5f, 5f, 0f, false, false, 8.5f, 13.5f)
                moveTo(15.5f, 6.5f)
                arcTo(5f, 5f, 0f, false, true, 15.5f, 13.5f)
                moveTo(5.5f, 4f)
                arcTo(8.5f, 8.5f, 0f, false, false, 5.5f, 16f)
                moveTo(18.5f, 4f)
                arcTo(8.5f, 8.5f, 0f, false, true, 18.5f, 16f)
            },
            "square.and.pencil" to buildOutlineIcon("square.and.pencil") {
                moveTo(13f, 4f)
                lineTo(6.5f, 4f)
                quadTo(4f, 4f, 4f, 6.5f)
                lineTo(4f, 17.5f)
                quadTo(4f, 20f, 6.5f, 20f)
                lineTo(17.5f, 20f)
                quadTo(20f, 20f, 20f, 17.5f)
                lineTo(20f, 11f)
                moveTo(18.5f, 3.5f)
                lineTo(20.5f, 5.5f)
                lineTo(12f, 14f)
                lineTo(9.5f, 14.5f)
                lineTo(10f, 12f)
                close()
            },
            "creditcard.fill" to buildOutlineIcon("creditcard.fill") {
                roundRect(2.5f, 5f, 21.5f, 19f, 2.5f)
                moveTo(2.5f, 9.5f)
                lineTo(21.5f, 9.5f)
                moveTo(6f, 14.5f)
                lineTo(10f, 14.5f)
            },
            "creditcard" to buildOutlineIcon("creditcard") {
                roundRect(2.5f, 5f, 21.5f, 19f, 2.5f)
                moveTo(2.5f, 10f)
                lineTo(21.5f, 10f)
                moveTo(6f, 15f)
                lineTo(11f, 15f)
                moveTo(15f, 15f)
                lineTo(18f, 15f)
            },
            "externaldrive.fill" to buildOutlineIcon("externaldrive.fill") {
                roundRect(3f, 6.5f, 21f, 17.5f, 2.5f)
                moveTo(3f, 13.5f)
                lineTo(21f, 13.5f)
                circle(17f, 15.5f, 0.7f)
                moveTo(6.5f, 15.5f)
                lineTo(11f, 15.5f)
            },
            "externaldrive" to buildOutlineIcon("externaldrive") {
                roundRect(3f, 6.5f, 21f, 17.5f, 2.5f)
                moveTo(3f, 13.5f)
                lineTo(21f, 13.5f)
                circle(17f, 15.5f, 0.7f)
            },
            "gearshape.fill" to buildOutlineIcon("gearshape.fill") {
                circle(12f, 12f, 3.2f)
                moveTo(12f, 3f)
                lineTo(12f, 5.3f)
                moveTo(12f, 18.7f)
                lineTo(12f, 21f)
                moveTo(3f, 12f)
                lineTo(5.3f, 12f)
                moveTo(18.7f, 12f)
                lineTo(21f, 12f)
                moveTo(5.6f, 5.6f)
                lineTo(7.2f, 7.2f)
                moveTo(16.8f, 16.8f)
                lineTo(18.4f, 18.4f)
                moveTo(18.4f, 5.6f)
                lineTo(16.8f, 7.2f)
                moveTo(7.2f, 16.8f)
                lineTo(5.6f, 18.4f)
                circle(12f, 12f, 6.7f)
            },
            "gearshape" to buildOutlineIcon("gearshape") {
                circle(12f, 12f, 3.5f)
                circle(12f, 12f, 7.2f)
                moveTo(12f, 2.5f)
                lineTo(12f, 4.8f)
                moveTo(12f, 19.2f)
                lineTo(12f, 21.5f)
                moveTo(2.5f, 12f)
                lineTo(4.8f, 12f)
                moveTo(19.2f, 12f)
                lineTo(21.5f, 12f)
            },
            "doc.on.doc" to buildOutlineIcon("doc.on.doc") {
                roundRect(8f, 7f, 19f, 20.5f, 2f)
                moveTo(16f, 7f)
                lineTo(16f, 5.5f)
                quadTo(16f, 3.5f, 14f, 3.5f)
                lineTo(7f, 3.5f)
                quadTo(5f, 3.5f, 5f, 5.5f)
                lineTo(5f, 15.5f)
                quadTo(5f, 17f, 7f, 17f)
                lineTo(8f, 17f)
            },
            "trash" to buildOutlineIcon("trash") {
                moveTo(4f, 6.5f)
                lineTo(20f, 6.5f)
                moveTo(9f, 6.5f)
                lineTo(9.5f, 4f)
                lineTo(14.5f, 4f)
                lineTo(15f, 6.5f)
                moveTo(6.5f, 6.5f)
                lineTo(7.5f, 19.5f)
                quadTo(7.6f, 20.5f, 9f, 20.5f)
                lineTo(15f, 20.5f)
                quadTo(16.4f, 20.5f, 16.5f, 19.5f)
                lineTo(17.5f, 6.5f)
                moveTo(10f, 10f)
                lineTo(10.3f, 17f)
                moveTo(14f, 10f)
                lineTo(13.7f, 17f)
            },
            "lock.fill" to buildOutlineIcon("lock.fill") {
                roundRect(5f, 10.5f, 19f, 20.5f, 2.5f)
                moveTo(8f, 10.5f)
                lineTo(8f, 7.5f)
                arcTo(4f, 4f, 0f, false, true, 16f, 7.5f)
                lineTo(16f, 10.5f)
                circle(12f, 15.2f, 1.1f)
            },
            "lock.open" to buildOutlineIcon("lock.open") {
                roundRect(5f, 10.5f, 19f, 20.5f, 2.5f)
                moveTo(8f, 10.5f)
                lineTo(8f, 7.5f)
                arcTo(4f, 4f, 0f, false, true, 15.5f, 5.5f)
                circle(12f, 15.2f, 1.1f)
            },
            "stop.circle" to buildOutlineIcon("stop.circle") {
                circle(12f, 12f, 9.5f)
                roundRect(8.8f, 8.8f, 15.2f, 15.2f, 1.2f)
            },
            "play.circle" to buildOutlineIcon("play.circle") {
                circle(12f, 12f, 9.5f)
                moveTo(10f, 8.5f)
                lineTo(16.2f, 12f)
                lineTo(10f, 15.5f)
                close()
            },
            "checkmark.circle" to buildOutlineIcon("checkmark.circle") {
                circle(12f, 12f, 9.5f)
                moveTo(8f, 12.2f)
                lineTo(10.8f, 15f)
                lineTo(16.2f, 9.2f)
            },
            "xmark.circle" to buildOutlineIcon("xmark.circle") {
                circle(12f, 12f, 9.5f)
                moveTo(8.8f, 8.8f)
                lineTo(15.2f, 15.2f)
                moveTo(15.2f, 8.8f)
                lineTo(8.8f, 15.2f)
            },
            "exclamationmark.triangle" to buildOutlineIcon("exclamationmark.triangle") {
                moveTo(12f, 3.8f)
                lineTo(21f, 19.5f)
                lineTo(3f, 19.5f)
                close()
                moveTo(12f, 9.5f)
                lineTo(12f, 14f)
                circle(12f, 16.8f, 0.5f)
            },
            "terminal" to buildOutlineIcon("terminal") {
                roundRect(3f, 4.5f, 21f, 19.5f, 2.5f)
                moveTo(7f, 9.5f)
                lineTo(10.2f, 12f)
                lineTo(7f, 14.5f)
                moveTo(12f, 14.5f)
                lineTo(16.5f, 14.5f)
            },
            "arrow.clockwise" to buildOutlineIcon("arrow.clockwise") {
                moveTo(19f, 9.5f)
                arcTo(7.5f, 7.5f, 0f, true, false, 18.8f, 15.5f)
                moveTo(19.5f, 5f)
                lineTo(19.5f, 9.5f)
                lineTo(15f, 9.5f)
            },
            "magnifyingglass" to buildOutlineIcon("magnifyingglass") {
                circle(10.5f, 10.5f, 6.5f)
                moveTo(15.2f, 15.2f)
                lineTo(20f, 20f)
            },
            "plus" to buildOutlineIcon("plus") {
                moveTo(12f, 5f)
                lineTo(12f, 19f)
                moveTo(5f, 12f)
                lineTo(19f, 12f)
            },
            "minus" to buildOutlineIcon("minus") {
                moveTo(5f, 12f)
                lineTo(19f, 12f)
            },
            "chevron.right" to buildOutlineIcon("chevron.right") {
                moveTo(9f, 6f)
                lineTo(15f, 12f)
                lineTo(9f, 18f)
            },
            "chevron.left" to buildOutlineIcon("chevron.left") {
                moveTo(15f, 6f)
                lineTo(9f, 12f)
                lineTo(15f, 18f)
            },
            "chevron.up" to buildOutlineIcon("chevron.up") {
                moveTo(6f, 15f)
                lineTo(12f, 9f)
                lineTo(18f, 15f)
            },
            "chevron.down" to buildOutlineIcon("chevron.down") {
                moveTo(6f, 9f)
                lineTo(12f, 15f)
                lineTo(18f, 9f)
            },
            "square.and.arrow.up" to buildOutlineIcon("square.and.arrow.up") {
                moveTo(12f, 3.5f)
                lineTo(12f, 14.5f)
                moveTo(8.5f, 7f)
                lineTo(12f, 3.5f)
                lineTo(15.5f, 7f)
                moveTo(5.5f, 11f)
                lineTo(5.5f, 19f)
                quadTo(5.5f, 20.5f, 7f, 20.5f)
                lineTo(17f, 20.5f)
                quadTo(18.5f, 20.5f, 18.5f, 19f)
                lineTo(18.5f, 11f)
            },
            "square.and.arrow.down" to buildOutlineIcon("square.and.arrow.down") {
                moveTo(12f, 3.5f)
                lineTo(12f, 14.5f)
                moveTo(8.5f, 11f)
                lineTo(12f, 14.5f)
                lineTo(15.5f, 11f)
                moveTo(5.5f, 12f)
                lineTo(5.5f, 19f)
                quadTo(5.5f, 20.5f, 7f, 20.5f)
                lineTo(17f, 20.5f)
                quadTo(18.5f, 20.5f, 18.5f, 19f)
                lineTo(18.5f, 12f)
            },
            "key" to buildOutlineIcon("key") {
                circle(8f, 12f, 3.8f)
                moveTo(11.8f, 12f)
                lineTo(20.5f, 12f)
                moveTo(17.5f, 12f)
                lineTo(17.5f, 15.2f)
                moveTo(20f, 12f)
                lineTo(20f, 14.5f)
            },
            "clock.arrow.circlepath" to buildOutlineIcon("clock.arrow.circlepath") {
                moveTo(5f, 9f)
                arcTo(8f, 8f, 0f, true, true, 5.5f, 16f)
                moveTo(4f, 5.5f)
                lineTo(4.5f, 9.5f)
                lineTo(8.5f, 9f)
                moveTo(12f, 8f)
                lineTo(12f, 12.2f)
                lineTo(15f, 14f)
            },
            "arrow.left.arrow.right" to buildOutlineIcon("arrow.left.arrow.right") {
                moveTo(4f, 8.5f)
                lineTo(20f, 8.5f)
                moveTo(16.5f, 5f)
                lineTo(20f, 8.5f)
                lineTo(16.5f, 12f)
                moveTo(20f, 15.5f)
                lineTo(4f, 15.5f)
                moveTo(7.5f, 12f)
                lineTo(4f, 15.5f)
                lineTo(7.5f, 19f)
            },
            "folder" to buildOutlineIcon("folder") {
                moveTo(3.5f, 7f)
                quadTo(3.5f, 5.5f, 5f, 5.5f)
                lineTo(9.5f, 5.5f)
                lineTo(11.5f, 7.5f)
                lineTo(19f, 7.5f)
                quadTo(20.5f, 7.5f, 20.5f, 9f)
                lineTo(20.5f, 17.5f)
                quadTo(20.5f, 19f, 19f, 19f)
                lineTo(5f, 19f)
                quadTo(3.5f, 19f, 3.5f, 17.5f)
                close()
            },
            "star" to buildOutlineIcon("star") {
                moveTo(12f, 3.5f)
                lineTo(14.5f, 8.8f)
                lineTo(20.3f, 9.6f)
                lineTo(16.1f, 13.7f)
                lineTo(17.1f, 19.5f)
                lineTo(12f, 16.7f)
                lineTo(6.9f, 19.5f)
                lineTo(7.9f, 13.7f)
                lineTo(3.7f, 9.6f)
                lineTo(9.5f, 8.8f)
                close()
            },
            "star.fill" to buildOutlineIcon("star.fill", strokeWidth = 2.0f) {
                moveTo(12f, 3.5f)
                lineTo(14.5f, 8.8f)
                lineTo(20.3f, 9.6f)
                lineTo(16.1f, 13.7f)
                lineTo(17.1f, 19.5f)
                lineTo(12f, 16.7f)
                lineTo(6.9f, 19.5f)
                lineTo(7.9f, 13.7f)
                lineTo(3.7f, 9.6f)
                lineTo(9.5f, 8.8f)
                close()
            },
            "archivebox" to buildOutlineIcon("archivebox") {
                roundRect(3.5f, 4.5f, 20.5f, 8.5f, 1.5f)
                moveTo(4.8f, 8.5f)
                lineTo(4.8f, 18.5f)
                quadTo(4.8f, 19.8f, 6.2f, 19.8f)
                lineTo(17.8f, 19.8f)
                quadTo(19.2f, 19.8f, 19.2f, 18.5f)
                lineTo(19.2f, 8.5f)
                moveTo(9.5f, 12.5f)
                lineTo(14.5f, 12.5f)
            },
            "slider.horizontal.3" to buildOutlineIcon("slider.horizontal.3") {
                moveTo(4f, 6.5f)
                lineTo(20f, 6.5f)
                circle(9f, 6.5f, 1.8f)
                moveTo(4f, 12f)
                lineTo(20f, 12f)
                circle(15f, 12f, 1.8f)
                moveTo(4f, 17.5f)
                lineTo(20f, 17.5f)
                circle(10.5f, 17.5f, 1.8f)
            },
            "wifi" to buildOutlineIcon("wifi") {
                circle(12f, 18f, 0.8f)
                moveTo(8.5f, 14.5f)
                arcTo(5f, 5f, 0f, false, true, 15.5f, 14.5f)
                moveTo(5.8f, 11.5f)
                arcTo(9f, 9f, 0f, false, true, 18.2f, 11.5f)
                moveTo(3.2f, 8.5f)
                arcTo(12.5f, 12.5f, 0f, false, true, 20.8f, 8.5f)
            },
            "link" to buildOutlineIcon("link") {
                moveTo(10f, 14f)
                lineTo(14f, 10f)
                moveTo(8.5f, 11f)
                lineTo(6.2f, 13.3f)
                arcTo(3.5f, 3.5f, 0f, false, false, 11.2f, 18.2f)
                lineTo(13.5f, 16f)
                moveTo(10.5f, 8f)
                lineTo(12.8f, 5.8f)
                arcTo(3.5f, 3.5f, 0f, false, true, 17.8f, 10.7f)
                lineTo(15.5f, 13f)
            },
            "person.crop.square" to buildOutlineIcon("person.crop.square") {
                roundRect(3.5f, 3.5f, 20.5f, 20.5f, 2.5f)
                circle(12f, 9.5f, 2.7f)
                moveTo(7f, 18.5f)
                arcTo(5.5f, 4.5f, 0f, false, true, 17f, 18.5f)
            },
            "doc.text" to buildOutlineIcon("doc.text") {
                roundRect(5f, 3.5f, 19f, 20.5f, 2f)
                moveTo(8.5f, 8.5f)
                lineTo(15.5f, 8.5f)
                moveTo(8.5f, 12f)
                lineTo(15.5f, 12f)
                moveTo(8.5f, 15.5f)
                lineTo(13f, 15.5f)
            },
            "bolt" to buildOutlineIcon("bolt") {
                moveTo(13.5f, 3f)
                lineTo(6.5f, 13f)
                lineTo(11.5f, 13f)
                lineTo(10.5f, 21f)
                lineTo(17.5f, 11f)
                lineTo(12.5f, 11f)
                close()
            },
            "shield" to buildOutlineIcon("shield") {
                moveTo(12f, 3.2f)
                lineTo(19f, 6f)
                lineTo(19f, 11.5f)
                quadTo(19f, 17.2f, 12f, 20.8f)
                quadTo(5f, 17.2f, 5f, 11.5f)
                lineTo(5f, 6f)
                close()
            },
            "cpu" to buildOutlineIcon("cpu") {
                roundRect(6.5f, 6.5f, 17.5f, 17.5f, 1.5f)
                roundRect(10f, 10f, 14f, 14f, 0.5f)
                moveTo(9.5f, 3.5f)
                lineTo(9.5f, 6.5f)
                moveTo(14.5f, 3.5f)
                lineTo(14.5f, 6.5f)
                moveTo(9.5f, 17.5f)
                lineTo(9.5f, 20.5f)
                moveTo(14.5f, 17.5f)
                lineTo(14.5f, 20.5f)
                moveTo(3.5f, 9.5f)
                lineTo(6.5f, 9.5f)
                moveTo(3.5f, 14.5f)
                lineTo(6.5f, 14.5f)
                moveTo(17.5f, 9.5f)
                lineTo(20.5f, 9.5f)
                moveTo(17.5f, 14.5f)
                lineTo(20.5f, 14.5f)
            },
            "list.bullet" to buildOutlineIcon("list.bullet") {
                circle(5.5f, 7f, 0.7f)
                circle(5.5f, 12f, 0.7f)
                circle(5.5f, 17f, 0.7f)
                moveTo(9f, 7f)
                lineTo(19.5f, 7f)
                moveTo(9f, 12f)
                lineTo(19.5f, 12f)
                moveTo(9f, 17f)
                lineTo(19.5f, 17f)
            },
            "square.grid.2x2" to buildOutlineIcon("square.grid.2x2") {
                roundRect(4f, 4f, 10.5f, 10.5f, 1.5f)
                roundRect(13.5f, 4f, 20f, 10.5f, 1.5f)
                roundRect(4f, 13.5f, 10.5f, 20f, 1.5f)
                roundRect(13.5f, 13.5f, 20f, 20f, 1.5f)
            },
            "banknote" to buildOutlineIcon("banknote") {
                roundRect(2.5f, 6f, 21.5f, 18f, 2f)
                circle(12f, 12f, 2.7f)
                circle(6f, 12f, 0.5f)
                circle(18f, 12f, 0.5f)
            },
            "wallet.pass" to buildOutlineIcon("wallet.pass") {
                roundRect(3.5f, 5f, 20.5f, 19.5f, 2.5f)
                moveTo(3.5f, 9.5f)
                lineTo(20.5f, 9.5f)
                moveTo(3.5f, 12.8f)
                lineTo(20.5f, 12.8f)
            },
            "chart.line.uptrend.xyaxis" to buildOutlineIcon("chart.line.uptrend.xyaxis") {
                moveTo(3.5f, 4.5f)
                lineTo(3.5f, 19.5f)
                lineTo(20.5f, 19.5f)
                moveTo(6.5f, 15.5f)
                lineTo(10.5f, 11.5f)
                lineTo(13.8f, 13.8f)
                lineTo(19f, 7.5f)
                moveTo(15.5f, 7.5f)
                lineTo(19f, 7.5f)
                lineTo(19f, 11f)
            },
            "arrow.up.right.square" to buildOutlineIcon("arrow.up.right.square") {
                roundRect(3.5f, 3.5f, 20.5f, 20.5f, 2.5f)
                moveTo(9f, 15f)
                lineTo(15f, 9f)
                moveTo(10f, 9f)
                lineTo(15f, 9f)
                lineTo(15f, 14f)
            },
            "bell" to buildOutlineIcon("bell") {
                moveTo(18f, 16f)
                lineTo(18f, 10.5f)
                arcTo(6f, 6f, 0f, false, false, 6f, 10.5f)
                lineTo(6f, 16f)
                lineTo(4f, 17.8f)
                lineTo(20f, 17.8f)
                close()
                moveTo(10f, 19.8f)
                arcTo(2.2f, 2.2f, 0f, false, false, 14f, 19.8f)
            },
            "tag" to buildOutlineIcon("tag") {
                moveTo(3.5f, 12.2f)
                lineTo(3.5f, 5f)
                quadTo(3.5f, 3.5f, 5f, 3.5f)
                lineTo(12.2f, 3.5f)
                lineTo(20.5f, 11.8f)
                lineTo(11.8f, 20.5f)
                close()
                circle(8f, 8f, 1f)
            },
            "qrcode" to buildOutlineIcon("qrcode") {
                roundRect(3.5f, 3.5f, 9.5f, 9.5f, 1f)
                roundRect(14.5f, 3.5f, 20.5f, 9.5f, 1f)
                roundRect(3.5f, 14.5f, 9.5f, 20.5f, 1f)
                moveTo(6.5f, 6.5f); lineTo(6.6f, 6.5f)
                moveTo(17.5f, 6.5f); lineTo(17.6f, 6.5f)
                moveTo(6.5f, 17.5f); lineTo(6.6f, 17.5f)
                moveTo(14.5f, 14.5f); lineTo(17.5f, 14.5f)
                moveTo(20.5f, 14.5f); lineTo(20.5f, 17.5f)
                moveTo(14.5f, 17.5f); lineTo(14.5f, 20.5f)
                lineTo(20.5f, 20.5f)
            },
            "wrench.and.screwdriver" to buildOutlineIcon("wrench.and.screwdriver") {
                moveTo(14.7f, 6.3f)
                arcTo(4f, 4f, 0f, false, false, 18.8f, 9.2f)
                lineTo(20.5f, 7.5f)
                arcTo(4.5f, 4.5f, 0f, false, true, 13.5f, 12f)
                lineTo(6.2f, 19.3f)
                lineTo(4.7f, 17.8f)
                lineTo(12f, 10.5f)
                arcTo(4.5f, 4.5f, 0f, false, true, 16.5f, 3.5f)
                lineTo(14.7f, 6.3f)
                close()
                moveTo(5f, 5f)
                lineTo(9.5f, 9.5f)
                moveTo(14.5f, 14.5f)
                lineTo(19f, 19f)
            },
            "checklist" to buildOutlineIcon("checklist") {
                moveTo(4f, 7f); lineTo(5.8f, 8.8f); lineTo(8.5f, 5.8f)
                moveTo(11f, 7.2f); lineTo(20f, 7.2f)
                moveTo(4f, 12.5f); lineTo(5.8f, 14.3f); lineTo(8.5f, 11.3f)
                moveTo(11f, 12.7f); lineTo(20f, 12.7f)
                moveTo(4f, 18f); lineTo(5.8f, 19.8f); lineTo(8.5f, 16.8f)
                moveTo(11f, 18.2f); lineTo(20f, 18.2f)
            },
            "bolt.fill" to buildOutlineIcon("bolt.fill") {
                moveTo(13.5f, 3f)
                lineTo(5.5f, 13f)
                lineTo(11.5f, 13f)
                lineTo(10.5f, 21f)
                lineTo(18.5f, 11f)
                lineTo(12.5f, 11f)
                close()
            },
            "shield.checkmark" to buildOutlineIcon("shield.checkmark") {
                moveTo(12f, 3f)
                lineTo(19.5f, 6f)
                lineTo(19.5f, 12.2f)
                quadTo(19.5f, 18f, 12f, 21f)
                quadTo(4.5f, 18f, 4.5f, 12.2f)
                lineTo(4.5f, 6f)
                close()
                moveTo(8.8f, 12.2f)
                lineTo(11.2f, 14.6f)
                lineTo(15.5f, 9.8f)
            },
            "cpu" to buildOutlineIcon("cpu") {
                roundRect(6.5f, 6.5f, 17.5f, 17.5f, 1.5f)
                roundRect(10f, 10f, 14f, 14f, 0.5f)
                moveTo(9.5f, 3.5f); lineTo(9.5f, 6.5f)
                moveTo(14.5f, 3.5f); lineTo(14.5f, 6.5f)
                moveTo(9.5f, 17.5f); lineTo(9.5f, 20.5f)
                moveTo(14.5f, 17.5f); lineTo(14.5f, 20.5f)
                moveTo(3.5f, 9.5f); lineTo(6.5f, 9.5f)
                moveTo(3.5f, 14.5f); lineTo(6.5f, 14.5f)
                moveTo(17.5f, 9.5f); lineTo(20.5f, 9.5f)
                moveTo(17.5f, 14.5f); lineTo(20.5f, 14.5f)
            },
        )
    }

    val symbolNames: List<String> get() = allSymbols.keys.toList()

    fun resolveSymbol(symbolName: String): ImageVector =
        allSymbols[symbolName] ?: allSymbols.getValue("creditcard")
}

@Composable
fun SfSymbolIcon(
    symbolName: String,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    Icon(
        imageVector = SfIconRegistry.resolveSymbol(symbolName),
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(size),
    )
}

@Composable
fun SfIcon(
    iconKey: String,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    fallbackSymbol: String = "creditcard",
) {
    val config = LocalUiConfig.current
    val symbolName = config.icons[iconKey] ?: fallbackSymbol
    SfSymbolIcon(
        symbolName = symbolName,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier,
        size = size,
    )
}
