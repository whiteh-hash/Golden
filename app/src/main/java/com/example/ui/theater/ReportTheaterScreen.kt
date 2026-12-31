package com.example.ui.theater

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.R
import com.example.ui.state.ReportDisplayMode
import com.example.ui.state.ReportPanel
import com.example.ui.state.ReportPanelKind
import com.example.ui.state.ReportSession
import com.example.ui.theme.CyanDeepContainer
import com.example.ui.theme.CyanPresence
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid

@Composable
fun ReportTheaterScreen(
    session: ReportSession?,
    activeSpokenSegment: String,
    onSelectIndex: (Int) -> Unit,
    onRepeat: () -> Unit,
    onTogglePlainText: () -> Unit,
    onChangeMode: (ReportDisplayMode) -> Unit,
    onOpenUrlInWindow: (String, String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = session != null) {
        onClose()
    }

    if (session == null) {
        EmptyTheaterState(modifier = modifier)
        return
    }

    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        val wideLayout = isLandscape || maxWidth >= 680.dp

        Column(modifier = Modifier.fillMaxSize()) {
            TheaterHeader(
                session = session,
                onChangeMode = onChangeMode,
                onTogglePlainText = onTogglePlainText,
                onClose = onClose
            )

            Spacer(modifier = Modifier.height(10.dp))

            val progress = if (session.panels.isEmpty()) 0f
            else (session.activeIndex + 1).toFloat() / session.panels.size.toFloat()

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = CyanPresence,
                trackColor = ObsidianOutline
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (session.plainTextMode) {
                PlainTextReportBody(
                    session = session,
                    modifier = Modifier.weight(1f)
                )
            } else if (wideLayout) {
                LandscapeTheaterBody(
                    session = session,
                    activeSpokenSegment = activeSpokenSegment,
                    onSelectIndex = onSelectIndex,
                    onOpenUrlInWindow = onOpenUrlInWindow,
                    modifier = Modifier.weight(1f)
                )
            } else {
                PortraitTheaterBody(
                    session = session,
                    activeSpokenSegment = activeSpokenSegment,
                    onSelectIndex = onSelectIndex,
                    onOpenUrlInWindow = onOpenUrlInWindow,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            TheaterControlsBar(
                session = session,
                onPrev = { if (session.activeIndex > 0) onSelectIndex(session.activeIndex - 1) },
                onNext = { if (session.activeIndex < session.panels.lastIndex) onSelectIndex(session.activeIndex + 1) },
                onRepeat = onRepeat,
                onSave = onSave
            )
        }
    }
}

@Composable
private fun TheaterHeader(
    session: ReportSession,
    onChangeMode: (ReportDisplayMode) -> Unit,
    onTogglePlainText: () -> Unit,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = session.modelUsed.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = CyanPresence,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = session.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterChip(
                selected = session.mode == ReportDisplayMode.CARD,
                onClick = {
                    val next = if (session.mode == ReportDisplayMode.THEATER) ReportDisplayMode.CARD else ReportDisplayMode.THEATER
                    onChangeMode(next)
                },
                label = {
                    Text(
                        text = if (session.mode == ReportDisplayMode.THEATER) {
                            stringResource(R.string.theater_mode_theater)
                        } else {
                            stringResource(R.string.theater_mode_card)
                        },
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                modifier = Modifier.testTag("theater_mode_chip")
            )
            IconButton(
                onClick = onTogglePlainText,
                modifier = Modifier.testTag("theater_plaintext_button")
            ) {
                Icon(
                    imageVector = if (session.plainTextMode) Icons.Outlined.ViewCarousel else Icons.Outlined.Description,
                    contentDescription = if (session.plainTextMode) {
                        stringResource(R.string.theater_visual_mode)
                    } else {
                        stringResource(R.string.theater_plain_text)
                    },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("theater_close_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.theater_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PortraitTheaterBody(
    session: ReportSession,
    activeSpokenSegment: String,
    onSelectIndex: (Int) -> Unit,
    onOpenUrlInWindow: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        session.activePanel?.let { panel ->
            AnimatedContent(
                targetState = panel,
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 8 })
                        .togetherWith(fadeOut(tween(150)))
                },
                label = "portrait_panel",
                modifier = Modifier.weight(1f)
            ) { active ->
                ActivePanelCard(
                    panel = active,
                    activeSpokenSegment = activeSpokenSegment,
                    isPlaying = session.isPlaying,
                    onOpenUrlInWindow = onOpenUrlInWindow,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(session.panels) { index, panel ->
                PanelTimelineRow(
                    index = index,
                    panel = panel,
                    selected = index == session.activeIndex,
                    onClick = { onSelectIndex(index) }
                )
            }
        }
    }
}

@Composable
private fun LandscapeTheaterBody(
    session: ReportSession,
    activeSpokenSegment: String,
    onSelectIndex: (Int) -> Unit,
    onOpenUrlInWindow: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Surface(
            modifier = Modifier
                .weight(0.38f)
                .fillMaxHeight(),
            shape = RoundedCornerShape(16.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianOutline)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "INFORME · 16:9",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPresence
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = session.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(session.panels) { index, panel ->
                        PanelTimelineRow(
                            index = index,
                            panel = panel,
                            selected = index == session.activeIndex,
                            onClick = { onSelectIndex(index) }
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(0.62f).fillMaxHeight()) {
            session.activePanel?.let { panel ->
                AnimatedContent(
                    targetState = panel,
                    transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(140))) },
                    label = "landscape_panel",
                    modifier = Modifier.fillMaxSize()
                ) { active ->
                    ActivePanelCard(
                        panel = active,
                        activeSpokenSegment = activeSpokenSegment,
                        isPlaying = session.isPlaying,
                        onOpenUrlInWindow = onOpenUrlInWindow,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivePanelCard(
    panel: ReportPanel,
    activeSpokenSegment: String,
    isPlaying: Boolean,
    onOpenUrlInWindow: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var imageFailed by remember(panel.imageUrl) { mutableStateOf(false) }
    val showImage = panel.imageUrl.startsWith("https://") && !imageFailed

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = ObsidianElevated.copy(alpha = 0.84f),
        border = BorderStroke(
            width = 1.dp,
            color = if (panel.kind == ReportPanelKind.COVER) CyanPresence.copy(alpha = 0.55f) else ObsidianOutline.copy(alpha = 0.9f)
        )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (showImage) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (panel.kind == ReportPanelKind.COVER) 210.dp else 176.dp)
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(panel.imageUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = panel.headline,
                        contentScale = ContentScale.Crop,
                        onError = { imageFailed = true },
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        ObsidianElevated.copy(alpha = 0.35f),
                                        ObsidianElevated
                                    )
                                )
                            )
                    )
                    Text(
                        text = panel.eyebrow.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = CyanPresence,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 20.dp, vertical = if (showImage) 8.dp else 20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (!showImage) {
                        Text(
                            text = panel.eyebrow.uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanPresence
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                    Text(
                        text = panel.headline,
                        style = if (panel.kind == ReportPanelKind.COVER) {
                            MaterialTheme.typography.displayMedium
                        } else {
                            MaterialTheme.typography.headlineMedium
                        },
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (panel.metricValue.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = panel.metricValue,
                            style = MaterialTheme.typography.displayLarge,
                            color = CyanPresence
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    val liveParagraph = if (isPlaying && activeSpokenSegment.isNotBlank()) activeSpokenSegment else panel.body
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        AnimatedContent(
                            targetState = liveParagraph,
                            transitionSpec = {
                                (fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 5 })
                                    .togetherWith(fadeOut(tween(160)))
                            },
                            label = "panel_live_paragraph"
                        ) { paragraphText ->
                            Text(
                                text = paragraphText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (panel.referenceUrl.startsWith("https://")) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            onOpenUrlInWindow(panel.referenceUrl, panel.headline)
                        },
                        border = BorderStroke(1.dp, CyanPresence.copy(alpha = 0.5f)),
                        modifier = Modifier.testTag("theater_open_source_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = CyanPresence
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = Uri.parse(panel.referenceUrl).host ?: panel.referenceUrl,
                            style = MaterialTheme.typography.labelLarge,
                            color = CyanPresence,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun PanelTimelineRow(
    index: Int,
    panel: ReportPanel,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) CyanDeepContainer.copy(alpha = 0.88f) else ObsidianSurface.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, if (selected) CyanPresence else ObsidianOutline.copy(alpha = 0.85f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("theater_panel_row_$index")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = String.format("%02d", index + 1),
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) CyanPresence else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(10.dp))
            if (panel.imageUrl.startsWith("https://")) {
                AsyncImage(
                    model = panel.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = panel.headline,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PlainTextReportBody(session: ReportSession, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurface,
        border = BorderStroke(1.dp, ObsidianOutline)
    ) {
        LazyColumn(
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(session.panels) { idx, panel ->
                Column {
                    Text(
                        text = "${idx + 1}. ${panel.headline}",
                        style = MaterialTheme.typography.titleMedium,
                        color = CyanPresence
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = panel.body,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (panel.referenceUrl.isNotBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = panel.referenceUrl,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TheaterControlsBar(
    session: ReportSession,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onRepeat: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ObsidianSurface.copy(alpha = 0.84f),
        border = BorderStroke(1.dp, ObsidianOutline.copy(alpha = 0.9f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onPrev,
                    enabled = session.activeIndex > 0,
                    modifier = Modifier.testTag("theater_prev_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.theater_prev))
                }
                Text(
                    text = if (session.isPlaying) "LEYENDO EN VIVO" else "COMPLETADO",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (session.isPlaying) CyanPresence else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
                IconButton(
                    onClick = onNext,
                    enabled = session.activeIndex < session.panels.lastIndex,
                    modifier = Modifier.testTag("theater_next_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.theater_next))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onRepeat,
                    modifier = Modifier.testTag("theater_repeat_button")
                ) {
                    Icon(Icons.Outlined.Replay, contentDescription = stringResource(R.string.theater_repeat))
                }
                TextButton(
                    onClick = onSave,
                    modifier = Modifier.testTag("theater_save_button")
                ) {
                    Icon(
                        Icons.Outlined.BookmarkBorder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = CyanPresence
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = stringResource(R.string.theater_save), color = CyanPresence)
                }
            }
        }
    }
}

@Composable
private fun EmptyTheaterState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Outlined.ViewCarousel,
                    contentDescription = null,
                    tint = CyanPresence,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.theater_empty_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.theater_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
