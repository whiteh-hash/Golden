package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.shizuku.ShizukuSnapshot
import com.example.ui.CapitainUiState
import com.example.ui.presence.PresenceOrb
import com.example.ui.state.AuraPhase
import com.example.ui.state.ConversationEntry
import com.example.ui.state.PresenceMode
import com.example.ui.state.ReportDisplayMode
import com.example.ui.theme.AmberAttention
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanDeepContainer
import com.example.ui.theme.CyanPresence
import com.example.ui.theme.EmeraldNominal
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid

@Composable
fun CommandScreen(
    uiState: CapitainUiState,
    shizukuSnapshot: ShizukuSnapshot,
    amplitude: Float,
    conversation: List<ConversationEntry>,
    onSubmitPrompt: (String) -> Unit,
    onToggleVoice: () -> Unit,
    onOpenTheater: () -> Unit,
    onOpenTokenModal: () -> Unit,
    onKillSwitch: () -> Unit,
    onOpenSystemBriefing: () -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(conversation.size, uiState.streamingDraft) {
        if (conversation.isNotEmpty() || uiState.streamingDraft.isNotBlank()) {
            val target = (conversation.size + if (uiState.streamingDraft.isNotBlank()) 1 else 0).coerceAtLeast(0)
            listState.animateScrollToItem(target)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CommandTopBar(
            uiState = uiState,
            shizukuSnapshot = shizukuSnapshot,
            onOpenTokenModal = onOpenTokenModal,
            onKillSwitch = onKillSwitch
        )

        val ambientReport = uiState.activeReport
        AnimatedVisibility(visible = ambientReport != null && ambientReport.mode == ReportDisplayMode.AMBIENT) {
            ambientReport?.let { rep ->
                Surface(
                    onClick = onOpenTheater,
                    shape = RoundedCornerShape(12.dp),
                    color = CyanDeepContainer,
                    border = BorderStroke(1.dp, CyanPresence.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .padding(top = 6.dp)
                        .testTag("ambient_report_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ViewCarousel,
                            contentDescription = null,
                            tint = CyanPresence,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = rep.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        if (uiState.aura.phase != AuraPhase.OFF && uiState.aura.statusText.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = uiState.aura.statusText.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = if (uiState.aura.phase == AuraPhase.ERROR) AmberAttention else CyanPresence
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp),
            contentAlignment = Alignment.Center
        ) {
            if (conversation.isEmpty() && uiState.streamingDraft.isBlank()) {
                CommandZeroState(
                    uiState = uiState,
                    onQuickPrompt = { onSubmitPrompt(it) },
                    onOpenSystemBriefing = onOpenSystemBriefing
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(conversation, key = { it.id }) { entry ->
                        ConversationCard(entry = entry)
                    }
                    if (uiState.streamingDraft.isNotBlank()) {
                        item(key = "streaming_draft") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ObsidianElevated,
                                border = BorderStroke(1.dp, CyanPresence.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = uiState.streamingDraft,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (uiState.presenceMode != PresenceMode.WORKING) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (uiState.presenceMode == PresenceMode.LISTENING || uiState.presenceMode == PresenceMode.SPEAKING) 122.dp else 68.dp),
                contentAlignment = Alignment.Center
            ) {
                PresenceOrb(
                    mode = uiState.presenceMode,
                    amplitude = amplitude,
                    reducedMotion = uiState.reducedMotion,
                    onClick = onToggleVoice
                )
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
        }

        val stateLabel = when (uiState.presenceMode) {
            PresenceMode.IDLE -> stringResource(R.string.state_idle)
            PresenceMode.LISTENING -> stringResource(R.string.state_listening)
            PresenceMode.SPEAKING -> stringResource(R.string.state_speaking)
            PresenceMode.WORKING -> stringResource(R.string.state_working)
            PresenceMode.ERROR -> stringResource(R.string.state_error)
            PresenceMode.SLEEP -> stringResource(R.string.state_sleep)
        }
        Text(
            text = stateLabel.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = when (uiState.presenceMode) {
                PresenceMode.ERROR -> CrimsonRisk
                PresenceMode.LISTENING, PresenceMode.SPEAKING -> CyanPresence
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text(stringResource(R.string.command_input_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (inputText.isNotBlank()) {
                            onSubmitPrompt(inputText)
                            inputText = ""
                        }
                    }
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = CyanPresence,
                    unfocusedBorderColor = ObsidianOutline,
                    focusedContainerColor = ObsidianSurface,
                    unfocusedContainerColor = ObsidianSurface
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("command_input_field")
            )
            Surface(
                onClick = onToggleVoice,
                shape = RoundedCornerShape(14.dp),
                color = if (uiState.presenceMode == PresenceMode.LISTENING) CyanPresence else ObsidianElevated,
                border = BorderStroke(1.dp, if (uiState.presenceMode == PresenceMode.LISTENING) CyanPresence else ObsidianOutline),
                modifier = Modifier
                    .size(52.dp)
                    .testTag("voice_toggle_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (uiState.presenceMode == PresenceMode.LISTENING) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                        contentDescription = if (uiState.presenceMode == PresenceMode.LISTENING) {
                            stringResource(R.string.voice_toggle_stop)
                        } else {
                            stringResource(R.string.voice_toggle_start)
                        },
                        tint = if (uiState.presenceMode == PresenceMode.LISTENING) ObsidianVoid else CyanPresence
                    )
                }
            }
            Surface(
                onClick = {
                    if (inputText.isNotBlank()) {
                        onSubmitPrompt(inputText)
                        inputText = ""
                    }
                },
                shape = RoundedCornerShape(14.dp),
                color = if (inputText.isNotBlank()) CyanPresence else ObsidianElevated,
                border = BorderStroke(1.dp, if (inputText.isNotBlank()) CyanPresence else ObsidianOutline),
                modifier = Modifier
                    .size(52.dp)
                    .testTag("send_command_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.command_send),
                        tint = if (inputText.isNotBlank()) ObsidianVoid else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CommandTopBar(
    uiState: CapitainUiState,
    shizukuSnapshot: ShizukuSnapshot,
    onOpenTokenModal: () -> Unit,
    onKillSwitch: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .padding(top = 8.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val modelText = if (uiState.hasToken) uiState.activeModel else "SIN TOKEN"
                Text(
                    text = modelText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (uiState.hasToken) CyanPresence else AmberAttention,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = shizukuSnapshot.transportLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (shizukuSnapshot.isConnected) EmeraldNominal else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onOpenTokenModal,
                modifier = Modifier.testTag("open_token_modal_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Key,
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = if (uiState.hasToken) CyanPresence else AmberAttention
                )
            }
            IconButton(
                onClick = onKillSwitch,
                modifier = Modifier.testTag("top_kill_switch_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.PowerSettingsNew,
                    contentDescription = stringResource(R.string.cd_kill_switch),
                    tint = CrimsonRisk
                )
            }
        }
    }
}

@Composable
private fun CommandZeroState(
    uiState: CapitainUiState,
    onQuickPrompt: (String) -> Unit,
    onOpenSystemBriefing: () -> Unit
) {
    val quickWeb = stringResource(R.string.prompt_quick_web)
    val quickBriefing = stringResource(R.string.prompt_quick_briefing)
    val quickWiki = stringResource(R.string.prompt_quick_wiki)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.command_empty_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (uiState.hasToken) {
                stringResource(R.string.command_empty_body)
            } else {
                stringResource(R.string.error_no_token)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(20.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                AssistChip(
                    onClick = onOpenSystemBriefing,
                    label = { Text(quickBriefing) },
                    leadingIcon = { Icon(Icons.Outlined.ViewCarousel, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = ObsidianSurface,
                        labelColor = MaterialTheme.colorScheme.onBackground,
                        leadingIconContentColor = CyanPresence
                    ),
                    border = BorderStroke(1.dp, ObsidianOutline),
                    modifier = Modifier.testTag("quick_briefing_chip")
                )
            }
            item {
                AssistChip(
                    onClick = { onQuickPrompt(quickWeb) },
                    label = { Text(quickWeb) },
                    leadingIcon = { Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = ObsidianSurface,
                        labelColor = MaterialTheme.colorScheme.onBackground,
                        leadingIconContentColor = CyanPresence
                    ),
                    border = BorderStroke(1.dp, ObsidianOutline),
                    modifier = Modifier.testTag("quick_web_chip")
                )
            }
            item {
                AssistChip(
                    onClick = { onQuickPrompt(quickWiki) },
                    label = { Text(quickWiki) },
                    leadingIcon = { Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = ObsidianSurface,
                        labelColor = MaterialTheme.colorScheme.onBackground,
                        leadingIconContentColor = CyanPresence
                    ),
                    border = BorderStroke(1.dp, ObsidianOutline),
                    modifier = Modifier.testTag("quick_wiki_chip")
                )
            }
        }
    }
}

@Composable
private fun ConversationCard(entry: ConversationEntry) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = CyanDeepContainer,
                border = BorderStroke(1.dp, CyanPresence.copy(alpha = 0.35f)),
                modifier = Modifier.widthIn(max = 320.dp)
            ) {
                Text(
                    text = entry.userText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ObsidianSurface,
            border = BorderStroke(1.dp, ObsidianOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = entry.modelUsed.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanPresence
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = entry.assistantText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (entry.sources.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(entry.sources) { (title, url) ->
                            AssistChip(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }
                                },
                                label = {
                                    Text(
                                        text = title.take(28),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = ObsidianElevated,
                                    leadingIconContentColor = CyanPresence
                                ),
                                border = BorderStroke(1.dp, ObsidianOutline)
                            )
                        }
                    }
                }
            }
        }
    }
}
