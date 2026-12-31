package com.example.tools

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import com.example.data.CapitainRepository
import com.example.scraper.WebScraperEngine
import com.example.shizuku.ShizukuGateway
import org.json.JSONArray
import org.json.JSONObject

data class PendingConfirmation(
    val id: String,
    val toolName: String,
    val argsJson: String,
    val title: String,
    val description: String,
    val risk: RiskLevel,
    val requiresBiometric: Boolean
)

sealed interface ToolExecutionResult {
    data class Completed(val summary: String, val payloadJson: String, val transport: String) : ToolExecutionResult
    data class NeedsConfirmation(val request: PendingConfirmation) : ToolExecutionResult
    data class Denied(val reason: String) : ToolExecutionResult
}

class ToolBus(
    private val context: Context,
    private val shizuku: ShizukuGateway,
    private val scraper: WebScraperEngine,
    private val repository: CapitainRepository
) {
    private val packageRegex = Regex("""^[a-zA-Z0-9._]+$""")
    private val permissionRegex = Regex("""^android\.permission\.[A-Z0-9_]+$""")
    private val appOpRegex = Regex("""^[A-Z_]+$""")
    private val asciiTextRegex = Regex("""^[a-zA-Z0-9 .,_@:/+!?-]+$""")
    private val allowedDndModes = setOf("off", "priority", "total_silence", "alarms_only")
    private val allowedAppOpModes = setOf("allow", "deny", "default", "ignore")
    private val protectedPackages = setOf(
        "com.android.systemui",
        "com.android.settings",
        "com.sec.android.app.launcher",
        "com.google.android.apps.nexuslauncher",
        "com.google.android.apps.walletnfcrel",
        "com.samsung.android.spay"
    )
    private val sensitiveKeywords = listOf(
        "bank", "banco", "wallet", "pay", "paypal", "binance", "coinbase",
        "bitwarden", "1password", "keepass", "lastpass", "authenticator", "authy"
    )

    fun buildOpenRouterToolsSchema(consentedCategories: Set<String>): JSONArray {
        val array = JSONArray()
        array.put(
            toolSchema(
                name = "web_search",
                description = "Busca información actual en la web sin API keys usando respaldo multi-fuente.",
                properties = JSONObject()
                    .put("query", propString("Consulta de búsqueda"))
                    .put("max_results", propInt("Cantidad máxima entre 1 y 8")),
                required = listOf("query")
            )
        )
        array.put(
            toolSchema(
                name = "web_extract",
                description = "Extrae y limpia el texto legible de una URL HTTPS pública.",
                properties = JSONObject().put("url", propString("URL HTTPS completa")),
                required = listOf("url")
            )
        )
        array.put(
            toolSchema(
                name = "device_status",
                description = "Consulta estado local del dispositivo y del enlace Shizuku.",
                properties = JSONObject(),
                required = emptyList()
            )
        )
        array.put(
            toolSchema(
                name = "set_volume",
                description = "Ajusta el volumen de un canal de audio de 0 a 100 por ciento.",
                properties = JSONObject()
                    .put("stream", propInt("3=música, 2=timbre, 4=alarma, 5=notificaciones"))
                    .put("percent", propInt("Nivel entre 0 y 100")),
                required = listOf("percent")
            )
        )
        if (ConsentCategory.SYSTEM_SETTINGS.id in consentedCategories) {
            array.put(
                toolSchema(
                    name = "set_brightness",
                    description = "Ajusta el brillo del sistema entre 0 y 255 vía Shizuku.",
                    properties = JSONObject().put("value", propInt("Valor de brillo 0 a 255")),
                    required = listOf("value")
                )
            )
            array.put(
                toolSchema(
                    name = "set_dnd",
                    description = "Configura el modo No Molestar.",
                    properties = JSONObject().put("mode", propString("off, priority, total_silence o alarms_only")),
                    required = listOf("mode")
                )
            )
        }
        if (ConsentCategory.NETWORK_POWER.id in consentedCategories) {
            array.put(
                toolSchema(
                    name = "toggle_wifi",
                    description = "Activa o desactiva Wi-Fi vía Shizuku.",
                    properties = JSONObject().put("enabled", propBool("true para activar, false para desactivar")),
                    required = listOf("enabled")
                )
            )
            array.put(
                toolSchema(
                    name = "toggle_bluetooth",
                    description = "Activa o desactiva Bluetooth vía Shizuku.",
                    properties = JSONObject().put("enabled", propBool("true para activar, false para desactivar")),
                    required = listOf("enabled")
                )
            )
            array.put(
                toolSchema(
                    name = "battery_whitelist",
                    description = "Excluye un paquete de usuario de restricciones Doze.",
                    properties = JSONObject().put("package", propString("Nombre de paquete")),
                    required = listOf("package")
                )
            )
        }
        if (ConsentCategory.APPS_PACKAGES.id in consentedCategories) {
            array.put(
                toolSchema(
                    name = "launch_app",
                    description = "Abre una aplicación instalada por nombre de paquete.",
                    properties = JSONObject().put("package", propString("Nombre de paquete")),
                    required = listOf("package")
                )
            )
            array.put(
                toolSchema(
                    name = "stop_app",
                    description = "Detiene forzadamente una aplicación de usuario no protegida.",
                    properties = JSONObject().put("package", propString("Nombre de paquete")),
                    required = listOf("package")
                )
            )
        }
        if (ConsentCategory.DIAGNOSTICS_CAPTURE.id in consentedCategories) {
            array.put(
                toolSchema(
                    name = "get_foreground_app",
                    description = "Devuelve el paquete actualmente visible en primer plano.",
                    properties = JSONObject(),
                    required = emptyList()
                )
            )
        }
        if (ConsentCategory.UI_INPUT.id in consentedCategories) {
            array.put(
                toolSchema(
                    name = "input_tap",
                    description = "Ejecuta un toque en coordenadas de pantalla sobre apps no sensibles.",
                    properties = JSONObject()
                        .put("x", propInt("Coordenada X"))
                        .put("y", propInt("Coordenada Y")),
                    required = listOf("x", "y")
                )
            )
            array.put(
                toolSchema(
                    name = "input_keyevent",
                    description = "Envía un código de tecla numérico válido.",
                    properties = JSONObject().put("code", propInt("Código keyevent entre 1 y 300")),
                    required = listOf("code")
                )
            )
        }
        return array
    }

    suspend fun execute(
        toolName: String,
        argsJson: String,
        actor: String,
        modelUsed: String,
        confirmed: Boolean = false,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ToolExecutionResult {
        val args = runCatching { JSONObject(argsJson) }.getOrElse { JSONObject() }

        return when (toolName) {
            "web_search" -> handleWebSearch(args, actor, modelUsed, onProgress)
            "web_extract" -> handleWebExtract(args, actor, modelUsed, onProgress)
            "device_status" -> handleDeviceStatus(actor, modelUsed)
            "set_volume" -> handleSetVolume(args, actor, modelUsed)
            "set_brightness" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.SYSTEM_SETTINGS,
                risk = RiskLevel.LOW,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Ajustar brillo"
            ) {
                val value = args.optInt("value", -1)
                if (value !in 0..255) return@runPrivileged Result.failure(IllegalArgumentException("Valor fuera de rango 0..255"))
                shizuku.execArgv(arrayOf("settings", "put", "system", "screen_brightness", value.toString()))
                    .map { "Brillo ajustado a $value/255." }
            }
            "set_dnd" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.SYSTEM_SETTINGS,
                risk = RiskLevel.LOW,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Cambiar No Molestar"
            ) {
                val mode = args.optString("mode").trim().lowercase()
                if (mode !in allowedDndModes) return@runPrivileged Result.failure(IllegalArgumentException("Modo DND inválido"))
                shizuku.execArgv(arrayOf("cmd", "notification", "set_dnd", mode))
                    .map { "Modo No Molestar: $mode." }
            }
            "toggle_wifi" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.NETWORK_POWER,
                risk = RiskLevel.MEDIUM,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Conmutar Wi-Fi"
            ) {
                val enabled = args.optBoolean("enabled", true)
                shizuku.execArgv(arrayOf("svc", "wifi", if (enabled) "enable" else "disable"))
                    .map { if (enabled) "Wi-Fi activado." else "Wi-Fi desactivado." }
            }
            "toggle_bluetooth" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.NETWORK_POWER,
                risk = RiskLevel.MEDIUM,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Conmutar Bluetooth"
            ) {
                val enabled = args.optBoolean("enabled", true)
                shizuku.execArgv(arrayOf("svc", "bluetooth_manager", if (enabled) "enable" else "disable"))
                    .map { if (enabled) "Bluetooth activado." else "Bluetooth desactivado." }
            }
            "battery_whitelist" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.NETWORK_POWER,
                risk = RiskLevel.MEDIUM,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Exclusión de batería"
            ) {
                val pkg = validatePackage(args.optString("package"))
                    ?: return@runPrivileged Result.failure(IllegalArgumentException("Paquete inválido"))
                shizuku.execArgv(arrayOf("dumpsys", "deviceidle", "whitelist", "+$pkg"))
                    .map { "$pkg añadido a whitelist de energía." }
            }
            "launch_app" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.APPS_PACKAGES,
                risk = RiskLevel.LOW,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Abrir aplicación"
            ) {
                val pkg = validatePackage(args.optString("package"))
                    ?: return@runPrivileged Result.failure(IllegalArgumentException("Paquete inválido"))
                val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                if (intent != null) {
                    intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    Result.success("Aplicación $pkg abierta.")
                } else {
                    shizuku.execArgv(arrayOf("monkey", "-p", pkg, "-c", "android.intent.category.LAUNCHER", "1"))
                        .map { "Aplicación $pkg iniciada vía Shizuku." }
                }
            }
            "stop_app" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.APPS_PACKAGES,
                risk = RiskLevel.MEDIUM,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Detener aplicación"
            ) {
                val pkg = validatePackage(args.optString("package"))
                    ?: return@runPrivileged Result.failure(IllegalArgumentException("Paquete inválido"))
                if (pkg in protectedPackages || isSensitivePackage(pkg) || pkg == context.packageName) {
                    return@runPrivileged Result.failure(SecurityException("Paquete protegido por política de seguridad"))
                }
                shizuku.execArgv(arrayOf("am", "force-stop", pkg))
                    .map { "Aplicación $pkg detenida." }
            }
            "get_foreground_app" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.DIAGNOSTICS_CAPTURE,
                risk = RiskLevel.LOW,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Consultar primer plano"
            ) {
                val pkg = shizuku.getForegroundPackage()
                Result.success(if (pkg.isBlank()) "Sin paquete en primer plano detectable." else "Primer plano: $pkg")
            }
            "input_tap" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.UI_INPUT,
                risk = RiskLevel.HIGH,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Toque en pantalla",
                guardForeground = true
            ) {
                val x = args.optInt("x", -1)
                val y = args.optInt("y", -1)
                if (x !in 0..4000 || y !in 0..5000) {
                    return@runPrivileged Result.failure(IllegalArgumentException("Coordenadas fuera de rango"))
                }
                shizuku.execArgv(arrayOf("input", "tap", x.toString(), y.toString()))
                    .map { "Toque enviado en ($x, $y)." }
            }
            "input_keyevent" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.UI_INPUT,
                risk = RiskLevel.HIGH,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Tecla de sistema",
                guardForeground = true
            ) {
                val code = args.optInt("code", -1)
                if (code !in 1..300) return@runPrivileged Result.failure(IllegalArgumentException("Keyevent inválido"))
                shizuku.execArgv(arrayOf("input", "keyevent", code.toString()))
                    .map { "Keyevent $code enviado." }
            }
            "input_text" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.UI_INPUT,
                risk = RiskLevel.HIGH,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Escribir texto ASCII",
                guardForeground = true
            ) {
                val raw = args.optString("text")
                if (!asciiTextRegex.matches(raw) || raw.length > 120) {
                    return@runPrivileged Result.failure(IllegalArgumentException("Texto no permitido por validación ASCII"))
                }
                val escaped = raw.replace(" ", "%s")
                shizuku.execArgv(arrayOf("input", "text", escaped))
                    .map { "Texto enviado." }
            }
            "grant_permission" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.APP_PERMISSIONS,
                risk = RiskLevel.HIGH,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Otorgar permiso"
            ) {
                val pkg = validatePackage(args.optString("package"))
                    ?: return@runPrivileged Result.failure(IllegalArgumentException("Paquete inválido"))
                val perm = args.optString("permission").trim()
                if (!permissionRegex.matches(perm) || isSensitivePackage(pkg)) {
                    return@runPrivileged Result.failure(SecurityException("Permiso o paquete rechazado"))
                }
                shizuku.execArgv(arrayOf("pm", "grant", pkg, perm))
                    .map { "Permiso $perm otorgado a $pkg." }
            }
            "set_appops" -> runPrivileged(
                toolName = toolName,
                argsJson = argsJson,
                category = ConsentCategory.APP_PERMISSIONS,
                risk = RiskLevel.HIGH,
                actor = actor,
                modelUsed = modelUsed,
                confirmed = confirmed,
                summaryTitle = "Configurar AppOps"
            ) {
                val pkg = validatePackage(args.optString("package"))
                    ?: return@runPrivileged Result.failure(IllegalArgumentException("Paquete inválido"))
                val op = args.optString("op").trim().uppercase()
                val mode = args.optString("mode").trim().lowercase()
                if (!appOpRegex.matches(op) || mode !in allowedAppOpModes || isSensitivePackage(pkg)) {
                    return@runPrivileged Result.failure(SecurityException("Operación AppOps rechazada"))
                }
                shizuku.execArgv(arrayOf("cmd", "appops", "set", pkg, op, mode))
                    .map { "AppOps $op=$mode aplicado a $pkg." }
            }
            else -> {
                repository.appendAudit(actor, toolName, argsJson, modelUsed, "NONE", "DENIED", "Herramienta no registrada")
                ToolExecutionResult.Denied("Herramienta desconocida: $toolName")
            }
        }
    }

    private suspend fun handleWebSearch(
        args: JSONObject,
        actor: String,
        modelUsed: String,
        onProgress: (Float, String) -> Unit
    ): ToolExecutionResult {
        val query = args.optString("query").trim()
        val max = args.optInt("max_results", 6).coerceIn(1, 8)
        val response = scraper.search(query, max, onProgress)
        val arr = JSONArray()
        response.results.forEach {
            arr.put(
                JSONObject()
                    .put("title", it.title)
                    .put("url", it.url)
                    .put("snippet", it.snippet)
                    .put("engine", it.engine)
                    .put("image_url", it.imageUrl)
            )
        }
        val payload = JSONObject()
            .put("query", response.query)
            .put("engine", response.engineUsed)
            .put("from_cache", response.fromCache)
            .put("warning", response.warning ?: "")
            .put("results", arr)
            .toString()
        repository.appendAudit(
            actor,
            "web_search",
            "query=$query,max=$max",
            modelUsed,
            "SCRAPER_${response.engineUsed.uppercase()}",
            if (response.results.isNotEmpty()) "OK" else "EMPTY",
            "${response.results.size} resultados"
        )
        return ToolExecutionResult.Completed(
            summary = if (response.results.isEmpty()) {
                "Sin resultados para \"$query\" (${response.warning.orEmpty()})."
            } else {
                "${response.results.size} fuentes obtenidas vía ${response.engineUsed}."
            },
            payloadJson = payload,
            transport = response.engineUsed
        )
    }

    private suspend fun handleWebExtract(
        args: JSONObject,
        actor: String,
        modelUsed: String,
        onProgress: (Float, String) -> Unit
    ): ToolExecutionResult {
        val url = args.optString("url").trim()
        val result = scraper.extractArticle(url, true, onProgress)
        return result.fold(
            onSuccess = { page ->
                val payload = JSONObject()
                    .put("url", page.url)
                    .put("title", page.title)
                    .put("byline", page.byline)
                    .put("engine", page.engine)
                    .put("truncated", page.truncated)
                    .put("image_url", page.imageUrl)
                    .put("content", page.content)
                    .toString()
                repository.appendAudit(actor, "web_extract", "url=$url", modelUsed, page.engine.uppercase(), "OK", "${page.content.length} chars")
                ToolExecutionResult.Completed(
                    summary = "Extracto obtenido de ${page.title} (${page.content.length} caracteres).",
                    payloadJson = payload,
                    transport = page.engine
                )
            },
            onFailure = { error ->
                val msg = error.message ?: "Error al extraer URL"
                repository.appendAudit(actor, "web_extract", "url=$url", modelUsed, "SCRAPER", "ERROR", msg)
                ToolExecutionResult.Denied(msg)
            }
        )
    }

    private suspend fun handleDeviceStatus(actor: String, modelUsed: String): ToolExecutionResult {
        val snap = shizuku.refreshState()
        val brightness = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(-1)
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val musicVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val musicMax = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val musicPct = (musicVol * 100) / musicMax
        val payload = JSONObject()
            .put("android_sdk", android.os.Build.VERSION.SDK_INT)
            .put("device_model", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            .put("shizuku_status", snap.status.name)
            .put("shizuku_uid", snap.uid)
            .put("shizuku_detail", snap.detail)
            .put("brightness_raw", brightness)
            .put("media_volume_pct", musicPct)
            .toString()
        repository.appendAudit(actor, "device_status", "{}", modelUsed, "STANDARD_API", "OK", snap.status.name)
        return ToolExecutionResult.Completed(
            summary = "Dispositivo ${android.os.Build.MODEL}, volumen multimedia $musicPct%, Shizuku: ${snap.detail}.",
            payloadJson = payload,
            transport = "STANDARD_API"
        )
    }

    private suspend fun handleSetVolume(args: JSONObject, actor: String, modelUsed: String): ToolExecutionResult {
        val stream = args.optInt("stream", AudioManager.STREAM_MUSIC)
        val allowedStreams = setOf(
            AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_RING,
            AudioManager.STREAM_ALARM,
            AudioManager.STREAM_NOTIFICATION
        )
        val safeStream = if (stream in allowedStreams) stream else AudioManager.STREAM_MUSIC
        val pct = args.optInt("percent", -1).coerceIn(0, 100)
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(safeStream)
        val target = (pct * max) / 100
        audio.setStreamVolume(safeStream, target, 0)
        repository.appendAudit(actor, "set_volume", "stream=$safeStream,percent=$pct", modelUsed, "STANDARD_API", "OK", "target=$target/$max")
        return ToolExecutionResult.Completed(
            summary = "Volumen ajustado a $pct%.",
            payloadJson = JSONObject().put("stream", safeStream).put("percent", pct).toString(),
            transport = "STANDARD_API"
        )
    }

    private suspend fun runPrivileged(
        toolName: String,
        argsJson: String,
        category: ConsentCategory,
        risk: RiskLevel,
        actor: String,
        modelUsed: String,
        confirmed: Boolean,
        summaryTitle: String,
        guardForeground: Boolean = false,
        block: suspend () -> Result<String>
    ): ToolExecutionResult {
        val consented = repository.isConsentAccepted(category.id)
        if (!consented) {
            val reason = "Requiere aceptar el consentimiento explícito de \"${category.title}\" en Privilegios."
            repository.appendAudit(actor, toolName, argsJson, modelUsed, "SHIZUKU", "DENIED", reason)
            return ToolExecutionResult.Denied(reason)
        }
        val state = shizuku.refreshState()
        if (!state.isConnected) {
            repository.appendAudit(actor, toolName, argsJson, modelUsed, "SHIZUKU", "UNAVAILABLE", state.detail)
            return ToolExecutionResult.Denied(state.detail)
        }
        if (guardForeground) {
            val fg = shizuku.getForegroundPackage()
            if (isSensitivePackage(fg)) {
                val reason = "Acción bloqueada sobre aplicación sensible en primer plano ($fg)."
                repository.appendAudit(actor, toolName, argsJson, modelUsed, state.transportLabel, "BLOCKED", reason)
                return ToolExecutionResult.Denied(reason)
            }
        }
        if (risk.confirmationLevel > 0 && !confirmed) {
            return ToolExecutionResult.NeedsConfirmation(
                PendingConfirmation(
                    id = "${toolName}_${System.currentTimeMillis()}",
                    toolName = toolName,
                    argsJson = argsJson,
                    title = summaryTitle,
                    description = "Categoría: ${category.title} · Riesgo ${risk.label} · Argumentos: $argsJson",
                    risk = risk,
                    requiresBiometric = risk.confirmationLevel >= 2
                )
            )
        }
        return block().fold(
            onSuccess = { msg ->
                repository.appendAudit(actor, toolName, argsJson, modelUsed, state.transportLabel, "OK", msg)
                ToolExecutionResult.Completed(
                    summary = msg,
                    payloadJson = JSONObject().put("result", msg).put("transport", state.transportLabel).toString(),
                    transport = state.transportLabel
                )
            },
            onFailure = { err ->
                val msg = err.message ?: "Error al ejecutar comando"
                repository.appendAudit(actor, toolName, argsJson, modelUsed, state.transportLabel, "ERROR", msg)
                ToolExecutionResult.Denied(msg)
            }
        )
    }

    private fun validatePackage(raw: String): String? {
        val pkg = raw.trim()
        return if (pkg.length in 3..150 && packageRegex.matches(pkg)) pkg else null
    }

    private fun isSensitivePackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return sensitiveKeywords.any { lower.contains(it) }
    }

    private fun toolSchema(
        name: String,
        description: String,
        properties: JSONObject,
        required: List<String>
    ): JSONObject {
        return JSONObject()
            .put("type", "function")
            .put(
                "function",
                JSONObject()
                    .put("name", name)
                    .put("description", description)
                    .put(
                        "parameters",
                        JSONObject()
                            .put("type", "object")
                            .put("properties", properties)
                            .put("required", JSONArray(required))
                    )
            )
    }

    private fun propString(desc: String) = JSONObject().put("type", "string").put("description", desc)
    private fun propInt(desc: String) = JSONObject().put("type", "integer").put("description", desc)
    private fun propBool(desc: String) = JSONObject().put("type", "boolean").put("description", desc)
}
