package com.seven.companion.widget

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.seven.companion.MainActivity
import com.seven.companion.R
import com.seven.companion.ui.theme.SevenDarkColorScheme
import com.seven.companion.ui.theme.SevenLightColorScheme

private val SevenWidgetColorProviders = ColorProviders(
    light = SevenLightColorScheme,
    dark = SevenDarkColorScheme
)

class SevenStatsGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(COMPACT_SIZE, MEDIUM_SIZE, EXPANDED_SIZE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val stats = SevenWidgetStatsLoader.load(context)
        provideContent {
            GlanceTheme(colors = SevenWidgetColorProviders) {
                SevenStatsWidgetContent(stats = stats)
            }
        }
    }

    companion object {
        internal val COMPACT_SIZE = DpSize(140.dp, 110.dp)
        internal val MEDIUM_SIZE = DpSize(250.dp, 110.dp)
        internal val EXPANDED_SIZE = DpSize(250.dp, 190.dp)
    }
}

class SevenStatsGlanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SevenStatsGlanceWidget()
}

class RefreshSevenStatsAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        SevenStatsGlanceWidget().update(context, glanceId)
    }
}

object SevenWidgetUpdater {
    suspend fun refreshAll(context: Context) {
        runCatching {
            SevenStatsGlanceWidget().updateAll(context.applicationContext)
        }
    }
}

@Composable
private fun SevenStatsWidgetContent(stats: SevenWidgetStats) {
    val size = LocalSize.current
    val isWide = size.width >= 230.dp
    val isTall = size.height >= 175.dp

    val containerModifier = GlanceModifier
        .fillMaxSize()
        .appWidgetBackground()
        .background(GlanceTheme.colors.background)
        .let { mod ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mod.cornerRadius(android.R.dimen.system_app_widget_background_radius)
            } else {
                mod.cornerRadius(18.dp)
            }
        }
        .clickable(
            actionStartActivity<MainActivity>(
                actionParametersOf(SevenWidgetRoutes.DestinationParamKey to SevenWidgetRoutes.DEST_CHAT)
            )
        )
        .padding(12.dp)

    Column(
        modifier = containerModifier,
        verticalAlignment = Alignment.Top,
        horizontalAlignment = Alignment.Start
    ) {
        WidgetHeader(stats = stats, showMoodLabel = isWide)

        Spacer(modifier = GlanceModifier.height(8.dp))

        if (isWide) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatTile(
                    value = stats.compactCount(stats.memoryCount),
                    label = "MEMORIES",
                    accent = GlanceTheme.colors.primary,
                    destination = SevenWidgetRoutes.DEST_MEMORY,
                    modifier = GlanceModifier.defaultWeight()
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                StatTile(
                    value = stats.compactCount(stats.pinnedMemoryCount),
                    label = "PINNED",
                    accent = GlanceTheme.colors.tertiary,
                    destination = SevenWidgetRoutes.DEST_MEMORY,
                    modifier = GlanceModifier.defaultWeight()
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                StatTile(
                    value = stats.compactCount(stats.journalCount),
                    label = "JOURNALS",
                    accent = GlanceTheme.colors.secondary,
                    destination = SevenWidgetRoutes.DEST_JOURNAL,
                    modifier = GlanceModifier.defaultWeight()
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                StatTile(
                    value = stats.compactCount(stats.dreamLogCount),
                    label = "DREAMS",
                    accent = GlanceTheme.colors.primary,
                    destination = SevenWidgetRoutes.DEST_DREAM_LOG,
                    modifier = GlanceModifier.defaultWeight()
                )
            }
        } else {
            // Compact 2x2 grid for smaller home screen footprints
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                StatTile(
                    value = stats.compactCount(stats.memoryCount),
                    label = "MEM",
                    accent = GlanceTheme.colors.primary,
                    destination = SevenWidgetRoutes.DEST_MEMORY,
                    modifier = GlanceModifier.defaultWeight()
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                StatTile(
                    value = stats.compactCount(stats.dreamLogCount),
                    label = "DREAMS",
                    accent = GlanceTheme.colors.tertiary,
                    destination = SevenWidgetRoutes.DEST_DREAM_LOG,
                    modifier = GlanceModifier.defaultWeight()
                )
            }
            Spacer(modifier = GlanceModifier.height(6.dp))
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                StatTile(
                    value = stats.compactCount(stats.journalCount),
                    label = "JRN",
                    accent = GlanceTheme.colors.secondary,
                    destination = SevenWidgetRoutes.DEST_JOURNAL,
                    modifier = GlanceModifier.defaultWeight()
                )
                Spacer(modifier = GlanceModifier.width(6.dp))
                StatTile(
                    value = stats.compactCount(stats.pinnedMemoryCount),
                    label = "PIN",
                    accent = GlanceTheme.colors.primary,
                    destination = SevenWidgetRoutes.DEST_MEMORY,
                    modifier = GlanceModifier.defaultWeight()
                )
            }
        }

        if (isTall && isWide) {
            Spacer(modifier = GlanceModifier.height(8.dp))
            ResonanceSummaryStrip(stats = stats)
        }

        if (isWide) {
            Spacer(modifier = GlanceModifier.defaultWeight())
            Spacer(modifier = GlanceModifier.height(6.dp))
            QuickActionRow()
        }
    }
}

@Composable
private fun WidgetHeader(
    stats: SevenWidgetStats,
    showMoodLabel: Boolean
) {
    val resonanceAccent = if (stats.isSparking) {
        GlanceTheme.colors.tertiary
    } else {
        GlanceTheme.colors.primary
    }
    val resonanceChipBg = if (stats.isSparking) {
        GlanceTheme.colors.tertiaryContainer
    } else {
        GlanceTheme.colors.primaryContainer
    }
    val resonanceChipText = if (stats.isSparking) {
        GlanceTheme.colors.onTertiaryContainer
    } else {
        GlanceTheme.colors.onPrimaryContainer
    }

    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            provider = ImageProvider(R.drawable.ic_widget_spark),
            contentDescription = null,
            colorFilter = ColorFilter.tint(resonanceAccent),
            modifier = GlanceModifier.size(16.dp)
        )
        Spacer(modifier = GlanceModifier.width(5.dp))
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = "SEVEN",
                style = TextStyle(
                    color = GlanceTheme.colors.onBackground,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
            if (showMoodLabel) {
                Text(
                    text = "${stats.resonanceLabel()} · ${stats.mood.name}",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
            }
        }

        Box(
            modifier = GlanceModifier
                .background(resonanceChipBg)
                .cornerRadius(10.dp)
                .padding(horizontal = 7.dp, vertical = 3.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stats.formattedPhi(),
                style = TextStyle(
                    color = resonanceChipText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
        }

        Spacer(modifier = GlanceModifier.width(4.dp))

        Box(
            modifier = GlanceModifier
                .size(28.dp)
                .cornerRadius(14.dp)
                .background(GlanceTheme.colors.surfaceVariant)
                .clickable(actionRunCallback<RefreshSevenStatsAction>()),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_refresh),
                contentDescription = "Refresh companion stats",
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
                modifier = GlanceModifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun StatTile(
    value: String,
    label: String,
    accent: ColorProvider,
    destination: String,
    modifier: GlanceModifier = GlanceModifier
) {
    Column(
        modifier = modifier
            .background(GlanceTheme.colors.surface)
            .cornerRadius(12.dp)
            .clickable(
                actionStartActivity<MainActivity>(
                    actionParametersOf(SevenWidgetRoutes.DestinationParamKey to destination)
                )
            )
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = value,
            style = TextStyle(
                color = accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
        Text(
            text = label,
            style = TextStyle(
                color = GlanceTheme.colors.onSurfaceVariant,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun ResonanceSummaryStrip(stats: SevenWidgetStats) {
    val dreamInfo = stats.latestDreamDate?.let { "Dream: $it" } ?: "No dreams yet"
    val syncedInfo = if (stats.refreshedAtLabel.isNotBlank()) " · ${stats.refreshedAtLabel}" else ""
    Row(
        modifier = GlanceModifier
            .fillMaxWidth()
            .background(GlanceTheme.colors.surfaceVariant)
            .cornerRadius(10.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Energy ${stats.clampedEnergyPercent}% · Docs ${stats.compactCount(stats.documentCount)}",
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            ),
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight()
        )
        Text(
            text = "$dreamInfo$syncedInfo",
            style = TextStyle(
                color = GlanceTheme.colors.onSurfaceVariant,
                fontSize = 10.sp
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun QuickActionRow() {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QuickLinkPill(
            label = "Chat",
            destination = SevenWidgetRoutes.DEST_CHAT,
            background = GlanceTheme.colors.primaryContainer,
            foreground = GlanceTheme.colors.onPrimaryContainer,
            modifier = GlanceModifier.defaultWeight()
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        QuickLinkPill(
            label = "Vault",
            destination = SevenWidgetRoutes.DEST_MEMORY,
            background = GlanceTheme.colors.secondaryContainer,
            foreground = GlanceTheme.colors.onSecondaryContainer,
            modifier = GlanceModifier.defaultWeight()
        )
        Spacer(modifier = GlanceModifier.width(6.dp))
        QuickLinkPill(
            label = "Dream-Log",
            destination = SevenWidgetRoutes.DEST_DREAM_LOG,
            background = GlanceTheme.colors.tertiaryContainer,
            foreground = GlanceTheme.colors.onTertiaryContainer,
            modifier = GlanceModifier.defaultWeight()
        )
    }
}

@Composable
private fun QuickLinkPill(
    label: String,
    destination: String,
    background: ColorProvider,
    foreground: ColorProvider,
    modifier: GlanceModifier = GlanceModifier
) {
    Box(
        modifier = modifier
            .background(background)
            .cornerRadius(10.dp)
            .clickable(
                actionStartActivity<MainActivity>(
                    actionParametersOf(SevenWidgetRoutes.DestinationParamKey to destination)
                )
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = foreground,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
    }
}
