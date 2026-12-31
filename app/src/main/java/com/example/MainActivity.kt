package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tools.PendingConfirmation
import com.example.ui.AppDestination
import com.example.ui.CapitainViewModel
import com.example.ui.presence.EdgeAuraFrame
import com.example.ui.screens.AuditScreen
import com.example.ui.screens.CommandScreen
import com.example.ui.screens.OnboardingTokenScreen
import com.example.ui.screens.PrivilegesConsentScreen
import com.example.ui.theater.ReportTheaterScreen
import com.example.ui.theme.AmberAttention
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanDeepContainer
import com.example.ui.theme.CyanPresence
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.CapitainTheme

class MainActivity : FragmentActivity() {
    private val viewModel: CapitainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CapitainTheme {
                CapitainRoot(
                    viewModel = viewModel,
                    onRequestBiometric = { title, subtitle, onSuccess, onCancel ->
                        launchBiometricPrompt(title, subtitle, onSuccess, onCancel)
                    },
                    onSetSecureFlag = { secure ->
                        if (secure) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        } else {
                            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        }
                    }
                )
            }
        }
    }

    private fun launchBiometricPrompt(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onCancel: () -> Unit
    ) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            onSuccess()
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onCancel()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}

@Composable
private fun CapitainRoot(
    viewModel: CapitainViewModel,
    onRequestBiometric: (String, String, () -> Unit, () -> Unit) -> Unit,
    onSetSecureFlag: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val shizukuSnapshot by viewModel.shizukuSnapshot.collectAsStateWithLifecycle()
    val amplitude by viewModel.amplitude.collectAsStateWithLifecycle()
    val conversation by viewModel.conversation.collectAsStateWithLifecycle()
    val consents by viewModel.consents.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val sensitiveVisible = uiState.destination == AppDestination.THEATER && uiState.activeReport?.isSensitive == true

    DisposableEffect(sensitiveVisible) {
        onSetSecureFlag(sensitiveVisible)
        onDispose { onSetSecureFlag(false) }
    }

    LaunchedEffect(uiState.statusMessage) {
        if (uiState.statusMessage.isNotBlank()) {
            snackbarHostState.showSnackbar(uiState.statusMessage)
            viewModel.clearStatusMessage()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val micGranted = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        viewModel.toggleVoiceSession(micGranted)
    }

    fun requestVoiceToggle() {
        val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            viewModel.toggleVoiceSession(true)
        } else {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            permissionLauncher.launch(perms)
        }
    }

    EdgeAuraFrame(
        auraState = uiState.aura,
        reducedMotion = uiState.reducedMotion,
        lowBatteryDisabled = uiState.lowBatteryDisabled
    ) {
        if (!uiState.onboarded) {
            OnboardingTokenScreen(
                validating = uiState.validatingToken,
                errorText = uiState.tokenError,
                reducedMotion = uiState.reducedMotion,
                onSubmitToken = { viewModel.validateAndSaveToken(it) },
                onSkipLimited = { viewModel.skipOnboardingWithoutToken() }
            )
            return@EdgeAuraFrame
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 680.dp

            Scaffold(
                containerColor = ObsidianVoid,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(
                            containerColor = ObsidianSurface,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            AppDestination.entries.forEach { dest ->
                                val selected = uiState.destination == dest
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.navigate(dest) },
                                    icon = {
                                        Icon(
                                            imageVector = destinationIcon(dest, selected),
                                            contentDescription = destinationLabel(dest)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = destinationLabel(dest),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = CyanPresence,
                                        selectedTextColor = CyanPresence,
                                        indicatorColor = CyanDeepContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_${dest.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = ObsidianSurface,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                        ) {
                            Spacer(modifier = Modifier.height(12.dp))
                            AppDestination.entries.forEach { dest ->
                                val selected = uiState.destination == dest
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.navigate(dest) },
                                    icon = {
                                        Icon(
                                            imageVector = destinationIcon(dest, selected),
                                            contentDescription = destinationLabel(dest)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = destinationLabel(dest),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = CyanPresence,
                                        selectedTextColor = CyanPresence,
                                        indicatorColor = CyanDeepContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("rail_${dest.name.lowercase()}")
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                        when (uiState.destination) {
                            AppDestination.COMMAND -> CommandScreen(
                                uiState = uiState,
                                shizukuSnapshot = shizukuSnapshot,
                                amplitude = amplitude,
                                conversation = conversation,
                                onSubmitPrompt = { viewModel.submitPrompt(it) },
                                onToggleVoice = { requestVoiceToggle() },
                                onOpenTheater = { viewModel.navigate(AppDestination.THEATER) },
                                onOpenTokenModal = { viewModel.openTokenModal(true) },
                                onKillSwitch = { viewModel.killSwitchAll() },
                                onOpenSystemBriefing = { viewModel.openSystemBriefingReport() }
                            )
                            AppDestination.THEATER -> ReportTheaterScreen(
                                session = uiState.activeReport,
                                onSelectIndex = { viewModel.selectReportPanel(it) },
                                onTogglePlay = { viewModel.toggleReportPlayback() },
                                onRepeat = { viewModel.repeatReportPanel() },
                                onTogglePlainText = { viewModel.toggleReportPlainText() },
                                onChangeMode = { viewModel.changeReportMode(it) },
                                onSave = { viewModel.saveActiveReportToMemory() },
                                onClose = { viewModel.closeReport() }
                            )
                            AppDestination.PRIVILEGES -> PrivilegesConsentScreen(
                                snapshot = shizukuSnapshot,
                                consents = consents,
                                reducedMotion = uiState.reducedMotion,
                                onRefresh = { viewModel.refreshShizuku() },
                                onRequestShizuku = { viewModel.requestShizukuPermission() },
                                onConsentDecision = { cat, accepted -> viewModel.grantOrRevokeConsent(cat, accepted) },
                                onToggleReducedMotion = { viewModel.toggleReducedMotion(it) },
                                onKillSwitch = { viewModel.killSwitchAll() }
                            )
                            AppDestination.AUDIT -> AuditScreen(
                                entries = auditLogs,
                                exportedJson = uiState.exportedAuditJson,
                                onExport = { viewModel.exportAudit() },
                                onDismissExport = { viewModel.dismissExportedAudit() },
                                onClearCache = { viewModel.clearScraperCache() },
                                onWipeMemory = { viewModel.wipeMemory() }
                            )
                        }
                    }
                }
            }
        }

        if (uiState.showTokenModal) {
            TokenManageDialog(
                hasToken = uiState.hasToken,
                maskedPreview = uiState.maskedToken,
                validating = uiState.validatingToken,
                errorText = uiState.tokenError,
                onSave = { viewModel.validateAndSaveToken(it) },
                onClear = { viewModel.clearToken() },
                onDismiss = { viewModel.openTokenModal(false) }
            )
        }

        uiState.pendingConfirmation?.let { pending ->
            ActionConfirmationDialog(
                pending = pending,
                onApprove = {
                    if (pending.requiresBiometric) {
                        onRequestBiometric(
                            pending.title,
                            pending.description,
                            { viewModel.confirmPendingAction() },
                            { viewModel.dismissPendingAction() }
                        )
                    } else {
                        viewModel.confirmPendingAction()
                    }
                },
                onCancel = { viewModel.dismissPendingAction() }
            )
        }
    }
}

@Composable
private fun TokenManageDialog(
    hasToken: Boolean,
    maskedPreview: String,
    validating: Boolean,
    errorText: String?,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianSurface,
        icon = { Icon(Icons.Outlined.Key, contentDescription = null, tint = CyanPresence) },
        title = { Text(stringResource(R.string.settings_token_manage)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hasToken && maskedPreview.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianElevated,
                        border = BorderStroke(1.dp, ObsidianOutline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = maskedPreview,
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanPresence,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.onboarding_token_label)) },
                    placeholder = { Text(stringResource(R.string.onboarding_token_placeholder)) },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = errorText != null,
                    supportingText = errorText?.let { msg -> { Text(msg) } },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanPresence,
                        unfocusedBorderColor = ObsidianOutline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("modal_token_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(draft) },
                enabled = !validating && draft.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = CyanPresence, contentColor = ObsidianVoid),
                modifier = Modifier.testTag("modal_save_token_button")
            ) {
                if (validating) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ObsidianVoid)
                } else {
                    Text(stringResource(R.string.onboarding_validate_action))
                }
            }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasToken) {
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("modal_clear_token_button")
                    ) {
                        Text(stringResource(R.string.settings_token_clear), color = CrimsonRisk)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.confirm_action_cancel))
                }
            }
        }
    )
}

@Composable
private fun ActionConfirmationDialog(
    pending: PendingConfirmation,
    onApprove: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = ObsidianSurface,
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = if (pending.requiresBiometric) CrimsonRisk else AmberAttention
            )
        },
        title = { Text(stringResource(R.string.confirm_action_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = pending.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = pending.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onApprove,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (pending.requiresBiometric) CrimsonRisk else CyanPresence,
                    contentColor = ObsidianVoid
                ),
                modifier = Modifier.testTag("confirm_action_approve_button")
            ) {
                Text(stringResource(R.string.confirm_action_approve))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("confirm_action_cancel_button")
            ) {
                Text(stringResource(R.string.confirm_action_cancel))
            }
        }
    )
}

@Composable
private fun destinationLabel(dest: AppDestination): String = when (dest) {
    AppDestination.COMMAND -> stringResource(R.string.nav_command)
    AppDestination.THEATER -> stringResource(R.string.nav_theater)
    AppDestination.PRIVILEGES -> stringResource(R.string.nav_privileges)
    AppDestination.AUDIT -> stringResource(R.string.nav_audit)
}

private fun destinationIcon(dest: AppDestination, selected: Boolean) = when (dest) {
    AppDestination.COMMAND -> if (selected) Icons.Filled.GraphicEq else Icons.Outlined.GraphicEq
    AppDestination.THEATER -> if (selected) Icons.Filled.ViewCarousel else Icons.Outlined.ViewCarousel
    AppDestination.PRIVILEGES -> if (selected) Icons.Filled.Shield else Icons.Outlined.Shield
    AppDestination.AUDIT -> if (selected) Icons.Filled.History else Icons.Outlined.History
}
