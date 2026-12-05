package app.resonance.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import app.resonance.ui.components.formatCount
import app.resonance.ui.components.formatMinutes
import org.json.JSONObject
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun FriendRadarChart(
    friendLabel: String,
    friendMetrics: RadarMetrics,
    selfMetrics: RadarMetrics?,
    showComparison: Boolean,
    modifier: Modifier = Modifier
) {
    val friendColor = MaterialTheme.colorScheme.primary
    val selfColor = MaterialTheme.colorScheme.tertiary
    val gridOuterColor = MaterialTheme.colorScheme.outline
    val gridInnerColor = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.bodySmall
    val valueStyle = MaterialTheme.typography.labelMedium.copy(
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    )
    val textMeasurer = rememberTextMeasurer()
    val axes = friendMetrics.axes()
    val selfAxes = selfMetrics?.axes()
    val comparing = showComparison && selfMetrics != null && selfAxes != null

    val a11yDescription = buildString {
        append("Radar chart for $friendLabel")
        if (comparing) append(" compared with you")
        append(": ")
        axes.forEachIndexed { index, (name, score) ->
            if (index > 0) append(", ")
            append("$name $score")
            if (comparing) append(" vs ${selfAxes!![index].second}")
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = a11yDescription },
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(236.dp)
        ) {
            val centerX = size.width / 2f
            val centerY = size.height / 2f + 4.dp.toPx()
            val radius = (minOf(size.width * 0.44f, size.height * 0.56f) * 0.62f).coerceAtLeast(48f)
            val labelOffset = 14.dp.toPx()

            fun vertex(index: Int, fraction: Float): Offset {
                val angle = -PI / 2.0 + (2.0 * PI * index / 5.0)
                return Offset(
                    x = centerX + (radius * fraction * cos(angle)).toFloat(),
                    y = centerY + (radius * fraction * sin(angle)).toFloat()
                )
            }

            fun buildPentagonPath(fractions: List<Float>): Path = Path().apply {
                fractions.forEachIndexed { index, fraction ->
                    val pt = vertex(index, fraction)
                    if (index == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                }
                close()
            }

            // Concentric guide pentagons (50% and 100%)
            drawPath(
                path = buildPentagonPath(List(5) { 0.5f }),
                color = gridInnerColor,
                style = Stroke(width = 1.dp.toPx())
            )
            drawPath(
                path = buildPentagonPath(List(5) { 1f }),
                color = gridOuterColor,
                style = Stroke(width = 1.dp.toPx())
            )

            // Radial axis spokes
            for (i in 0 until 5) {
                drawLine(
                    color = gridInnerColor,
                    start = Offset(centerX, centerY),
                    end = vertex(i, 1f),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Friend polygon
            val friendFractions = axes.map { (_, score) -> (score / 100f).coerceIn(0.04f, 1f) }
            val friendPath = buildPentagonPath(friendFractions)
            drawPath(
                path = friendPath,
                color = friendColor.copy(alpha = 0.20f)
            )
            drawPath(
                path = friendPath,
                color = friendColor,
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            friendFractions.forEachIndexed { index, fraction ->
                drawCircle(
                    color = friendColor,
                    radius = 3.dp.toPx(),
                    center = vertex(index, fraction)
                )
            }

            // Optional user comparison polygon (dashed stroke + amber tint)
            if (comparing) {
                val selfFractions = selfAxes!!.map { (_, score) -> (score / 100f).coerceIn(0.04f, 1f) }
                val selfPath = buildPentagonPath(selfFractions)
                drawPath(
                    path = selfPath,
                    color = selfColor.copy(alpha = 0.15f)
                )
                drawPath(
                    path = selfPath,
                    color = selfColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(6.dp.toPx(), 4.dp.toPx()),
                            0f
                        )
                    )
                )
                selfFractions.forEachIndexed { index, fraction ->
                    drawCircle(
                        color = selfColor,
                        radius = 2.5.dp.toPx(),
                        center = vertex(index, fraction)
                    )
                }
            }

            // Axis labels and numeric scores positioned outside each vertex
            axes.forEachIndexed { index, (name, score) ->
                val anchor = vertex(index, 1f)
                val nameLayout = textMeasurer.measure(AnnotatedString(name), style = labelStyle)
                val scoreAnnotated = buildAnnotatedString {
                    withStyle(SpanStyle(color = friendColor)) {
                        append(score.toString())
                    }
                    if (comparing) {
                        withStyle(SpanStyle(color = labelColor)) {
                            append(" / ")
                        }
                        withStyle(SpanStyle(color = selfColor)) {
                            append(selfAxes!![index].second.toString())
                        }
                    }
                }
                val scoreLayout = textMeasurer.measure(scoreAnnotated, style = valueStyle)
                val blockWidth = maxOf(nameLayout.size.width, scoreLayout.size.width).toFloat()
                val blockHeight = (nameLayout.size.height + scoreLayout.size.height).toFloat()

                val nameTopLeft = when (index) {
                    0 -> Offset(
                        x = (anchor.x - nameLayout.size.width / 2f),
                        y = (anchor.y - blockHeight - labelOffset * 0.55f).coerceAtLeast(0f)
                    )
                    1 -> Offset(
                        x = (anchor.x + labelOffset * 0.65f).coerceAtMost(size.width - blockWidth),
                        y = anchor.y - blockHeight * 0.65f
                    )
                    2 -> Offset(
                        x = (anchor.x + labelOffset * 0.35f).coerceAtMost(size.width - blockWidth),
                        y = (anchor.y + labelOffset * 0.35f).coerceAtMost(size.height - blockHeight)
                    )
                    3 -> Offset(
                        x = (anchor.x - labelOffset * 0.35f - nameLayout.size.width).coerceAtLeast(0f),
                        y = (anchor.y + labelOffset * 0.35f).coerceAtMost(size.height - blockHeight)
                    )
                    else -> Offset(
                        x = (anchor.x - labelOffset * 0.65f - nameLayout.size.width).coerceAtLeast(0f),
                        y = anchor.y - blockHeight * 0.65f
                    )
                }

                val scoreX = when (index) {
                    0 -> anchor.x - scoreLayout.size.width / 2f
                    1, 2 -> nameTopLeft.x
                    else -> (nameTopLeft.x + nameLayout.size.width - scoreLayout.size.width)
                        .coerceAtLeast(0f)
                }

                drawText(
                    textLayoutResult = nameLayout,
                    color = labelColor,
                    topLeft = nameTopLeft
                )
                drawText(
                    textLayoutResult = scoreLayout,
                    topLeft = Offset(scoreX, nameTopLeft.y + nameLayout.size.height.toFloat())
                )
            }
        }

        ChartLegendRow(
            friendLabel = friendLabel,
            friendScore = "${friendMetrics.overallScore}",
            showComparison = comparing,
            selfScore = selfMetrics?.overallScore?.toString(),
            friendColor = friendColor,
            selfColor = selfColor
        )
    }
}

@Composable
fun FriendCategoryBarChart(
    friendLabel: String,
    rows: List<CategoryComparisonRow>,
    showComparison: Boolean,
    modifier: Modifier = Modifier
) {
    val friendColor = MaterialTheme.colorScheme.primary
    val selfColor = MaterialTheme.colorScheme.tertiary
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val comparing = showComparison && rows.any { it.selfPercent != null }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        rows.forEach { row ->
            val friendPct = row.friendPercent.roundToInt()
            val selfPct = row.selfPercent?.roundToInt()
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = row.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = friendColor)) {
                                append("$friendPct%")
                            }
                            if (comparing && selfPct != null) {
                                withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                    append(" / ")
                                }
                                withStyle(SpanStyle(color = selfColor)) {
                                    append("$selfPct%")
                                }
                            }
                        },
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum"
                        )
                    )
                }

                CategoryProgressBar(
                    fraction = (row.friendPercent / 100f).coerceIn(0f, 1f),
                    fillColor = friendColor,
                    trackColor = trackColor,
                    heightDp = if (comparing) 7 else 8
                )

                if (comparing && row.selfPercent != null) {
                    CategoryProgressBar(
                        fraction = (row.selfPercent / 100f).coerceIn(0f, 1f),
                        fillColor = selfColor,
                        trackColor = trackColor,
                        heightDp = 6
                    )
                }
            }
        }

        ChartLegendRow(
            friendLabel = friendLabel,
            friendScore = null,
            showComparison = comparing,
            selfScore = null,
            friendColor = friendColor,
            selfColor = selfColor
        )
    }
}

@Composable
private fun CategoryProgressBar(
    fraction: Float,
    fillColor: Color,
    trackColor: Color,
    heightDp: Int
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(50))
            .background(trackColor)
    ) {
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction.coerceAtLeast(0.03f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(fillColor)
            )
        }
    }
}

@Composable
private fun ChartLegendRow(
    friendLabel: String,
    friendScore: String?,
    showComparison: Boolean,
    selfScore: String?,
    friendColor: Color,
    selfColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(friendColor)
            )
            Text(
                text = if (friendScore != null) "$friendLabel · $friendScore" else friendLabel,
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (showComparison) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(modifier = Modifier.width(14.dp).height(2.dp)) {
                    drawLine(
                        color = selfColor,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width, size.height / 2f),
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(4.dp.toPx(), 3.dp.toPx()),
                            0f
                        )
                    )
                }
                Text(
                    text = if (selfScore != null) "You · $selfScore" else "You",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FriendFactChips(
    recap: JSONObject,
    modifier: Modifier = Modifier
) {
    val plays = recap.optLong("total_plays", 0L)
    val minutes = recap.optLong("minutes", 0L)
    val days = recap.optLong("days_active", 0L)
    val streak = recap.optLong("streak_days", 0L)
    val newArtists = recap.optInt("new_artists", 0)
    val average = recap.optDouble("avg_daily_plays", 0.0)
        .let { if (it.isNaN()) 0.0 else it }

    val facts = buildList {
        add("${formatCount(plays)} plays")
        add(formatMinutes(minutes))
        add("${formatCount(days)} active days")
        add("$streak-day streak")
        add("${formatCount(newArtists.toLong())} new artists")
        add("${String.format(Locale.getDefault(), "%.1f", average)} plays/day")
    }

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        facts.forEach { label ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
