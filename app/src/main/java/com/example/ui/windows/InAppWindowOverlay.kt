package com.example.ui.windows

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.theme.CyanDeepContainer
import com.example.ui.theme.CyanPresence
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TitaniumPrimary
import com.example.ui.theme.TitaniumSecondary
import kotlin.math.roundToInt

@Composable
fun InAppWindowOverlay(
    windows: List<FloatingWindowState>,
    onBringToFront: (String) -> Unit,
    onMoveWindow: (String, Float, Float) -> Unit,
    onResizeWindow: (String, Float, Float) -> Unit,
    onToggleMinimize: (String) -> Unit,
    onToggleMaximize: (String) -> Unit,
    onCloseWindow: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (windows.isEmpty()) return

    val context = LocalContext.current
    val webViews = remember { mutableStateMapOf<String, WebView>() }
    val loadedSeq = remember { mutableStateMapOf<String, Int>() }
    val autoPlayFlags = remember { mutableStateMapOf<String, Boolean>() }
    val pageProgress = remember { mutableStateMapOf<String, Int>() }
    val pageTitles = remember { mutableStateMapOf<String, String>() }
    val activeIds = windows.map { it.id }.toSet()

    DisposableEffect(activeIds) {
        val removed = webViews.keys.filter { it !in activeIds }
        removed.forEach { id ->
            webViews.remove(id)?.apply {
                stopLoading()
                (parent as? ViewGroup)?.removeView(this)
                destroy()
            }
            pageProgress.remove(id)
            pageTitles.remove(id)
            loadedSeq.remove(id)
            autoPlayFlags.remove(id)
        }
        onDispose { }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViews.values.forEach { wv ->
                wv.stopLoading()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
            webViews.clear()
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerWidthDp = maxWidth.value
        val containerHeightDp = maxHeight.value
        val visibleWindows = windows.filter { !it.isMinimized }.sortedBy { it.zIndex }
        val minimizedWindows = windows.filter { it.isMinimized }

        visibleWindows.forEach { win ->
            key(win.id) {
                autoPlayFlags[win.id] = win.autoPlay
                val webView = webViews.getOrPut(win.id) {
                    loadedSeq[win.id] = win.loadSeq
                    createConfiguredWebView(
                        context = context,
                        initialUrl = win.url,
                        shouldAutoPlay = { autoPlayFlags[win.id] == true },
                        onProgress = { progress -> pageProgress[win.id] = progress },
                        onTitle = { title -> if (title.isNotBlank()) pageTitles[win.id] = title }
                    )
                }
                if (loadedSeq[win.id] != win.loadSeq) {
                    loadedSeq[win.id] = win.loadSeq
                    pageTitles[win.id] = win.title
                    webView.loadUrl(win.url)
                }
                val isTop = win.id == visibleWindows.lastOrNull()?.id
                val progress = pageProgress[win.id] ?: 100
                val displayTitle = pageTitles[win.id]?.takeIf { it.isNotBlank() } ?: win.title

                FloatingDesktopWindow(
                    window = win,
                    displayTitle = displayTitle,
                    progress = progress,
                    isTop = isTop,
                    containerWidthDp = containerWidthDp,
                    containerHeightDp = containerHeightDp,
                    webView = webView,
                    onFocus = { onBringToFront(win.id) },
                    onMove = { nx, ny -> onMoveWindow(win.id, nx, ny) },
                    onResize = { nw, nh -> onResizeWindow(win.id, nw, nh) },
                    onMinimize = { onToggleMinimize(win.id) },
                    onMaximize = { onToggleMaximize(win.id) },
                    onClose = { onCloseWindow(win.id) },
                    onOpenExternal = {
                        val currentUrl = webView.url ?: win.url
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                        }
                    }
                )
            }
        }

        if (minimizedWindows.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 58.dp)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
            ) {
                items(minimizedWindows, key = { it.id }) { win ->
                    Surface(
                        onClick = { onToggleMinimize(win.id) },
                        shape = RoundedCornerShape(50),
                        color = ObsidianSurface.copy(alpha = 0.94f),
                        border = BorderStroke(1.dp, CyanPresence.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("window_dock_pill_${win.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (win.kind == InAppWindowKind.YOUTUBE) {
                                    Icons.Outlined.PlayCircle
                                } else {
                                    Icons.Outlined.Public
                                },
                                contentDescription = null,
                                tint = CyanPresence,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = (pageTitles[win.id] ?: win.title).take(18),
                                style = MaterialTheme.typography.labelLarge,
                                color = TitaniumPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingDesktopWindow(
    window: FloatingWindowState,
    displayTitle: String,
    progress: Int,
    isTop: Boolean,
    containerWidthDp: Float,
    containerHeightDp: Float,
    webView: WebView,
    onFocus: () -> Unit,
    onMove: (Float, Float) -> Unit,
    onResize: (Float, Float) -> Unit,
    onMinimize: () -> Unit,
    onMaximize: () -> Unit,
    onClose: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val density = LocalDensity.current
    var liveX by remember(window.id, window.xDp) { mutableFloatStateOf(window.xDp) }
    var liveY by remember(window.id, window.yDp) { mutableFloatStateOf(window.yDp) }
    var liveW by remember(window.id, window.widthDp) { mutableFloatStateOf(window.widthDp) }
    var liveH by remember(window.id, window.heightDp) { mutableFloatStateOf(window.heightDp) }

    val minW = 240f
    val minH = 190f
    val maxW = (containerWidthDp - 12f).coerceAtLeast(minW)
    val maxH = (containerHeightDp - 78f).coerceAtLeast(minH)

    val effW = if (window.isMaximized) containerWidthDp - 12f else liveW.coerceIn(minW, maxW)
    val effH = if (window.isMaximized) containerHeightDp - 86f else liveH.coerceIn(minH, maxH)
    val effX = if (window.isMaximized) 6f else liveX.coerceIn(4f, (containerWidthDp - effW - 4f).coerceAtLeast(4f))
    val effY = if (window.isMaximized) 12f else liveY.coerceIn(8f, (containerHeightDp - effH - 64f).coerceAtLeast(8f))

    val xPx = with(density) { effX.dp.toPx() }
    val yPx = with(density) { effY.dp.toPx() }

    AnimatedVisibility(
        visible = true,
        enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.92f),
        exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.92f)
    ) {
        Surface(
            shape = RoundedCornerShape(if (window.isMaximized) 16.dp else 18.dp),
            color = ObsidianSurface,
            border = BorderStroke(
                width = if (isTop) 1.5.dp else 1.dp,
                color = if (isTop) CyanPresence.copy(alpha = 0.85f) else ObsidianOutline
            ),
            modifier = Modifier
                .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
                .width(effW.dp)
                .height(effH.dp)
                .shadow(if (isTop) 20.dp else 8.dp, RoundedCornerShape(18.dp))
                .clickable(interactionSource = null, indication = null) { onFocus() }
                .testTag("floating_window_${window.id}")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(if (isTop) CyanDeepContainer.copy(alpha = 0.88f) else ObsidianElevated)
                        .pointerInput(window.id, window.isMaximized, containerWidthDp, containerHeightDp) {
                            if (window.isMaximized) return@pointerInput
                            detectDragGestures(
                                onDragStart = { onFocus() },
                                onDragEnd = { onMove(liveX, liveY) },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val dxDp = dragAmount.x / density.density
                                    val dyDp = dragAmount.y / density.density
                                    liveX = (liveX + dxDp).coerceIn(4f, (containerWidthDp - effW - 4f).coerceAtLeast(4f))
                                    liveY = (liveY + dyDp).coerceIn(8f, (containerHeightDp - effH - 64f).coerceAtLeast(8f))
                                }
                            )
                        }
                        .padding(start = 8.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (window.kind == InAppWindowKind.YOUTUBE) {
                            Icons.Outlined.PlayCircle
                        } else {
                            Icons.Outlined.Public
                        },
                        contentDescription = null,
                        tint = CyanPresence,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = TitaniumPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            onFocus()
                            if (webView.canGoBack()) webView.goBack()
                        },
                        modifier = Modifier.testTag("window_back_${window.id}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Atrás",
                            tint = TitaniumSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onMinimize,
                        modifier = Modifier.testTag("window_minimize_${window.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Remove,
                            contentDescription = "Minimizar",
                            tint = TitaniumSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onMaximize,
                        modifier = Modifier.testTag("window_maximize_${window.id}")
                    ) {
                        Icon(
                            imageVector = if (window.isMaximized) {
                                Icons.Outlined.CloseFullscreen
                            } else {
                                Icons.Outlined.OpenInFull
                            },
                            contentDescription = "Maximizar o restaurar",
                            tint = TitaniumSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onOpenExternal,
                        modifier = Modifier.testTag("window_external_${window.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInNew,
                            contentDescription = "Abrir fuera",
                            tint = TitaniumSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("window_close_${window.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cerrar ventana",
                            tint = TitaniumPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        color = CyanPresence,
                        trackColor = ObsidianOutline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        factory = {
                            (webView.parent as? ViewGroup)?.removeView(webView)
                            webView
                        },
                        update = { view ->
                            view.visibility = View.VISIBLE
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp))
                    )

                    if (!window.isMaximized) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .pointerInput(window.id, containerWidthDp, containerHeightDp) {
                                    detectDragGestures(
                                        onDragStart = { onFocus() },
                                        onDragEnd = { onResize(liveW, liveH) },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val dw = dragAmount.x / density.density
                                            val dh = dragAmount.y / density.density
                                            liveW = (liveW + dw).coerceIn(minW, maxW)
                                            liveH = (liveH + dh).coerceIn(minH, maxH)
                                        }
                                    )
                                },
                            contentAlignment = Alignment.BottomEnd
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(6.dp)
                                    .size(12.dp)
                                    .background(CyanPresence.copy(alpha = 0.72f), RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredWebView(
    context: android.content.Context,
    initialUrl: String,
    shouldAutoPlay: () -> Boolean,
    onProgress: (Int) -> Unit,
    onTitle: (String) -> Unit
): WebView {
    return WebView(context).apply {
        setBackgroundColor(android.graphics.Color.rgb(8, 12, 19))
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportMultipleWindows(false)
            userAgentString = settings.userAgentString + " CapitainInApp/1.0"
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgress(newProgress)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) onTitle(title)
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return true
                val scheme = uri.scheme?.lowercase().orEmpty()
                return !(scheme == "https" || scheme == "about")
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (!shouldAutoPlay() || view == null || url == null) return
                val lower = url.lowercase()
                if (lower.contains("youtube.com/results")) {
                    val clickFirstJs = """
                        (function() {
                            var tries = 0;
                            var timer = setInterval(function() {
                                tries++;
                                var link = document.querySelector('a[href*="/watch?v="]');
                                if (link) {
                                    clearInterval(timer);
                                    link.click();
                                }
                                if (tries > 14) clearInterval(timer);
                            }, 450);
                        })();
                    """.trimIndent()
                    view.evaluateJavascript(clickFirstJs, null)
                } else if (lower.contains("youtube.com/watch") || lower.contains("youtube.com/embed")) {
                    val playJs = """
                        (function() {
                            var tries = 0;
                            var timer = setInterval(function() {
                                tries++;
                                var v = document.querySelector('video');
                                if (v) {
                                    v.muted = false;
                                    var p = v.play();
                                    if (p && p.catch) { p.catch(function(){}); }
                                    var btn = document.querySelector('.ytp-large-play-button, button[aria-label*="Play"], button[aria-label*="Reproducir"]');
                                    if (btn && v.paused) { btn.click(); }
                                    if (!v.paused && tries >= 3) clearInterval(timer);
                                }
                                if (tries > 18) clearInterval(timer);
                            }, 500);
                        })();
                    """.trimIndent()
                    view.evaluateJavascript(playJs, null)
                }
            }
        }
        loadUrl(initialUrl)
    }
}
