package site.code4j.liteqr.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The signature 3-corner + bottom-right calibration dot viewfinder / brand mark.
 */
@Composable
fun ThreeCornerMark(
    modifier: Modifier = Modifier,
    bracketColor: Color,
    dotColor: Color,
    strokeWidth: Dp = 3.dp,
    cornerRadius: Dp = 20.dp,
    armRatio: Float = 0.16f,
    dotDiameter: Dp = 8.dp,
    dotInset: Dp = 12.dp,
    pulseProgress: Float = 0f,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokePx = strokeWidth.toPx()
        val halfStroke = strokePx / 2f
        val arm = minOf(w, h) * armRatio
        val radius = cornerRadius.toPx().coerceAtMost(arm * 0.85f)
        val stroke = Stroke(
            width = strokePx,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )

        // Top-left bracket
        val tl = Path().apply {
            moveTo(halfStroke, halfStroke + arm)
            lineTo(halfStroke, halfStroke + radius)
            quadraticTo(halfStroke, halfStroke, halfStroke + radius, halfStroke)
            lineTo(halfStroke + arm, halfStroke)
        }
        drawPath(tl, color = bracketColor, style = stroke)

        // Top-right bracket
        val tr = Path().apply {
            moveTo(w - halfStroke - arm, halfStroke)
            lineTo(w - halfStroke - radius, halfStroke)
            quadraticTo(w - halfStroke, halfStroke, w - halfStroke, halfStroke + radius)
            lineTo(w - halfStroke, halfStroke + arm)
        }
        drawPath(tr, color = bracketColor, style = stroke)

        // Bottom-left bracket
        val bl = Path().apply {
            moveTo(halfStroke + arm, h - halfStroke)
            lineTo(halfStroke + radius, h - halfStroke)
            quadraticTo(halfStroke, h - halfStroke, halfStroke, h - halfStroke - radius)
            lineTo(halfStroke, h - halfStroke - arm)
        }
        drawPath(bl, color = bracketColor, style = stroke)

        // Bottom-right calibration dot
        val dotRadius = dotDiameter.toPx() / 2f
        val insetPx = dotInset.toPx()
        val dotCenter = Offset(w - insetPx, h - insetPx)
        drawCircle(
            color = dotColor,
            radius = dotRadius,
            center = dotCenter,
        )

        // Optional lock confirmation pulse ring
        if (pulseProgress > 0f && pulseProgress < 1f) {
            val pulseRadius = dotRadius * (1f + 1.4f * pulseProgress)
            val pulseAlpha = (1f - pulseProgress) * 0.75f
            drawCircle(
                color = dotColor.copy(alpha = pulseAlpha),
                radius = pulseRadius,
                center = dotCenter,
                style = Stroke(width = (2.dp.toPx() * (1f - pulseProgress * 0.5f))),
            )
        }
    }
}
