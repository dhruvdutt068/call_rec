package com.example.callog.presentation.screens.analytics

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.callog.core.extensions.toDurationString
import com.example.callog.presentation.components.*
import com.example.callog.presentation.theme.*
import com.example.callog.presentation.viewmodel.AnalyticsUiState
import com.example.callog.presentation.viewmodel.AnalyticsViewModel
import com.example.callog.presentation.viewmodel.TopContactStat

@Composable
fun AnalyticsScreen(
    viewModel: AnalyticsViewModel,
    modifier: Modifier = Modifier,
    isEmbedded: Boolean = false,
    onBackClick: (() -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsState()

    AnalyticsContent(
        state = state,
        isEmbedded = isEmbedded,
        modifier = modifier,
        onBackClick = onBackClick,
        onMenuClick = onMenuClick
    )
}

@Composable
fun AnalyticsContent(
    state: AnalyticsUiState,
    modifier: Modifier = Modifier,
    isEmbedded: Boolean = false,
    onBackClick: (() -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null
) {
    val extended = AllSetTheme.colors
    val chartColors = listOf(
        extended.callIncoming.content,
        extended.callOutgoing.content,
        extended.callMissed.content,
        extended.leadWarm.content
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (!isEmbedded) {
            AllSetTopBar(
                title = "Call Analytics",
                subtitle = "${state.totalCalls} total calls analyzed",
                onBackClick = onBackClick,
                onMenuClick = if (onBackClick == null) onMenuClick else null
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .then(if (!isEmbedded) Modifier.navigationBarsPadding() else Modifier)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AllSetSpacing.screenHorizontal, vertical = AllSetSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AllSetSpacing.sectionGap)
        ) {
            // Aligned KPI row with IntrinsicSize.Min so both tiles always share equal height
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(AllSetSpacing.md)
            ) {
                AllSetKpiCard(
                    label = "Average Duration",
                    value = state.avgDurationSeconds.toDurationString(),
                    icon = Icons.Default.Timer,
                    accentPair = extended.callIncoming,
                    subtitle = "${state.totalCalls} calls",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                AllSetKpiCard(
                    label = "Longest Call",
                    value = state.longestCallSeconds.toDurationString(),
                    icon = Icons.Default.EmojiEvents,
                    accentPair = extended.callOutgoing,
                    subtitle = if (state.longestCallName.isNotBlank()) "With ${state.longestCallName}" else "No data",
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }

            if (state.totalCalls == 0) {
                AllSetEmptyState(
                    icon = Icons.Default.BarChart,
                    title = "No Analytics Yet",
                    description = "Sync your call logs to visualize call distribution, weekly call volume, and peak hours."
                )
            } else {
                // 1. Call Distribution Donut Chart
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AllSetSectionHeader(title = "Call Distribution")
                    AllSetCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DonutChart(
                                percentages = state.callTypePercentages,
                                colors = chartColors,
                                modifier = Modifier
                                    .size(124.dp)
                                    .padding(6.dp)
                            )
                            Spacer(modifier = Modifier.width(18.dp))
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                val keys = listOf("Incoming", "Outgoing", "Missed", "Rejected")
                                val counts = listOf(
                                    state.incomingCount,
                                    state.outgoingCount,
                                    state.missedCount,
                                    state.rejectedCount
                                )
                                keys.forEachIndexed { index, key ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(10.dp)
                                                    .clip(CircleShape)
                                                    .background(chartColors[index])
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = key,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = counts[index].toString(),
                                            style = CallogTypography.denseData.tabular(),
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Weekly Call Volume
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AllSetSectionHeader(title = "Weekly Call Volume")
                    AllSetCard(modifier = Modifier.fillMaxWidth()) {
                        WeeklyBarChart(
                            data = state.callsByDayOfWeek,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(156.dp)
                        )
                    }
                }

                // 3. Hourly Activity Line Chart
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AllSetSectionHeader(title = "Hourly Call Activity")
                    AllSetCard(modifier = Modifier.fillMaxWidth()) {
                        HourlyActivityLineChart(
                            data = state.callsByHourOfDay,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(148.dp)
                        )
                    }
                }
            }

            // 4. Top Contacted People
            if (state.topContacts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AllSetSectionHeader(title = "Top Contacted People")
                    AllSetCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            state.topContacts.forEachIndexed { idx, contact ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    ContactAvatar(
                                        name = contact.name,
                                        initials = contact.name.take(1).uppercase(),
                                        photoUri = contact.photoUri,
                                        modifier = Modifier.size(38.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = contact.name,
                                            style = CallogTypography.entityName,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${contact.count} calls • ${contact.totalDuration.toDurationString()}",
                                            style = CallogTypography.denseData.tabular(),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (idx < state.topContacts.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (isEmbedded) AllSetSpacing.bottomBarClearance else AllSetSpacing.lg))
        }
    }
}

@Composable
fun DonutChart(
    percentages: Map<String, Float>,
    colors: List<Color>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val strokeWidth = 22.dp.toPx()
        val radiusSize = size.minDimension - strokeWidth
        val topLeftOffset = strokeWidth / 2

        var startAngle = -90f
        val keys = percentages.keys.toList()

        keys.forEachIndexed { index, key ->
            val percentage = percentages[key] ?: 0f
            val sweepAngle = percentage * 360f
            if (sweepAngle > 0f && index < colors.size) {
                drawArc(
                    color = colors[index],
                    startAngle = startAngle,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = Offset(topLeftOffset, topLeftOffset),
                    size = Size(radiusSize, radiusSize),
                    style = Stroke(width = strokeWidth)
                )
                startAngle += sweepAngle
            }
        }
    }
}

@Composable
fun WeeklyBarChart(
    data: Map<String, Int>,
    modifier: Modifier = Modifier
) {
    val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val maxVal = (data.values.maxOrNull() ?: 1).coerceAtLeast(1)

    val barColor = MaterialTheme.colorScheme.primary
    val dotColor = AllSetTheme.colors.success

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(modifier = modifier) {
            val canvasHeight = size.height - 16.dp.toPx()
            val barWidth = 16.dp.toPx()
            val gap = (size.width - (barWidth * days.size)) / (days.size + 1)

            days.forEachIndexed { index, day ->
                val count = data[day] ?: 0
                val barHeight = ((count.toFloat() / maxVal) * (canvasHeight - 16.dp.toPx())).coerceAtLeast(
                    if (count > 0) 6.dp.toPx() else 2.dp.toPx()
                )
                val x = gap + index * (barWidth + gap)
                val y = canvasHeight - barHeight

                drawRoundRect(
                    color = if (count > 0) barColor else barColor.copy(alpha = 0.2f),
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )

                if (count > 0) {
                    drawCircle(
                        color = dotColor,
                        radius = 3.dp.toPx(),
                        center = Offset(x + barWidth / 2, y - 6.dp.toPx())
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            days.forEach { day ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = (data[day] ?: 0).toString(),
                        style = CallogTypography.denseData.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = day,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun HourlyActivityLineChart(
    data: Map<Int, Int>,
    modifier: Modifier = Modifier
) {
    val blocks = listOf("Night", "Morning", "Afternoon", "Evening")
    val blockValues = remember(data) {
        val vals = mutableListOf(0, 0, 0, 0)
        data.forEach { (hour, count) ->
            when (hour) {
                in 0..5 -> vals[0] += count
                in 6..11 -> vals[1] += count
                in 12..17 -> vals[2] += count
                else -> vals[3] += count
            }
        }
        vals
    }

    val maxVal = blockValues.maxOrNull()?.coerceAtLeast(1) ?: 1
    val lineColor = MaterialTheme.colorScheme.primary
    val pointColor = AllSetTheme.colors.warning
    val surfaceColor = MaterialTheme.colorScheme.surface

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(modifier = modifier) {
            val points = blockValues.mapIndexed { index, value ->
                val x = (index.toFloat() / (blockValues.size - 1)) * size.width
                val y = size.height - ((value.toFloat() / maxVal) * (size.height - 24.dp.toPx())) - 8.dp.toPx()
                Offset(x, y)
            }

            val path = Path().apply {
                if (points.isNotEmpty()) {
                    moveTo(points[0].x, points[0].y)
                    for (i in 1 until points.size) {
                        val pre = points[i - 1]
                        val curr = points[i]
                        val midX = (pre.x + curr.x) / 2f
                        cubicTo(midX, pre.y, midX, curr.y, curr.x, curr.y)
                    }
                }
            }

            val fillPath = Path().apply {
                addPath(path)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.25f), Color.Transparent)
                )
            )

            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 3.dp.toPx())
            )

            points.forEach { point ->
                drawCircle(color = pointColor, radius = 5.dp.toPx(), center = point)
                drawCircle(color = surfaceColor, radius = 2.5.dp.toPx(), center = point)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            blocks.forEachIndexed { index, block ->
                Column(
                    horizontalAlignment = when (index) {
                        0 -> Alignment.Start
                        blocks.size - 1 -> Alignment.End
                        else -> Alignment.CenterHorizontally
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "${blockValues[index]} calls",
                        style = CallogTypography.denseData.tabular(),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = block,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Preview(name = "Analytics Light", showBackground = true, widthDp = 360)
@Preview(name = "Analytics Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true, widthDp = 360)
@Composable
fun AnalyticsScreenPreview() {
    CallogTheme {
        AnalyticsContent(
            state = AnalyticsUiState(
                totalCalls = 85,
                incomingCount = 45,
                outgoingCount = 28,
                missedCount = 8,
                rejectedCount = 4,
                recordedCount = 22,
                avgDurationSeconds = 145,
                longestCallSeconds = 850,
                longestCallName = "Enterprise Client",
                callsByDayOfWeek = mapOf("Mon" to 14, "Tue" to 18, "Wed" to 22, "Thu" to 15, "Fri" to 12, "Sat" to 3, "Sun" to 1),
                callsByHourOfDay = mapOf(2 to 0, 9 to 8, 14 to 15, 20 to 5),
                callTypePercentages = mapOf("Incoming" to 0.53f, "Outgoing" to 0.33f, "Missed" to 0.09f, "Rejected" to 0.05f),
                topContacts = listOf(
                    TopContactStat("Sarah Miller", "+919876543210", 14, 2400, null),
                    TopContactStat("Apex Global", "+919811122334", 9, 1800, null)
                )
            )
        )
    }
}
