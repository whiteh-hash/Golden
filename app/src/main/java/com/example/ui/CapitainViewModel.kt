package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.CapitainApp
import com.example.brain.DeterministicMatch
import com.example.brain.DeterministicRouter
import com.example.brain.OpenRouterOutcome
import com.example.brain.PersonaContract
import com.example.data.AuditEntryEntity
import com.example.data.ConsentRecordEntity
import com.example.scraper.WebResult
import com.example.scraper.YouTubeResolver
import com.example.shizuku.ShizukuSnapshot
import com.example.tools.ConsentCategory
import com.example.tools.PendingConfirmation
import com.example.tools.ToolExecutionResult
import com.example.ui.state.AuraPhase
import com.example.ui.state.AuraState
import com.example.ui.state.ConversationEntry
import com.example.ui.state.PresenceMode
import com.example.ui.state.ReportDisplayMode
import com.example.ui.state.ReportModeSelector
import com.example.ui.state.ReportPanel
import com.example.ui.state.ReportPanelKind
import com.example.ui.state.ReportSession
import com.example.ui.windows.FloatingWindowState
import com.example.ui.windows.InAppUrlResolver
import com.example.ui.windows.InAppWindowKind
import com.example.voice.CapitainVoiceService
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

enum class AppDestination {
    COMMAND,
    PRIVILEGES,
    AUDIT
}

data class CapitainUiState(
    val onboarded: Boolean = false,
    val hasToken: Boolean = false,
    val maskedToken: String = "",
    val activeModel: String = "openrouter/free",
    val lastLatencyMs: Long = 0L,
    val callCount: Long = 0L,
    val validatingToken: Boolean = false,
    val tokenError: String? = null,
    val showTokenModal: Boolean = false,
    val destination: AppDestination = AppDestination.COMMAND,
    val presenceMode: PresenceMode = PresenceMode.IDLE,
    val aura: AuraState = AuraState(),
    val statusMessage: String = "",
    val streamingDraft: String = "",
    val reducedMotion: Boolean = false,
    val lowBatteryDisabled: Boolean = false,
    val activeReport: ReportSession? = null,
    val pendingConfirmation: PendingConfirmation? = null,
    val exportedAuditJson: String? = null,
    val voiceServiceRunning: Boolean = false,
    val floatingWindows: List<FloatingWindowState> = emptyList()
)

class CapitainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as CapitainApp
    private val tokenStore = app.tokenStore
    private val repository = app.repository
    private val shizuku = app.shizukuGateway
    private val scraper = app.scraperEngine
    private val openRouter = app.openRouterClient
    private val toolBus = app.toolBus
    private val voice = app.voiceEngine

    private val _uiState = MutableStateFlow(
        CapitainUiState(
            onboarded = tokenStore.isOnboardingCompleted(),
            hasToken = tokenStore.hasToken(),
            maskedToken = tokenStore.maskedTokenPreview(),
            activeModel = tokenStore.getActiveModel(),
            lastLatencyMs = tokenStore.getLastLatencyMs(),
            callCount = tokenStore.getCallCount(),
            reducedMotion = tokenStore.isReducedMotion(),
            lowBatteryDisabled = isBatteryConstrained()
        )
    )
    val uiState: StateFlow<CapitainUiState> = _uiState.asStateFlow()

    val amplitude: StateFlow<Float> = voice.amplitude
    val activeSpokenSegment: StateFlow<String> = voice.activeSpokenSegment
    val shizukuSnapshot: StateFlow<ShizukuSnapshot> = shizuku.snapshot

    val conversation: StateFlow<List<ConversationEntry>> = repository.recentEpisodes
        .map { list ->
            list.reversed().map { ep ->
                ConversationEntry(
                    id = ep.id,
                    userText = ep.userInput,
                    assistantText = ep.assistantOutput,
                    modelUsed = ep.modelUsed,
                    sources = parseSourcesJson(ep.sourcesJson),
                    timestamp = ep.timestamp
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val consents: StateFlow<Map<String, ConsentRecordEntity>> = repository.consents
        .map { list -> list.associateBy { it.category } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val auditLogs: StateFlow<List<AuditEntryEntity>> = repository.auditLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var activeJob: Job? = null
    private var auraFadeJob: Job? = null
    private var progressSpeechJob: Job? = null
    private var windowZCounter = 1

    init {
        viewModelScope.launch {
            voice.isListening.collect { listening ->
                if (listening) {
                    _uiState.value = _uiState.value.copy(presenceMode = PresenceMode.LISTENING)
                } else if (_uiState.value.presenceMode == PresenceMode.LISTENING) {
                    _uiState.value = _uiState.value.copy(presenceMode = PresenceMode.IDLE)
                }
            }
        }
        viewModelScope.launch {
            voice.isSpeaking.collect { speaking ->
                if (speaking) {
                    _uiState.value = _uiState.value.copy(presenceMode = PresenceMode.SPEAKING)
                } else if (_uiState.value.presenceMode == PresenceMode.SPEAKING) {
                    _uiState.value = _uiState.value.copy(presenceMode = PresenceMode.IDLE)
                }
            }
        }
    }

    fun navigate(destination: AppDestination) {
        val current = _uiState.value
        val dimAura = destination == AppDestination.COMMAND && current.activeReport != null && current.aura.phase != AuraPhase.OFF
        _uiState.value = current.copy(
            destination = destination,
            aura = current.aura.copy(dimmed = dimAura)
        )
    }

    fun openTokenModal(show: Boolean) {
        _uiState.value = _uiState.value.copy(showTokenModal = show, tokenError = null)
    }

    fun validateAndSaveToken(rawToken: String) {
        val clean = rawToken.trim()
        if (clean.length < 16) {
            _uiState.value = _uiState.value.copy(
                tokenError = "El token debe contener al menos 16 caracteres."
            )
            return
        }
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(validatingToken = true, tokenError = null)
            val result = openRouter.validateToken(clean)
            if (result.valid) {
                tokenStore.saveToken(clean)
                tokenStore.saveValidationMeta(tokenStore.getActiveModel(), result.latencyMs)
                tokenStore.setOnboardingCompleted(true)
                repository.appendAudit(
                    actor = "UI",
                    toolName = "token_validate",
                    canonicalArgs = "provider=openrouter",
                    modelUsed = tokenStore.getActiveModel(),
                    transport = "HTTPS",
                    status = "OK",
                    detail = "${result.label} (${result.latencyMs} ms)"
                )
                _uiState.value = _uiState.value.copy(
                    validatingToken = false,
                    onboarded = true,
                    hasToken = true,
                    maskedToken = tokenStore.maskedTokenPreview(),
                    lastLatencyMs = result.latencyMs,
                    callCount = tokenStore.getCallCount(),
                    showTokenModal = false,
                    tokenError = null,
                    statusMessage = "OpenRouter validado (${result.latencyMs} ms)"
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    validatingToken = false,
                    tokenError = result.error ?: "No se pudo validar el token."
                )
            }
        }
    }

    fun skipOnboardingWithoutToken() {
        tokenStore.setOnboardingCompleted(true)
        _uiState.value = _uiState.value.copy(
            onboarded = true,
            statusMessage = "Modo local activo. Configura el token de OpenRouter para razonamiento cloud."
        )
    }

    fun clearToken() {
        tokenStore.clearToken()
        viewModelScope.launch {
            repository.appendAudit("UI", "token_clear", "provider=openrouter", "local", "KEYSTORE", "OK", "Token eliminado")
        }
        _uiState.value = _uiState.value.copy(
            hasToken = false,
            maskedToken = "",
            lastLatencyMs = 0L,
            callCount = 0L,
            showTokenModal = false,
            statusMessage = "Token eliminado del dispositivo."
        )
    }

    fun toggleReducedMotion(enabled: Boolean) {
        tokenStore.setReducedMotion(enabled)
        _uiState.value = _uiState.value.copy(reducedMotion = enabled)
    }

    fun toggleVoiceSession(hasRecordPermission: Boolean) {
        if (!hasRecordPermission) {
            _uiState.value = _uiState.value.copy(
                presenceMode = PresenceMode.ERROR,
                statusMessage = "Permiso de micrófono requerido para escuchar."
            )
            return
        }
        if (voice.isListening.value) {
            voice.stopListening()
            stopVoiceService()
            _uiState.value = _uiState.value.copy(presenceMode = PresenceMode.IDLE)
            return
        }
        cancelProgressNarration()
        if (voice.isSpeaking.value) {
            voice.stopSpeaking()
        }
        startVoiceService()
        voice.startListening(
            onResult = { transcript ->
                submitPrompt(transcript, actor = "VOICE")
            },
            onError = { errorMsg ->
                _uiState.value = _uiState.value.copy(
                    presenceMode = PresenceMode.ERROR,
                    statusMessage = errorMsg
                )
            }
        )
    }

    fun submitPrompt(rawInput: String, actor: String = "UI") {
        val input = rawInput.trim()
        if (input.isEmpty()) return

        activeJob?.cancel()
        cancelProgressNarration()
        voice.stopSpeaking()
        _uiState.value = _uiState.value.copy(
            lowBatteryDisabled = isBatteryConstrained(),
            streamingDraft = "",
            statusMessage = ""
        )

        activeJob = viewModelScope.launch {
            val localMatch = DeterministicRouter.tryMatch(input)
            if (localMatch is DeterministicMatch.LocalAnswer) {
                repository.addEpisode(input, localMatch.text, "local-rules")
                speakReply(localMatch.text)
                return@launch
            }
            if (localMatch is DeterministicMatch.InAppWindowRequest) {
                openInAppWindow(
                    urlOrQuery = localMatch.urlOrQuery,
                    title = localMatch.title,
                    kindHint = localMatch.kind,
                    autoPlay = localMatch.autoPlay
                )
                val reply = if (localMatch.autoPlay) {
                    "Buscando y reproduciendo ${localMatch.urlOrQuery} dentro de C.A.P.I.T.A.I.N., jefe."
                } else {
                    "Listo, jefe. Abriendo ${localMatch.title} aquí mismo dentro de la ventana."
                }
                repository.addEpisode(input, reply, "local-window")
                if (!localMatch.autoPlay) {
                    speakReply(reply)
                }
                return@launch
            }
            if (localMatch is DeterministicMatch.ToolRequest) {
                val res = toolBus.execute(localMatch.name, localMatch.argsJson, actor, "local-rules")
                handleStandaloneToolResult(input, res)
                return@launch
            }

            val token = tokenStore.getToken()
            if (token.isNullOrBlank()) {
                if (looksLikeWebSearch(input)) {
                    runDirectScrapeBriefing(input)
                } else {
                    _uiState.value = _uiState.value.copy(
                        presenceMode = PresenceMode.ERROR,
                        statusMessage = "Configura el token de OpenRouter para razonar en la nube."
                    )
                }
                return@launch
            }

            val needsAura = looksLikeWebSearch(input) || input.contains("informe", ignoreCase = true) || input.contains("briefing", ignoreCase = true)
            _uiState.value = _uiState.value.copy(
                presenceMode = PresenceMode.WORKING,
                aura = if (needsAura) AuraState(AuraPhase.SEARCHING, 0.14f, "Jefe, estoy en eso...") else AuraState()
            )
            if (needsAura) {
                startProgressNarration()
            }

            val snap = shizuku.refreshState()
            val consentedIds = repository.getAcceptedConsentIds()
            val toolsSchema = toolBus.buildOpenRouterToolsSchema(consentedIds)
            val messages = buildConversationMessages(input, snap, consentedIds)
            val collectedSources = mutableListOf<Pair<String, String>>()
            val reportPanels = mutableListOf<ReportPanel>()
            var activeModel = tokenStore.getActiveModel()
            var finalText = ""

            for (round in 0 until 5) {
                val outcome = openRouter.completeWithFailover(
                    token = token,
                    messages = messages,
                    tools = toolsSchema,
                    onStreamDelta = { delta ->
                        _uiState.value = _uiState.value.copy(
                            streamingDraft = _uiState.value.streamingDraft + delta
                        )
                    }
                )

                when (outcome) {
                    is OpenRouterOutcome.Failure -> {
                        cancelProgressNarration()
                        finishAura(AuraPhase.ERROR, "Error OpenRouter")
                        _uiState.value = _uiState.value.copy(
                            presenceMode = PresenceMode.ERROR,
                            streamingDraft = "",
                            statusMessage = "${outcome.message} (HTTP ${outcome.code})"
                        )
                        return@launch
                    }
                    is OpenRouterOutcome.Success -> {
                        val completion = outcome.result
                        activeModel = completion.modelUsed
                        tokenStore.saveValidationMeta(activeModel, completion.latencyMs)
                        _uiState.value = _uiState.value.copy(
                            activeModel = activeModel,
                            lastLatencyMs = completion.latencyMs,
                            callCount = tokenStore.getCallCount()
                        )

                        if (completion.toolCalls.isEmpty()) {
                            finalText = completion.text
                            break
                        }

                        val assistantMsg = JSONObject()
                            .put("role", "assistant")
                            .put("content", if (completion.text.isBlank()) JSONObject.NULL else completion.text)
                            .put(
                                "tool_calls",
                                JSONArray().apply {
                                    completion.toolCalls.forEach { call ->
                                        put(
                                            JSONObject()
                                                .put("id", call.id)
                                                .put("type", "function")
                                                .put(
                                                    "function",
                                                    JSONObject()
                                                        .put("name", call.name)
                                                        .put("arguments", call.argumentsJson)
                                                )
                                        )
                                    }
                                }
                            )
                        messages.put(assistantMsg)

                        var haltedForConfirmation = false
                        for (call in completion.toolCalls) {
                            val isWebOp = call.name == "web_search" || call.name == "web_extract"
                            if (isWebOp) {
                                _uiState.value = _uiState.value.copy(
                                    aura = AuraState(AuraPhase.SEARCHING, 0.2f, "Consultando fuentes web")
                                )
                            } else {
                                _uiState.value = _uiState.value.copy(
                                    aura = AuraState(AuraPhase.LOADING, 0.5f, "Ejecutando ${call.name}")
                                )
                            }
                            val result = toolBus.execute(
                                toolName = call.name,
                                argsJson = call.argumentsJson,
                                actor = actor,
                                modelUsed = activeModel,
                                onProgress = { progress, label ->
                                    if (isWebOp) {
                                        _uiState.value = _uiState.value.copy(
                                            aura = AuraState(AuraPhase.LOADING, progress, label)
                                        )
                                    }
                                },
                                onOpenWindow = { target, title, kind, autoPlay ->
                                    openInAppWindow(target, title, kind, autoPlay)
                                }
                            )
                            val toolContent = when (result) {
                                is ToolExecutionResult.Completed -> {
                                    if (call.name == "web_search") {
                                        extractSourcesFromPayload(result.payloadJson).forEach { src ->
                                            collectedSources.add(src.title to src.url)
                                            reportPanels.add(
                                                ReportPanel(
                                                    id = "src_${src.url.hashCode()}",
                                                    kind = ReportPanelKind.SOURCE,
                                                    eyebrow = src.engine,
                                                    headline = src.title,
                                                    body = src.snippet.ifBlank { "Fuente localizada para verificación." },
                                                    referenceUrl = src.url,
                                                    imageUrl = src.imageUrl
                                                )
                                            )
                                        }
                                    } else if (call.name == "web_extract") {
                                        val obj = runCatching { JSONObject(result.payloadJson) }.getOrNull()
                                        if (obj != null) {
                                            val url = obj.optString("url")
                                            val title = obj.optString("title")
                                            val img = obj.optString("image_url")
                                            val content = obj.optString("content").take(600)
                                            if (url.startsWith("https://")) {
                                                collectedSources.add(title to url)
                                                reportPanels.add(
                                                    ReportPanel(
                                                        id = "ext_${url.hashCode()}",
                                                        kind = ReportPanelKind.SUMMARY,
                                                        eyebrow = obj.optString("engine", "extract"),
                                                        headline = title.ifBlank { url },
                                                        body = content,
                                                        referenceUrl = url,
                                                        imageUrl = img
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    result.payloadJson
                                }
                                is ToolExecutionResult.Denied -> JSONObject().put("error", result.reason).toString()
                                is ToolExecutionResult.NeedsConfirmation -> {
                                    haltedForConfirmation = true
                                    _uiState.value = _uiState.value.copy(
                                        pendingConfirmation = result.request,
                                        presenceMode = PresenceMode.ERROR,
                                        streamingDraft = ""
                                    )
                                    JSONObject().put("pending_confirmation", result.request.title).toString()
                                }
                            }
                            messages.put(
                                JSONObject()
                                    .put("role", "tool")
                                    .put("tool_call_id", call.id)
                                    .put("content", toolContent)
                            )
                        }
                        if (haltedForConfirmation) {
                            finishAura(AuraPhase.OFF, "")
                            return@launch
                        }
                        _uiState.value = _uiState.value.copy(streamingDraft = "")
                    }
                }
            }

            cancelProgressNarration()
            if (finalText.isBlank()) {
                finalText = "Listo, jefe."
            }

            repository.addEpisode(
                userInput = input,
                assistantOutput = finalText,
                modelUsed = activeModel,
                sources = collectedSources.distinctBy { it.second }.take(6)
            )

            val openedReport = reportPanels.isNotEmpty() || input.contains("informe", ignoreCase = true) || input.contains("briefing", ignoreCase = true)
            if (openedReport) {
                openGeneratedReport(
                    title = input.take(46),
                    subtitle = "Síntesis estructurada con fuentes en vivo",
                    summary = finalText,
                    modelUsed = activeModel,
                    extraPanels = reportPanels,
                    navigateToTheater = true
                )
            }

            finishAura(AuraPhase.DONE, "Completado")
            _uiState.value = _uiState.value.copy(
                streamingDraft = "",
                presenceMode = PresenceMode.IDLE
            )
            if (!openedReport) {
                speakReply(finalText)
            }
        }
    }

    private suspend fun runDirectScrapeBriefing(query: String) {
        _uiState.value = _uiState.value.copy(
            presenceMode = PresenceMode.WORKING,
            aura = AuraState(AuraPhase.SEARCHING, 0.15f, "Jefe, buscando fuentes...")
        )
        startProgressNarration()
        val res = scraper.search(query, maxResults = 6) { p, label ->
            _uiState.value = _uiState.value.copy(
                aura = AuraState(AuraPhase.LOADING, p, label)
            )
        }
        if (res.results.isEmpty()) {
            cancelProgressNarration()
            finishAura(AuraPhase.ERROR, "Sin resultados")
            _uiState.value = _uiState.value.copy(
                presenceMode = PresenceMode.ERROR,
                statusMessage = res.warning ?: "No se obtuvieron resultados web."
            )
            return
        }
        val panels = res.results.mapIndexed { idx, item ->
            ReportPanel(
                id = "direct_$idx",
                kind = ReportPanelKind.SOURCE,
                eyebrow = item.engine,
                headline = item.title,
                body = item.snippet.ifBlank { "Enlace recuperado para lectura directa." },
                referenceUrl = item.url,
                imageUrl = item.imageUrl
            )
        }
        val summary = "Recuperé ${res.results.size} fuentes reales mediante ${res.engineUsed}."
        repository.addEpisode(query, summary, res.engineUsed, res.results.map { it.title to it.url })
        cancelProgressNarration()
        openGeneratedReport(
            title = query.take(46),
            subtitle = "Motor nativo: ${res.engineUsed}",
            summary = summary,
            modelUsed = res.engineUsed,
            extraPanels = panels,
            navigateToTheater = true
        )
        finishAura(AuraPhase.DONE, "Fuentes listas")
    }

    private suspend fun handleStandaloneToolResult(input: String, result: ToolExecutionResult) {
        when (result) {
            is ToolExecutionResult.Completed -> {
                repository.addEpisode(input, result.summary, "local-rules")
                _uiState.value = _uiState.value.copy(presenceMode = PresenceMode.IDLE, statusMessage = result.summary)
                speakReply(result.summary)
            }
            is ToolExecutionResult.Denied -> {
                repository.addEpisode(input, result.reason, "policy-guard")
                _uiState.value = _uiState.value.copy(presenceMode = PresenceMode.ERROR, statusMessage = result.reason)
            }
            is ToolExecutionResult.NeedsConfirmation -> {
                _uiState.value = _uiState.value.copy(
                    pendingConfirmation = result.request,
                    presenceMode = PresenceMode.ERROR
                )
            }
        }
    }

    fun confirmPendingAction() {
        val pending = _uiState.value.pendingConfirmation ?: return
        _uiState.value = _uiState.value.copy(pendingConfirmation = null)
        viewModelScope.launch {
            val res = toolBus.execute(
                toolName = pending.toolName,
                argsJson = pending.argsJson,
                actor = "UI_CONFIRMED",
                modelUsed = _uiState.value.activeModel,
                confirmed = true
            )
            handleStandaloneToolResult(pending.title, res)
        }
    }

    fun dismissPendingAction() {
        val pending = _uiState.value.pendingConfirmation ?: return
        _uiState.value = _uiState.value.copy(pendingConfirmation = null, presenceMode = PresenceMode.IDLE)
        viewModelScope.launch {
            repository.appendAudit("UI", pending.toolName, pending.argsJson, _uiState.value.activeModel, "POLICY", "CANCELLED", "Cancelado por el usuario")
        }
    }

    fun grantOrRevokeConsent(category: ConsentCategory, accepted: Boolean) {
        viewModelScope.launch {
            repository.recordConsent(category.id, ConsentCategory.DISCLOSURE_VERSION, accepted)
            _uiState.value = _uiState.value.copy(
                statusMessage = if (accepted) {
                    "Consentimiento otorgado: ${category.title}"
                } else {
                    "Consentimiento revocado: ${category.title}"
                }
            )
        }
    }

    fun refreshShizuku() {
        val snap = shizuku.refreshState()
        _uiState.value = _uiState.value.copy(statusMessage = snap.detail)
    }

    fun requestShizukuPermission() {
        val launched = shizuku.requestPermission()
        if (!launched) {
            _uiState.value = _uiState.value.copy(
                statusMessage = shizuku.snapshot.value.detail
            )
        }
    }

    fun killSwitchAll() {
        activeJob?.cancel()
        cancelProgressNarration()
        voice.stopListening()
        voice.stopSpeaking()
        stopVoiceService()
        shizuku.killAndUnbind()
        viewModelScope.launch {
            repository.revokeAllConsents()
        }
        _uiState.value = _uiState.value.copy(
            presenceMode = PresenceMode.IDLE,
            aura = AuraState(),
            pendingConfirmation = null,
            floatingWindows = emptyList(),
            statusMessage = "Servicios detenidos y consentimientos revocados."
        )
    }

    fun openSystemBriefingReport() {
        val snap = shizuku.refreshState()
        val consentedIds = consents.value.values.filter { it.accepted }.map { it.category }.toSet()
        val consentCount = consentedIds.size
        val activeToolsCount = toolBus.getActiveToolNames(consentedIds, snap.isConnected).size
        val panels = listOf(
            ReportPanel(
                id = "sys_model",
                kind = ReportPanelKind.METRIC,
                eyebrow = "Cerebro cloud",
                headline = "Enrutamiento OpenRouter",
                body = if (tokenStore.hasToken()) "Credencial cifrada activa en Android Keystore." else "Sin token configurado; operando en modo local.",
                metricValue = if (tokenStore.hasToken()) "${tokenStore.getLastLatencyMs()} ms" else "LOCAL"
            ),
            ReportPanel(
                id = "sys_shizuku",
                kind = ReportPanelKind.METRIC,
                eyebrow = "Privilegios UID 2000",
                headline = "Estado del puente Shizuku",
                body = snap.detail,
                metricValue = snap.transportLabel
            ),
            ReportPanel(
                id = "sys_consent",
                kind = ReportPanelKind.METRIC,
                eyebrow = "Consentimiento granular",
                headline = "Categorías y herramientas activas",
                body = "$activeToolsCount herramientas listas para ejecución directa por voz o texto.",
                metricValue = "$consentCount / ${ConsentCategory.entries.size}"
            ),
            ReportPanel(
                id = "sys_scraper",
                kind = ReportPanelKind.SUMMARY,
                eyebrow = "Extracción web",
                headline = "Motor sin API keys",
                body = "Fallback automático entre DuckDuckGo HTML, feeds RSS, Wikipedia REST, Readability4J y WebView headless bajo demanda."
            )
        )
        openGeneratedReport(
            title = "Estado operativo",
            subtitle = "${Build.MANUFACTURER} ${Build.MODEL} · SDK ${Build.VERSION.SDK_INT}",
            summary = "Resumen de conectividad, privilegios Shizuku y motor web local.",
            modelUsed = _uiState.value.activeModel,
            extraPanels = panels,
            navigateToTheater = true
        )
    }

    fun selectReportPanel(index: Int) {
        val report = _uiState.value.activeReport ?: return
        val safeIdx = index.coerceIn(0, report.panels.lastIndex)
        val updated = report.copy(activeIndex = safeIdx)
        _uiState.value = _uiState.value.copy(activeReport = updated)
        if (updated.isPlaying) {
            speakActivePanel(updated)
        }
    }

    fun toggleReportPlayback() {
        val report = _uiState.value.activeReport ?: return
        if (report.isPlaying) {
            voice.stopSpeaking()
            _uiState.value = _uiState.value.copy(activeReport = report.copy(isPlaying = false))
        } else {
            val playing = report.copy(isPlaying = true)
            _uiState.value = _uiState.value.copy(activeReport = playing)
            speakActivePanel(playing)
        }
    }

    fun repeatReportPanel() {
        val report = _uiState.value.activeReport ?: return
        speakActivePanel(report.copy(isPlaying = true))
    }

    fun toggleReportPlainText() {
        val report = _uiState.value.activeReport ?: return
        _uiState.value = _uiState.value.copy(
            activeReport = report.copy(plainTextMode = !report.plainTextMode)
        )
    }

    fun changeReportMode(mode: ReportDisplayMode) {
        val report = _uiState.value.activeReport ?: return
        _uiState.value = _uiState.value.copy(activeReport = report.copy(mode = mode))
    }

    fun saveActiveReportToMemory() {
        val report = _uiState.value.activeReport ?: return
        viewModelScope.launch {
            val body = report.panels.joinToString("\n\n") { "${it.headline}: ${it.body}" }
            val sources = report.panels.filter { it.referenceUrl.isNotBlank() }.map { it.headline to it.referenceUrl }
            repository.addEpisode("Informe guardado: ${report.title}", body, report.modelUsed, sources)
            _uiState.value = _uiState.value.copy(statusMessage = "Informe guardado en memoria local.")
        }
    }

    fun closeReport() {
        voice.stopSpeaking()
        _uiState.value = _uiState.value.copy(
            activeReport = null,
            destination = AppDestination.COMMAND
        )
    }

    fun clearScraperCache() {
        viewModelScope.launch {
            repository.clearScraperCache()
            _uiState.value = _uiState.value.copy(statusMessage = "Caché web limpiada.")
        }
    }

    fun wipeMemory() {
        viewModelScope.launch {
            repository.clearMemory()
            _uiState.value = _uiState.value.copy(statusMessage = "Memoria conversacional borrada.")
        }
    }

    fun exportAudit() {
        viewModelScope.launch {
            val json = repository.exportAuditJson()
            _uiState.value = _uiState.value.copy(exportedAuditJson = json)
        }
    }

    fun dismissExportedAudit() {
        _uiState.value = _uiState.value.copy(exportedAuditJson = null)
    }

    fun clearStatusMessage() {
        _uiState.value = _uiState.value.copy(statusMessage = "")
    }

    private fun openGeneratedReport(
        title: String,
        subtitle: String,
        summary: String,
        modelUsed: String,
        extraPanels: List<ReportPanel>,
        navigateToTheater: Boolean
    ) {
        val leadImage = extraPanels.firstOrNull { it.imageUrl.startsWith("https://") }?.imageUrl.orEmpty()
        val cover = ReportPanel(
            id = "cover_${System.currentTimeMillis()}",
            kind = ReportPanelKind.COVER,
            eyebrow = "Informe Cine",
            headline = title,
            body = summary,
            imageUrl = leadImage
        )
        val panels = listOf(cover) + extraPanels
        val autoMode = ReportModeSelector.selectMode(panels)
        val sensitiveHint = listOf("banco", "cuenta", "saldo", "tarjeta", "contraseña")
            .any { title.lowercase().contains(it) || summary.lowercase().contains(it) }
        val session = ReportSession(
            id = "rep_${System.currentTimeMillis()}",
            title = title,
            subtitle = subtitle,
            generatedAt = System.currentTimeMillis(),
            modelUsed = modelUsed,
            mode = autoMode,
            panels = panels,
            isSensitive = sensitiveHint,
            isPlaying = true
        )
        _uiState.value = _uiState.value.copy(
            activeReport = session,
            streamingDraft = "",
            destination = AppDestination.COMMAND,
            aura = _uiState.value.aura.copy(dimmed = _uiState.value.aura.phase != AuraPhase.OFF)
        )
        speakActivePanel(session)
    }

    private fun speakActivePanel(report: ReportSession) {
        val panel = report.activePanel ?: return
        val spoken = "${panel.headline}. ${panel.body}"
        voice.speak(spoken) {
            val latest = _uiState.value.activeReport ?: return@speak
            if (!latest.isPlaying) return@speak
            if (latest.activeIndex < latest.panels.lastIndex) {
                val next = latest.copy(activeIndex = latest.activeIndex + 1)
                _uiState.value = _uiState.value.copy(activeReport = next)
                speakActivePanel(next)
            } else {
                _uiState.value = _uiState.value.copy(activeReport = latest.copy(isPlaying = false))
            }
        }
    }

    private fun speakReply(text: String) {
        voice.speak(text.take(900))
    }

    private fun startProgressNarration() {
        cancelProgressNarration()
        progressSpeechJob = viewModelScope.launch {
            voice.speakQuickStatus("Jefe, estoy en eso.")
            delay(3800L)
            if (_uiState.value.presenceMode == PresenceMode.WORKING && _uiState.value.activeReport == null) {
                voice.speakQuickStatus("Revisando las fuentes, jefe.")
            }
            delay(4400L)
            if (_uiState.value.presenceMode == PresenceMode.WORKING && _uiState.value.activeReport == null) {
                voice.speakQuickStatus("Dame un segundo, jefe, ya casi estoy listo.")
            }
        }
    }

    private fun cancelProgressNarration() {
        progressSpeechJob?.cancel()
        progressSpeechJob = null
    }

    fun openInAppWindow(
        urlOrQuery: String,
        title: String,
        kindHint: String = "web",
        autoPlay: Boolean = false
    ) {
        val preferred = if (kindHint.equals("youtube", ignoreCase = true)) {
            InAppWindowKind.YOUTUBE
        } else {
            InAppWindowKind.WEB
        }
        val cleanQuery = urlOrQuery.trim()
        val needsYouTubeLookup = preferred == InAppWindowKind.YOUTUBE &&
            autoPlay &&
            !cleanQuery.startsWith("https://", ignoreCase = true) &&
            !cleanQuery.equals("youtube", ignoreCase = true)

        if (needsYouTubeLookup) {
            voice.speakQuickStatus("Enseguida, jefe. Buscando $cleanQuery en YouTube.")
            _uiState.value = _uiState.value.copy(
                aura = AuraState(AuraPhase.SEARCHING, 0.35f, "Buscando $cleanQuery en YouTube")
            )
            viewModelScope.launch {
                val match = YouTubeResolver.resolveTopVideo(cleanQuery)
                if (match != null) {
                    showOrReuseFloatingWindow(
                        resolvedUrl = match.watchUrl,
                        resolvedTitle = match.title,
                        resolvedKind = InAppWindowKind.YOUTUBE,
                        autoPlay = true
                    )
                    finishAura(AuraPhase.DONE, "Reproduciendo")
                    voice.speakQuickStatus("Reproduciendo ${match.title.take(42)}, jefe.")
                } else {
                    val (fallbackUrl, fallbackKind) = InAppUrlResolver.resolve(cleanQuery, InAppWindowKind.YOUTUBE)
                    showOrReuseFloatingWindow(
                        resolvedUrl = fallbackUrl,
                        resolvedTitle = title.ifBlank { "YouTube · ${cleanQuery.take(22)}" },
                        resolvedKind = fallbackKind,
                        autoPlay = true
                    )
                    finishAura(AuraPhase.DONE, "YouTube listo")
                    voice.speakQuickStatus("Abriendo resultados de $cleanQuery en YouTube, jefe.")
                }
            }
            return
        }

        val (resolvedUrl, resolvedKind) = InAppUrlResolver.resolve(cleanQuery, preferred)
        showOrReuseFloatingWindow(
            resolvedUrl = resolvedUrl,
            resolvedTitle = title.ifBlank { if (resolvedKind == InAppWindowKind.YOUTUBE) "YouTube" else "Web" },
            resolvedKind = resolvedKind,
            autoPlay = autoPlay
        )
    }

    private fun showOrReuseFloatingWindow(
        resolvedUrl: String,
        resolvedTitle: String,
        resolvedKind: InAppWindowKind,
        autoPlay: Boolean
    ) {
        val current = _uiState.value.floatingWindows
        val existing = if (resolvedKind == InAppWindowKind.YOUTUBE) {
            current.firstOrNull { it.kind == InAppWindowKind.YOUTUBE }
        } else {
            current.firstOrNull { it.url == resolvedUrl }
        }
        if (existing != null) {
            windowZCounter += 1
            val urlChanged = existing.url != resolvedUrl
            _uiState.value = _uiState.value.copy(
                floatingWindows = current.map {
                    if (it.id == existing.id) {
                        it.copy(
                            title = resolvedTitle,
                            url = resolvedUrl,
                            isMinimized = false,
                            autoPlay = autoPlay,
                            zIndex = windowZCounter,
                            loadSeq = if (urlChanged) it.loadSeq + 1 else it.loadSeq
                        )
                    } else {
                        it
                    }
                }
            )
            return
        }
        val cascadeOffset = (current.size % 4) * 18f
        windowZCounter += 1
        val newWin = FloatingWindowState(
            id = "win_${System.currentTimeMillis()}",
            title = resolvedTitle,
            url = resolvedUrl,
            kind = resolvedKind,
            xDp = 16f + cascadeOffset,
            yDp = 76f + cascadeOffset,
            widthDp = if (resolvedKind == InAppWindowKind.YOUTUBE) 338f else 326f,
            heightDp = if (resolvedKind == InAppWindowKind.YOUTUBE) 278f else 310f,
            zIndex = windowZCounter,
            autoPlay = autoPlay,
            loadSeq = 1
        )
        _uiState.value = _uiState.value.copy(floatingWindows = current + newWin)
    }

    fun bringWindowToFront(id: String) {
        windowZCounter += 1
        _uiState.value = _uiState.value.copy(
            floatingWindows = _uiState.value.floatingWindows.map {
                if (it.id == id) it.copy(zIndex = windowZCounter) else it
            }
        )
    }

    fun moveWindow(id: String, xDp: Float, yDp: Float) {
        _uiState.value = _uiState.value.copy(
            floatingWindows = _uiState.value.floatingWindows.map {
                if (it.id == id) it.copy(xDp = xDp, yDp = yDp) else it
            }
        )
    }

    fun resizeWindow(id: String, widthDp: Float, heightDp: Float) {
        _uiState.value = _uiState.value.copy(
            floatingWindows = _uiState.value.floatingWindows.map {
                if (it.id == id) it.copy(widthDp = widthDp, heightDp = heightDp) else it
            }
        )
    }

    fun toggleMinimizeWindow(id: String) {
        windowZCounter += 1
        _uiState.value = _uiState.value.copy(
            floatingWindows = _uiState.value.floatingWindows.map {
                if (it.id == id) it.copy(isMinimized = !it.isMinimized, zIndex = windowZCounter) else it
            }
        )
    }

    fun toggleMaximizeWindow(id: String) {
        windowZCounter += 1
        _uiState.value = _uiState.value.copy(
            floatingWindows = _uiState.value.floatingWindows.map {
                if (it.id == id) it.copy(isMaximized = !it.isMaximized, isMinimized = false, zIndex = windowZCounter) else it
            }
        )
    }

    fun closeWindow(id: String) {
        _uiState.value = _uiState.value.copy(
            floatingWindows = _uiState.value.floatingWindows.filterNot { it.id == id }
        )
    }

    private fun finishAura(phase: AuraPhase, label: String) {
        auraFadeJob?.cancel()
        if (phase == AuraPhase.OFF) {
            _uiState.value = _uiState.value.copy(aura = AuraState())
            return
        }
        _uiState.value = _uiState.value.copy(
            aura = AuraState(phase = phase, progress = 1f, statusText = label, dimmed = _uiState.value.activeReport != null)
        )
        auraFadeJob = viewModelScope.launch {
            delay(480L)
            _uiState.value = _uiState.value.copy(aura = AuraState())
        }
    }

    private fun startVoiceService() {
        val intent = Intent(app, CapitainVoiceService::class.java)
        runCatching { ContextCompat.startForegroundService(app, intent) }
        _uiState.value = _uiState.value.copy(voiceServiceRunning = true)
    }

    private fun stopVoiceService() {
        val intent = Intent(app, CapitainVoiceService::class.java).apply {
            action = CapitainVoiceService.ACTION_STOP
        }
        runCatching { app.startService(intent) }
        _uiState.value = _uiState.value.copy(voiceServiceRunning = false)
    }

    private suspend fun buildConversationMessages(
        newInput: String,
        snap: ShizukuSnapshot,
        consentedIds: Set<String>
    ): JSONArray {
        val messages = JSONArray()
        val facts = repository.getAllFacts()
        val activeToolNames = toolBus.getActiveToolNames(consentedIds, snap.isConnected)
        val systemPrompt = PersonaContract.buildSystemPrompt(
            shizukuSnapshot = snap,
            consentedCategoryIds = consentedIds,
            activeToolNames = activeToolNames,
            facts = facts,
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidSdk = Build.VERSION.SDK_INT
        )
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        val history = repository.getRecentEpisodes(6)
        history.forEach { ep ->
            messages.put(JSONObject().put("role", "user").put("content", ep.userInput))
            messages.put(JSONObject().put("role", "assistant").put("content", ep.assistantOutput))
        }
        messages.put(JSONObject().put("role", "user").put("content", newInput))
        return messages
    }

    private fun looksLikeWebSearch(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("busca", "buscar", "investiga", "noticias", "clima", "resumen", "wikipedia", "qué pasó", "que paso", "últimas", "ultimas", "precio")
            .any { lower.contains(it) }
    }

    private fun extractSourcesFromPayload(json: String): List<WebResult> {
        return runCatching {
            val arr = JSONObject(json).optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<WebResult>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url")
                if (url.startsWith("https://")) {
                    out.add(
                        WebResult(
                            title = obj.optString("title"),
                            url = url,
                            snippet = obj.optString("snippet"),
                            engine = obj.optString("engine"),
                            imageUrl = obj.optString("image_url")
                        )
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun parseSourcesJson(raw: String): List<Pair<String, String>> {
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<Pair<String, String>>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(obj.optString("title") to obj.optString("url"))
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun isBatteryConstrained(): Boolean {
        val pm = app.getSystemService(PowerManager::class.java)
        if (pm?.isPowerSaveMode == true) return true
        val status = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level < 0 || scale <= 0) return false
        return (level * 100 / scale) < 15
    }

    override fun onCleared() {
        super.onCleared()
        voice.release()
        shizuku.release()
    }
}
