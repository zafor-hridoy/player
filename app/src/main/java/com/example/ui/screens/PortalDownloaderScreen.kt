package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.data.media.AlbumArtCache
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.diagnostics.AppDiagnosticsLog
import com.example.diagnostics.DiagCategory
import com.example.downloader.BuiltInDownloadEngine
import com.example.downloader.DownloadCaptureManager
import com.example.downloader.DownloadDiagnosticsLogger
import com.example.downloader.DownloadEngine
import com.example.downloader.DownloadEngineChoice
import com.example.downloader.DownloadEnginePolicy
import com.example.downloader.DownloadErrorClassifier
import com.example.downloader.DownloadErrorReason
import com.example.downloader.DownloadPipelinePhase
import com.example.downloader.DownloadSecurity
import com.example.downloader.EngineDownloadService
import com.example.downloader.EngineInitState
import com.example.ui.components.PulseBadgeChip
import com.example.ui.components.PulseSmallInfoLine
import com.example.ui.theme.LocalReducedMotion
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.PulseRadius
import com.example.ui.theme.PulseSignatureGlowBackdrop
import com.example.ui.theme.PulseSpace
import com.example.ui.theme.EncordeThemeTokens
import com.example.ui.theme.PulseType
import com.example.ui.theme.TabularTimeStyle
import com.example.ui.theme.pressScale
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.ByteArrayInputStream

private val PORTAL_ENDPOINTS = listOf(
    "https://y2mate.gs/",
    "https://y2mate.nu/",
    "https://ytmp3.as/"
)
private const val PORTAL_ENDPOINT = "https://y2mate.gs/"

private val BLOCKED_AD_HOSTS = setOf(
    "doubleclick.net",
    "googlesyndication.com",
    "googletagmanager.com",
    "google-analytics.com",
    "popads.net",
    "popcash.net",
    "propellerads.com",
    "adsterra.com",
    "highperformanceformat.com",
    "monetag.com",
    "onclicka.com",
    "onclickalgo.com",
    "exoclick.com",
    "juicyads.com",
    "trafficjunky.com",
    "adskeeper.com",
    "mgid.com",
    "acscdn.com",
    "alwingulla.com",
    "richpush.co",
    "pushame.com",
    "in-page-push.com",
    "mc.yandex.ru",
    "yandex.ru"
)

private val BLOB_AND_OPEN_HOOK_JS = """
(function() {
  if (window.__pulseHooksInstalled) return;
  window.__pulseHooksInstalled = true;
  window.__pulseState = window.__pulseState || {};
  window.__pulseBlobSourceUrls = {};
  window.__pulseBlobs = {};
  window.__pulseLastAudioUrl = '';

  function looksLikeAudio(url, ct) {
    var u = (url || '').toLowerCase();
    var c = (ct || '').toLowerCase();
    return c.indexOf('audio/') === 0 ||
      c.indexOf('application/octet-stream') === 0 ||
      u.indexOf('.mp3') >= 0 || u.indexOf('.m4a') >= 0 ||
      u.indexOf('.ogg') >= 0 || u.indexOf('.flac') >= 0 ||
      u.indexOf('.wav') >= 0 || u.indexOf('mime=audio') >= 0;
  }

  window.open = function(url) {
    try {
      if (url && typeof url === 'string' && (url.indexOf('http://') === 0 || url.indexOf('https://') === 0)) {
        window.__pulseState.possibleUrl = url;
      }
    } catch (e) {}
    return null;
  };

  if (typeof window.fetch === 'function') {
    var origFetch = window.fetch;
    window.fetch = function(input) {
      var reqUrl = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
      return origFetch.apply(this, arguments).then(function(resp) {
        try {
          var finalUrl = (resp && resp.url) ? resp.url : reqUrl;
          var ct = (resp && resp.headers && resp.headers.get) ? (resp.headers.get('content-type') || '') : '';
          if (finalUrl && (finalUrl.indexOf('http://') === 0 || finalUrl.indexOf('https://') === 0) && looksLikeAudio(finalUrl, ct)) {
            window.__pulseLastAudioUrl = finalUrl;
          }
        } catch (e) {}
        return resp;
      });
    };
  }

  if (window.XMLHttpRequest) {
    var origOpen = XMLHttpRequest.prototype.open;
    var origSend = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function(method, url) {
      this.__pulseReqUrl = (typeof url === 'string') ? url : '';
      return origOpen.apply(this, arguments);
    };
    XMLHttpRequest.prototype.send = function() {
      this.addEventListener('load', function() {
        try {
          var finalUrl = this.responseURL || this.__pulseReqUrl || '';
          var ct = this.getResponseHeader ? (this.getResponseHeader('content-type') || '') : '';
          if (finalUrl && (finalUrl.indexOf('http://') === 0 || finalUrl.indexOf('https://') === 0) && looksLikeAudio(finalUrl, ct)) {
            window.__pulseLastAudioUrl = finalUrl;
          }
        } catch (e) {}
      });
      return origSend.apply(this, arguments);
    };
  }

  var origCreateObjectURL = URL.createObjectURL;
  URL.createObjectURL = function(blob) {
    var blobUrl = origCreateObjectURL.apply(this, arguments);
    try {
      if (blob && typeof blob.slice === 'function') {
        window.__pulseBlobs[blobUrl] = blob;
      }
      if (window.__pulseLastAudioUrl) {
        window.__pulseBlobSourceUrls[blobUrl] = window.__pulseLastAudioUrl;
      }
    } catch (e) {}
    return blobUrl;
  };

  function captureBlobOrDirect(href, fileName) {
    var sourceUrl = window.__pulseBlobSourceUrls[href] || window.__pulseLastAudioUrl || '';
    if (sourceUrl && (sourceUrl.indexOf('http://') === 0 || sourceUrl.indexOf('https://') === 0)) {
      window.__pulseState.directUrl = sourceUrl;
      return;
    }
    var blobObj = window.__pulseBlobs[href];
    window.__pulseState.blobUrl = href;
    window.__pulseState.blobFileName = fileName || '';
    window.__pulseState.blobMime = (blobObj && blobObj.type) ? blobObj.type : '';
  }

  window.__pulseStartBlobRead = function(targetUrl) {
    window.__pulseBlobInit = { ready: false, size: 0, type: '', error: '' };
    window.__pulseActiveBlob = null;
    window.__pulseChunkResult = null;
    try {
      var cached = window.__pulseBlobs[targetUrl];
      if (cached && typeof cached.slice === 'function') {
        window.__pulseActiveBlob = cached;
        window.__pulseBlobInit = { ready: true, size: cached.size || 0, type: cached.type || '', error: '' };
        return;
      }
      var isHttp = targetUrl && (targetUrl.indexOf('http://') === 0 || targetUrl.indexOf('https://') === 0);
      var fetchOpts = isHttp ? { credentials: 'include' } : undefined;
      fetch(targetUrl, fetchOpts).then(function(r) {
        if (!r.ok) {
          throw new Error('HTTP ' + r.status);
        }
        var ct = (r.headers && r.headers.get) ? (r.headers.get('content-type') || '') : '';
        return r.blob().then(function(b) {
          return { blob: b, ct: ct };
        });
      }).then(function(res) {
        var b = res.blob;
        window.__pulseActiveBlob = b;
        window.__pulseBlobInit = {
          ready: true,
          size: b.size || 0,
          type: b.type || res.ct || '',
          error: ''
        };
      }).catch(function(err) {
        window.__pulseBlobInit = { ready: false, size: 0, type: '', error: String(err || 'In-page fetch failed') };
      });
    } catch (e) {
      window.__pulseBlobInit = { ready: false, size: 0, type: '', error: String(e || 'Blob init failed') };
    }
  };

  window.__pulsePollBlobInit = function() {
    return JSON.stringify(window.__pulseBlobInit || { ready: false, size: 0, type: '', error: '' });
  };

  window.__pulseRequestBlobChunk = function(offset, length) {
    window.__pulseChunkResult = null;
    try {
      var b = window.__pulseActiveBlob;
      if (!b) {
        window.__pulseChunkResult = { done: true, eof: true, data: '', error: 'Blob missing' };
        return;
      }
      var total = b.size || 0;
      if (offset >= total) {
        window.__pulseChunkResult = { done: true, eof: true, data: '', error: '' };
        return;
      }
      var end = Math.min(offset + length, total);
      var slice = b.slice(offset, end);
      var reader = new FileReader();
      reader.onloadend = function() {
        var res = typeof reader.result === 'string' ? reader.result : '';
        var idx = res.indexOf('base64,');
        var pure = idx >= 0 ? res.substring(idx + 7) : res;
        window.__pulseChunkResult = { done: true, eof: end >= total, data: pure, error: '' };
      };
      reader.onerror = function() {
        window.__pulseChunkResult = { done: true, eof: true, data: '', error: 'Chunk read error' };
      };
      reader.readAsDataURL(slice);
    } catch (e) {
      window.__pulseChunkResult = { done: true, eof: true, data: '', error: String(e || 'Chunk slice error') };
    }
  };

  window.__pulsePollBlobChunk = function() {
    if (!window.__pulseChunkResult) return '';
    var out = JSON.stringify(window.__pulseChunkResult);
    window.__pulseChunkResult = null;
    return out;
  };

  window.__pulseReleaseBlobRead = function() {
    window.__pulseActiveBlob = null;
    window.__pulseBlobInit = null;
    window.__pulseChunkResult = null;
  };

  document.addEventListener('click', function(ev) {
    var el = ev.target ? ev.target.closest('a') : null;
    if (!el) return;
    var href = el.getAttribute('href') || '';
    if (href.indexOf('blob:') === 0) {
      ev.preventDefault();
      captureBlobOrDirect(href, el.getAttribute('download') || '');
    }
  }, true);

  var origAnchorClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function() {
    try {
      var href = this.href || '';
      if ((href.indexOf('http://') === 0 || href.indexOf('https://') === 0) &&
          (this.hasAttribute('download') || href.indexOf('.mp3') >= 0)) {
        window.__pulseState.directUrl = href;
        return;
      }
      if (href.indexOf('blob:') === 0) {
        captureBlobOrDirect(href, this.getAttribute('download') || '');
        return;
      }
    } catch (e) {}
    return origAnchorClick.apply(this, arguments);
  };
})();
""".trimIndent()

private val POLL_PORTAL_STATE_JS = """
(function() {
  var s = window.__pulseState || {};
  var out = {
    stage: s.stage || '',
    detail: s.detail || '',
    title: s.title || '',
    error: s.error || '',
    directUrl: s.directUrl || '',
    possibleUrl: s.possibleUrl || '',
    blobUrl: s.blobUrl || '',
    blobFileName: s.blobFileName || '',
    blobMime: s.blobMime || '',
    siteCompleted: !!s.siteCompleted
  };
  s.error = '';
  s.directUrl = '';
  s.possibleUrl = '';
  s.blobUrl = '';
  s.blobFileName = '';
  s.blobMime = '';
  return JSON.stringify(out);
})();
""".trimIndent()

private data class PendingBlobDownload(
    val blobUrl: String,
    val suggestedName: String?,
    val mimeType: String?,
    val isInPageFetchFallback: Boolean = false
)

private suspend fun evaluateJsString(webView: WebView, script: String): String {
    return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        webView.evaluateJavascript(script) { raw ->
            val decoded = if (raw.isNullOrBlank() || raw == "null") {
                ""
            } else {
                runCatching { JSONObject("{\"v\":$raw}").optString("v", "") }.getOrDefault("")
            }
            if (cont.isActive) {
                cont.resumeWith(Result.success(decoded))
            }
        }
    }
}

private enum class ExtractionStage(val label: String, val baseProgress: Int) {
    IDLE("Ready", 0),
    CONNECTING("Connecting to converter", 15),
    ANALYZING("Preparing audio", 32),
    CONVERTING("Converting to MP3", 52),
    CAPTURING("Capturing audio link", 64),
    DOWNLOADING("Downloading MP3", 70),
    VERIFYING("Verifying audio", 95),
    SAVING("Saving to library", 98),
    TIMED_OUT("Conversion timed out", 0)
}

private enum class DownloadButtonState {
    IDLE,
    LOADING,
    SUCCESS,
    ERROR
}

@Suppress("DEPRECATION")
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PortalDownloaderScreen(
    downloadManager: DownloadCaptureManager,
    downloadTasks: List<DownloadTask>,
    hasMiniPlayer: Boolean,
    downloadEngineChoice: DownloadEngineChoice = DownloadEngineChoice.BUILT_IN,
    onSelectDownloadEngineChoice: (DownloadEngineChoice) -> Unit = {},
    sharedLinkText: String? = null,
    onConsumeSharedLink: () -> Unit = {},
    onBack: () -> Unit,
    onPlayDownloadedUri: (savedUri: String, fileName: String) -> Unit
) {
    val context = LocalContext.current
    val tokens = EncordeThemeTokens
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val composeClipboard = LocalClipboardManager.current

    val engineState by BuiltInDownloadEngine.state.collectAsStateWithLifecycle()
    val pendingAutoFallback by downloadManager.pendingAutoWebsiteFallback.collectAsStateWithLifecycle()
    var routedNotice by remember { mutableStateOf<String?>(null) }
    var autoFallbackBannerVisible by remember { mutableStateOf(false) }

    var linkInput by remember { mutableStateOf("") }
    var isUrlFocused by remember { mutableStateOf(false) }
    var pastedFeedback by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf(ExtractionStage.IDLE) }
    var buttonState by remember { mutableStateOf(DownloadButtonState.IDLE) }
    var stageDetail by remember { mutableStateOf<String?>(null) }
    var stageError by remember { mutableStateOf<String?>(null) }
    var showVerificationView by remember { mutableStateOf(false) }
    var isWebViewMounted by remember { mutableStateOf(false) }
    var headlessWebView by remember { mutableStateOf<WebView?>(null) }
    var activeConversionUrl by remember { mutableStateOf<String?>(null) }
    var activeYoutubeId by remember { mutableStateOf<String?>(null) }
    var extractedSongTitle by remember { mutableStateOf<String?>(null) }
    var capturedForSession by remember { mutableStateOf(false) }
    var activeMirrorIndex by remember { mutableIntStateOf(0) }
    var automationInjectedForMirror by remember { mutableIntStateOf(-1) }
    var pendingBlobDownload by remember { mutableStateOf<PendingBlobDownload?>(null) }
    var blobBytesTransferred by remember { mutableStateOf(0L) }
    var siteCompletedAtMs by remember { mutableStateOf<Long?>(null) }
    val activeDownloadPhase by downloadManager.activePhase.collectAsStateWithLifecycle()

    fun readClipboardText(): String {
        val fromCompose = runCatching { composeClipboard.getText()?.text.orEmpty() }.getOrDefault("")
        if (fromCompose.isNotBlank()) return fromCompose.trim()
        val sysClip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clipData = sysClip?.primaryClip ?: return ""
        if (clipData.itemCount <= 0) return ""
        return runCatching {
            clipData.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        }.getOrDefault("")
    }

    fun copyToSystemClipboard(label: String, text: String) {
        val sysClip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        sysClip?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun recordWebsiteError(rawError: String, urlOverride: String? = null) {
        val targetUrl = urlOverride ?: activeConversionUrl ?: linkInput.trim().ifBlank { null }
        val mapped = DownloadErrorClassifier.classifyWebsiteError(rawError)
        downloadManager.recordWebsiteFailureTask(
            url = targetUrl,
            title = extractedSongTitle,
            rawError = rawError,
            reason = mapped
        )
    }

    fun startBuiltInDownload(
        rawText: String,
        allowAutoFallback: Boolean = false,
        modeLabel: String = "built-in-card"
    ) {
        when (val extracted = BuiltInDownloadEngine.extractFirstHttpUrl(rawText)) {
            is DownloadSecurity.UrlValidationResult.Invalid -> {
                routedNotice = extracted.reason
                DownloadDiagnosticsLogger.logError(
                    engine = DownloadEngine.BUILT_IN,
                    url = rawText,
                    reason = DownloadErrorReason.LINK_NOT_SUPPORTED,
                    rawError = extracted.reason,
                    context = context
                )
            }
            is DownloadSecurity.UrlValidationResult.Valid -> {
                val safeUrl = extracted.url.toString()
                routedNotice = null
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "engine link accepted host=${AppDiagnosticsLog.safeDomain(safeUrl)}"
                )
                EngineDownloadService.startDownload(
                    context = context,
                    url = safeUrl,
                    allowAutoFallback = allowAutoFallback,
                    modeLabel = modeLabel
                )
                if (modeLabel != "built-in-retry") {
                    linkInput = ""
                }
            }
        }
    }

    LaunchedEffect(routedNotice) {
        if (routedNotice != null) {
            delay(3000L)
            routedNotice = null
        }
    }

    // Section entrance stagger (50ms apart, fade + 12dp up, once per visit)
    val sec0 = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val sec1 = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val sec2 = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!reducedMotion) {
            sec0.animateTo(1f, MotionTokens.standardTween(MotionTokens.Base))
            delay(50L)
            sec1.animateTo(1f, MotionTokens.standardTween(MotionTokens.Base))
            delay(50L)
            sec2.animateTo(1f, MotionTokens.standardTween(MotionTokens.Base))
        }
    }

    // Paste icon morph back after 1.2s
    LaunchedEffect(pastedFeedback) {
        if (pastedFeedback) {
            delay(1200L)
            pastedFeedback = false
        }
    }

    // Success / error state auto-reset after 1.5s
    val errorShakeX = remember { Animatable(0f) }
    val checkDrawProgress = remember { Animatable(0f) }
    LaunchedEffect(buttonState) {
        when (buttonState) {
            DownloadButtonState.SUCCESS -> {
                checkDrawProgress.snapTo(0f)
                checkDrawProgress.animateTo(
                    1f,
                    MotionTokens.standardTween(if (reducedMotion) MotionTokens.ReducedFade else MotionTokens.Base)
                )
                delay(1500L)
                buttonState = DownloadButtonState.IDLE
            }
            DownloadButtonState.ERROR -> {
                if (!reducedMotion) {
                    // 3x +-6dp over 300ms
                    listOf(-6f, 6f, -6f, 6f, -6f, 6f, 0f).forEach { target ->
                        errorShakeX.animateTo(target, tween(42))
                    }
                }
                delay(1500L)
                buttonState = DownloadButtonState.IDLE
            }
            else -> {
                errorShakeX.snapTo(0f)
                checkDrawProgress.snapTo(0f)
            }
        }
    }

    BackHandler {
        if (showVerificationView) {
            showVerificationView = false
        } else {
            onBack()
        }
    }

    LaunchedEffect(showVerificationView) {
        if (showVerificationView) {
            headlessWebView?.evaluateJavascript(
                "if (window.__pulseTimer) { clearInterval(window.__pulseTimer); window.__pulseTimer = null; }",
                null
            )
        }
    }

    // Reflect native download verification & saving stages in UI
    LaunchedEffect(activeDownloadPhase, stage) {
        if (stage == ExtractionStage.DOWNLOADING || stage == ExtractionStage.VERIFYING || stage == ExtractionStage.SAVING) {
            when (activeDownloadPhase) {
                DownloadPipelinePhase.VERIFYING -> {
                    stage = ExtractionStage.VERIFYING
                    stageDetail = "Verifying audio"
                }
                DownloadPipelinePhase.SAVING -> {
                    stage = ExtractionStage.SAVING
                    stageDetail = "Saving to Music/Encorde"
                }
                else -> {}
            }
        }
    }

    // Automatic in-page fetch fallback when native OkHttp fetch fails (403/404, cleartext, wrong content-type, network)
    LaunchedEffect(downloadManager) {
        downloadManager.nativeFallbackRequests.collect { req ->
            if (isWebViewMounted && headlessWebView != null) {
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "starting in-page fetch fallback domain=${AppDiagnosticsLog.safeDomain(req.url)}"
                )
                capturedForSession = true
                stage = ExtractionStage.DOWNLOADING
                stageDetail = "Downloading in converter"
                buttonState = DownloadButtonState.LOADING
                pendingBlobDownload = PendingBlobDownload(
                    blobUrl = req.url,
                    suggestedName = req.suggestedName ?: extractedSongTitle,
                    mimeType = req.mimeType,
                    isInPageFetchFallback = true
                )
            } else {
                capturedForSession = false
                stage = ExtractionStage.IDLE
                stageDetail = null
                val rawErr = req.reason.ifBlank { "Could not download audio stream." }
                stageError = rawErr
                buttonState = DownloadButtonState.ERROR
                recordWebsiteError(rawErr)
            }
        }
    }

    // 10s watchdog after converter reports "completed" / ready download button without reaching download stage
    LaunchedEffect(siteCompletedAtMs, capturedForSession, stage) {
        if (siteCompletedAtMs != null && !capturedForSession &&
            (stage == ExtractionStage.CONVERTING || stage == ExtractionStage.CAPTURING || stage == ExtractionStage.ANALYZING)
        ) {
            delay(10_000L)
            if (!capturedForSession &&
                (stage == ExtractionStage.CONVERTING || stage == ExtractionStage.CAPTURING || stage == ExtractionStage.ANALYZING)
            ) {
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "post-completed capture timeout (10s) stage=$stage"
                )
                headlessWebView?.evaluateJavascript(
                    "if (window.__pulseTimer) { clearInterval(window.__pulseTimer); window.__pulseTimer = null; }",
                    null
                )
                siteCompletedAtMs = null
                stage = ExtractionStage.IDLE
                stageDetail = null
                buttonState = DownloadButtonState.ERROR
                val rawErr = "Converter finished, but no download was captured — tap to retry or open Portal view."
                stageError = rawErr
                recordWebsiteError(rawErr)
            }
        }
    }

    // 45s no-progress stall watchdog across extraction and download
    val activeDownloadingTask = downloadTasks.firstOrNull { !it.isBuiltInEngine && it.status == DownloadStatus.DOWNLOADING }
    val isPipelineActive = stage == ExtractionStage.CONNECTING ||
        stage == ExtractionStage.ANALYZING ||
        stage == ExtractionStage.CONVERTING ||
        stage == ExtractionStage.CAPTURING ||
        stage == ExtractionStage.DOWNLOADING ||
        stage == ExtractionStage.VERIFYING ||
        stage == ExtractionStage.SAVING
    val progressSignature = "$stage|${stageDetail.orEmpty()}|${activeDownloadingTask?.progressPercent ?: -1}|$blobBytesTransferred|$activeMirrorIndex"
    LaunchedEffect(isPipelineActive, progressSignature) {
        if (isPipelineActive) {
            delay(DownloadCaptureManager.STALL_TIMEOUT_MS)
            if (stage == ExtractionStage.CONNECTING ||
                stage == ExtractionStage.ANALYZING ||
                stage == ExtractionStage.CONVERTING ||
                stage == ExtractionStage.CAPTURING ||
                stage == ExtractionStage.DOWNLOADING ||
                stage == ExtractionStage.VERIFYING ||
                stage == ExtractionStage.SAVING
            ) {
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "45s stall watchdog triggered stage=$stage"
                )
                headlessWebView?.evaluateJavascript(
                    "if (window.__pulseTimer) { clearInterval(window.__pulseTimer); window.__pulseTimer = null; } if (window.__pulseReleaseBlobRead) window.__pulseReleaseBlobRead();",
                    null
                )
                headlessWebView?.stopLoading()
                pendingBlobDownload = null
                capturedForSession = false
                siteCompletedAtMs = null
                if (!showVerificationView) {
                    isWebViewMounted = false
                }
                val hadActiveWebsiteTask = downloadTasks.any {
                    !it.isBuiltInEngine && it.status == DownloadStatus.DOWNLOADING
                }
                downloadManager.cancelActiveDownloadsAndCleanupTemp(DownloadCaptureManager.STALL_ERROR_MESSAGE)
                if (!hadActiveWebsiteTask) {
                    recordWebsiteError(DownloadCaptureManager.STALL_ERROR_MESSAGE)
                }
                stage = ExtractionStage.TIMED_OUT
                stageDetail = null
                buttonState = DownloadButtonState.ERROR
                stageError = DownloadCaptureManager.STALL_ERROR_MESSAGE
            }
        }
    }

    // Stream blob: or in-page fetched audio out of the converter WebView in ~512 KB base64 chunks via evaluateJavascript
    LaunchedEffect(pendingBlobDownload) {
        val blobReq = pendingBlobDownload ?: return@LaunchedEffect
        val wv = headlessWebView
        if (wv == null) {
            pendingBlobDownload = null
            capturedForSession = false
            stage = ExtractionStage.IDLE
            stageError = "Could not read audio stream."
            buttonState = DownloadButtonState.ERROR
            return@LaunchedEffect
        }
        var sessionId: String? = null
        try {
            AppDiagnosticsLog.log(
                DiagCategory.DOWNLOAD,
                "in-page chunked read start fallback=${blobReq.isInPageFetchFallback} domain=${AppDiagnosticsLog.safeDomain(blobReq.blobUrl)}"
            )
            // Ensure hooks exist even if converter navigated right before fallback
            evaluateJsString(wv, BLOB_AND_OPEN_HOOK_JS)
            val quotedBlob = JSONObject.quote(blobReq.blobUrl)
            evaluateJsString(wv, "window.__pulseStartBlobRead && window.__pulseStartBlobRead($quotedBlob);")
            var totalBytes = -1L
            var resolvedMime = blobReq.mimeType
            var ready = false
            repeat(120) {
                if (ready) return@repeat
                delay(200L)
                val initJson = evaluateJsString(wv, "window.__pulsePollBlobInit ? window.__pulsePollBlobInit() : ''")
                if (initJson.isNotBlank()) {
                    val obj = runCatching { JSONObject(initJson) }.getOrNull()
                    if (obj != null) {
                        val err = obj.optString("error").trim()
                        if (err.isNotBlank()) error(err)
                        if (obj.optBoolean("ready", false)) {
                            totalBytes = obj.optLong("size", -1L)
                            val jsType = obj.optString("type").trim()
                            if (jsType.isNotBlank()) resolvedMime = jsType
                            ready = true
                        }
                    }
                }
            }
            if (!ready || totalBytes <= 0L) {
                error("Could not prepare audio stream.")
            }
            AppDiagnosticsLog.log(
                DiagCategory.DOWNLOAD,
                "in-page blob ready bytes=$totalBytes mime=${resolvedMime.orEmpty()}"
            )

            val preferredName = extractedSongTitle?.takeIf { it.isNotBlank() }?.let { "$it.mp3" }
                ?: blobReq.suggestedName?.takeIf { it.isNotBlank() }
            sessionId = downloadManager.startBlobSession(
                suggestedName = preferredName,
                mimeType = resolvedMime,
                expectedTotalBytes = totalBytes,
                youtubeVideoId = activeYoutubeId,
                sourceUrl = activeConversionUrl ?: linkInput.trim().ifBlank { null }
            )
            stage = ExtractionStage.DOWNLOADING
            stageDetail = "Downloading MP3"

            var offset = 0L
            val chunkSize = DownloadCaptureManager.BLOB_CHUNK_SIZE_BYTES
            while (offset < totalBytes) {
                evaluateJsString(wv, "window.__pulseRequestBlobChunk && window.__pulseRequestBlobChunk($offset, $chunkSize);")
                var chunkObj: JSONObject? = null
                repeat(200) {
                    if (chunkObj != null) return@repeat
                    delay(50L)
                    val chunkJson = evaluateJsString(wv, "window.__pulsePollBlobChunk ? window.__pulsePollBlobChunk() : ''")
                    if (chunkJson.isNotBlank()) {
                        chunkObj = runCatching { JSONObject(chunkJson) }.getOrNull()
                    }
                }
                val parsed = chunkObj ?: error(DownloadCaptureManager.STALL_ERROR_MESSAGE)
                val err = parsed.optString("error").trim()
                if (err.isNotBlank()) error(err)
                val b64 = parsed.optString("data", "")
                if (b64.isNotEmpty()) {
                    val written = downloadManager.appendBlobChunk(sessionId, b64)
                    blobBytesTransferred = written
                    offset = written
                } else {
                    break
                }
                if (parsed.optBoolean("eof", false)) break
            }

            stage = ExtractionStage.VERIFYING
            stageDetail = "Verifying audio"
            downloadManager.finishBlobSession(sessionId)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) {
                sessionId?.let { downloadManager.failBlobSession(it, DownloadCaptureManager.STALL_ERROR_MESSAGE) }
                throw t
            }
            val msg = t.localizedMessage ?: "Failed to save audio stream."
            AppDiagnosticsLog.log(
                DiagCategory.DOWNLOAD,
                "in-page chunked read failed err=${t.javaClass.simpleName}: ${msg.take(80)}"
            )
            val activeSid = sessionId
            if (activeSid != null) {
                downloadManager.failBlobSession(activeSid, msg)
            } else {
                recordWebsiteError(msg)
            }
            capturedForSession = false
            siteCompletedAtMs = null
            stage = ExtractionStage.IDLE
            stageDetail = null
            stageError = msg
            buttonState = DownloadButtonState.ERROR
        } finally {
            runCatching { wv.evaluateJavascript("if (window.__pulseReleaseBlobRead) window.__pulseReleaseBlobRead();", null) }
            pendingBlobDownload = null
        }
    }

    var lastObservedTaskId by remember { mutableStateOf<String?>(downloadTasks.firstOrNull { !it.isBuiltInEngine }?.id) }

    val latestWebsiteTask = downloadTasks.firstOrNull { !it.isBuiltInEngine }
    LaunchedEffect(latestWebsiteTask?.id, latestWebsiteTask?.status) {
        val latest = latestWebsiteTask ?: return@LaunchedEffect
        val isNewTask = latest.id != lastObservedTaskId
        val isDownloadActive = stage == ExtractionStage.DOWNLOADING ||
            stage == ExtractionStage.VERIFYING ||
            stage == ExtractionStage.SAVING ||
            stage == ExtractionStage.CAPTURING
        if (isDownloadActive && isNewTask &&
            (latest.status == DownloadStatus.SAVED || latest.status == DownloadStatus.FAILED)
        ) {
            lastObservedTaskId = latest.id
            stage = ExtractionStage.IDLE
            stageDetail = null
            siteCompletedAtMs = null
            if (!showVerificationView) {
                isWebViewMounted = false
            }
            if (latest.status == DownloadStatus.FAILED) {
                capturedForSession = false
                stageError = latest.errorReason ?: latest.errorMessage ?: "Could not download audio stream."
                buttonState = DownloadButtonState.ERROR
            } else {
                buttonState = DownloadButtonState.SUCCESS
                linkInput = ""
            }
        }
    }

    fun triggerAutomationScript(webView: WebView, targetLink: String) {
        val quotedUrl = JSONObject.quote(targetLink)
        val js = """
            (function() {
              if (window.__pulseTimer) clearInterval(window.__pulseTimer);
              window.__pulseState = window.__pulseState || {};
              var targetUrl = $quotedUrl;
              var submitted = false;
              var downloadClicked = false;
              var ticks = 0;

              function textOf(el) {
                return ((el && (el.innerText || el.textContent)) || '').trim().toLowerCase();
              }

              function isVisible(el) {
                return !!(el && (el.offsetWidth > 0 || el.offsetHeight > 0 || el.getClientRects().length > 0));
              }

              window.__pulseTimer = setInterval(function() {
                ticks++;
                if (ticks > 250) {
                  clearInterval(window.__pulseTimer);
                  return;
                }

                var errNode = document.querySelector('.form__error--message');
                if (errNode && isVisible(errNode)) {
                  var errMsg = (errNode.innerText || errNode.textContent || '').trim();
                  if (errMsg.length > 0) {
                    clearInterval(window.__pulseTimer);
                    window.__pulseState.error = 'Converter error: ' + errMsg;
                    return;
                  }
                }

                var titleNode = document.querySelector('.form__title');
                if (titleNode) {
                  var rawT = (titleNode.innerText || titleNode.textContent || '').trim();
                  if (rawT.length > 2 && rawT.toLowerCase().indexOf('paste your youtube link') < 0) {
                    window.__pulseState.title = rawT;
                  }
                }

                var progNode = document.querySelector('.form__input--progress, .progress, [class*="progress"], [class*="status"]');
                if (progNode && isVisible(progNode)) {
                  var progTxt = (progNode.innerText || progNode.textContent || '').trim();
                  if (progTxt && progTxt.length <= 120) {
                    window.__pulseState.detail = progTxt;
                    var lowerProg = progTxt.toLowerCase();
                    if (lowerProg.indexOf('complet') >= 0 || lowerProg.indexOf('ready') >= 0 || lowerProg.indexOf('done') >= 0) {
                      window.__pulseState.siteCompleted = true;
                    } else if (lowerProg.indexOf('convert') >= 0) {
                      window.__pulseState.stage = 'CONVERTING';
                    }
                  }
                }

                function findDownloadButton() {
                  var primary = document.querySelector('.form__actions--download button.download, button.download, a.download, a[download]');
                  if (primary && isVisible(primary)) return primary;
                  var candidates = document.querySelectorAll('button, a');
                  for (var i = 0; i < candidates.length; i++) {
                    var el = candidates[i];
                    if (!isVisible(el)) continue;
                    var txt = textOf(el);
                    if (txt.indexOf('download') >= 0 &&
                        txt.indexOf('next') < 0 &&
                        txt.indexOf('another') < 0 &&
                        txt.indexOf('convert') < 0 &&
                        txt.indexOf('app') < 0 &&
                        txt.length <= 32) {
                      return el;
                    }
                  }
                  return null;
                }

                var dlBtn = findDownloadButton();
                if (dlBtn && isVisible(dlBtn)) {
                  if (!dlBtn.disabled && !dlBtn.hasAttribute('disabled') && !downloadClicked) {
                    downloadClicked = true;
                    clearInterval(window.__pulseTimer);
                    window.__pulseState.siteCompleted = true;
                    window.__pulseState.stage = 'CAPTURING';
                    var resolvedHref = dlBtn.getAttribute('href') || dlBtn.href || '';
                    if (resolvedHref.indexOf('blob:') === 0) {
                      window.__pulseState.blobUrl = resolvedHref;
                      window.__pulseState.blobFileName = dlBtn.getAttribute('download') || '';
                    } else if (resolvedHref && (resolvedHref.indexOf('http://') === 0 || resolvedHref.indexOf('https://') === 0) && !dlBtn.onclick && dlBtn.tagName === 'A') {
                      window.__pulseState.directUrl = resolvedHref;
                    } else {
                      dlBtn.click();
                    }
                  } else if (!downloadClicked) {
                    window.__pulseState.stage = 'CONVERTING';
                  }
                  return;
                }

                if (!submitted && ticks >= 3) {
                  var input = document.querySelector('#link, input[name="link"], input[type="url"], input[type="text"]');
                  if (input) {
                    var formatBtns = document.querySelectorAll('.form__formats button');
                    for (var i = 0; i < formatBtns.length; i++) {
                      if (textOf(formatBtns[i]) === 'mp3' && !formatBtns[i].classList.contains('active')) {
                        formatBtns[i].click();
                        break;
                      }
                    }
                    input.focus();
                    var nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
                    if (nativeSetter && nativeSetter.set) {
                      nativeSetter.set.call(input, targetUrl);
                    } else {
                      input.value = targetUrl;
                    }
                    input.dispatchEvent(new Event('input', { bubbles: true }));
                    input.dispatchEvent(new Event('change', { bubbles: true }));
                    var submitBtn = document.querySelector('form button[type="submit"], button[type="submit"]');
                    if (submitBtn) {
                      submitted = true;
                      window.__pulseState.stage = 'ANALYZING';
                      setTimeout(function() {
                        try { submitBtn.click(); } catch (e) {}
                      }, 350);
                    }
                  }
                }
              }, 300);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    fun startMp3Download(overrideUrl: String? = null) {
        val rawCandidate = overrideUrl ?: linkInput
        val normalizedUrl = when (val validated = DownloadSecurity.normalizeUserDownloadInput(rawCandidate)) {
            is DownloadSecurity.UrlValidationResult.Valid -> validated.url.toString()
            is DownloadSecurity.UrlValidationResult.Invalid -> {
                AppDiagnosticsLog.log(
                    DiagCategory.DOWNLOAD,
                    "link rejected domain=${AppDiagnosticsLog.safeDomain(rawCandidate)} reason=${validated.reason}"
                )
                stageError = validated.reason
                buttonState = DownloadButtonState.ERROR
                recordWebsiteError(validated.reason, urlOverride = rawCandidate.trim().ifBlank { null })
                return
            }
        }

        if (overrideUrl != null) {
            linkInput = normalizedUrl
        }

        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "link accepted domain=${AppDiagnosticsLog.safeDomain(normalizedUrl)}"
        )

        stageError = null
        stageDetail = null
        showVerificationView = false
        extractedSongTitle = null
        capturedForSession = false
        siteCompletedAtMs = null
        pendingBlobDownload = null
        blobBytesTransferred = 0L
        activeMirrorIndex = 0
        automationInjectedForMirror = -1
        val extractedYtId = AlbumArtCache.extractYoutubeVideoId(normalizedUrl)
        activeYoutubeId = extractedYtId
        buttonState = DownloadButtonState.LOADING

        if (isDirectAudioUrl(normalizedUrl.lowercase())) {
            capturedForSession = true
            stage = ExtractionStage.DOWNLOADING
            downloadManager.enqueueHttpDownload(
                url = normalizedUrl,
                userAgent = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
                contentDisposition = null,
                mimeType = null,
                refererUrl = null,
                preferredTitle = null,
                youtubeVideoId = activeYoutubeId,
                allowInPageFallback = false,
                originalSourceUrl = normalizedUrl
            )
            return
        }

        val canonicalConversionUrl = if (extractedYtId != null) {
            "https://www.youtube.com/watch?v=$extractedYtId"
        } else {
            normalizedUrl
        }

        DownloadDiagnosticsLogger.logStart(
            engine = DownloadEngine.WEBSITE,
            url = canonicalConversionUrl,
            mode = "website-portal"
        )

        lastObservedTaskId = downloadTasks.firstOrNull { !it.isBuiltInEngine }?.id
        stage = ExtractionStage.CONNECTING
        stageDetail = "Connecting (${1}/${PORTAL_ENDPOINTS.size})"
        activeConversionUrl = canonicalConversionUrl
        isWebViewMounted = true
        headlessWebView?.let { wv ->
            wv.stopLoading()
            wv.loadUrl(PORTAL_ENDPOINTS[0])
        }
    }

    fun routeToWebsiteOrCopy(url: String) {
        if (buttonState == DownloadButtonState.LOADING || isPipelineActive) {
            copyToSystemClipboard("Encorde link", url)
            routedNotice = "Link copied: paste it"
        } else {
            linkInput = url
            startMp3Download(overrideUrl = url)
        }
    }

    fun routeLinkByChoice(
        rawText: String,
        choice: DownloadEngineChoice,
        sourceMode: String
    ) {
        when (val extracted = BuiltInDownloadEngine.extractFirstHttpUrl(rawText)) {
            is DownloadSecurity.UrlValidationResult.Invalid -> {
                routedNotice = extracted.reason
                val targetEngine = DownloadEnginePolicy.resolveInitialEngine(choice)
                DownloadDiagnosticsLogger.logError(
                    engine = targetEngine,
                    url = rawText,
                    reason = DownloadErrorReason.LINK_NOT_SUPPORTED,
                    rawError = extracted.reason,
                    context = context
                )
            }
            is DownloadSecurity.UrlValidationResult.Valid -> {
                val safeUrl = extracted.url.toString()
                routedNotice = null
                val targetEngine = DownloadEnginePolicy.resolveInitialEngine(choice = choice, directCard = null)
                val allowFallback = DownloadEnginePolicy.allowsAutoFallback(choice = choice, directCard = null)
                when (targetEngine) {
                    DownloadEngine.BUILT_IN -> {
                        startBuiltInDownload(
                            rawText = safeUrl,
                            allowAutoFallback = allowFallback,
                            modeLabel = if (allowFallback) "auto-$sourceMode" else "built-in-$sourceMode"
                        )
                    }
                    DownloadEngine.WEBSITE -> {
                        routeToWebsiteOrCopy(safeUrl)
                    }
                }
            }
        }
    }

    fun launchWithSpecificEngine(url: String, engine: DownloadEngine) {
        when (engine) {
            DownloadEngine.BUILT_IN -> startBuiltInDownload(
                rawText = url,
                allowAutoFallback = false,
                modeLabel = "built-in-retry"
            )
            DownloadEngine.WEBSITE -> routeToWebsiteOrCopy(url)
        }
    }

    LaunchedEffect(sharedLinkText) {
        val incoming = sharedLinkText ?: return@LaunchedEffect
        onConsumeSharedLink()
        routeLinkByChoice(
            rawText = incoming,
            choice = downloadEngineChoice,
            sourceMode = "share"
        )
    }

    LaunchedEffect(pendingAutoFallback) {
        val event = pendingAutoFallback ?: return@LaunchedEffect
        downloadManager.consumeAutoWebsiteFallback()
        autoFallbackBannerVisible = true
        routeToWebsiteOrCopy(event.url)
    }

    fun enqueueCapturedUrl(
        targetUrl: String,
        ua: String,
        disp: String?,
        mime: String?,
        referer: String?,
        source: String,
        contentLength: Long = -1L,
        isExplicitDownload: Boolean = true
    ) {
        if (capturedForSession) return
        val domain = AppDiagnosticsLog.safeDomain(targetUrl)
        AppDiagnosticsLog.log(
            DiagCategory.DOWNLOAD,
            "capture source=$source domain=$domain mime=${mime.orEmpty()} len=$contentLength"
        )
        if (!DownloadSecurity.isSafeHttpUrl(targetUrl)) {
            AppDiagnosticsLog.log(
                DiagCategory.DOWNLOAD,
                "blocked capture domain=$domain reason=unsafe-scheme"
            )
            if (isExplicitDownload) {
                stage = ExtractionStage.IDLE
                stageError = "Blocked unsafe download URL."
                buttonState = DownloadButtonState.ERROR
                recordWebsiteError("Blocked unsafe download URL.")
            }
            return
        }
        if (isExplicitDownload) {
            capturedForSession = true
            siteCompletedAtMs = null
            stage = ExtractionStage.DOWNLOADING
            stageDetail = "Downloading MP3"
            buttonState = DownloadButtonState.LOADING
            showVerificationView = false
        }
        downloadManager.enqueueHttpDownload(
            url = targetUrl,
            userAgent = ua,
            contentDisposition = disp,
            mimeType = mime,
            refererUrl = referer?.takeIf { DownloadSecurity.isSafeHttpUrl(it) },
            preferredTitle = extractedSongTitle,
            youtubeVideoId = activeYoutubeId,
            isExplicitDownload = isExplicitDownload,
            allowInPageFallback = isExplicitDownload && isWebViewMounted,
            originalSourceUrl = activeConversionUrl ?: linkInput.trim().ifBlank { null }
        )
    }

    // Safe polling via evaluateJavascript callback (kept active through CAPTURING until stream is actually captured)
    LaunchedEffect(isWebViewMounted, stage, capturedForSession, showVerificationView, activeMirrorIndex) {
        while (isWebViewMounted &&
            (stage == ExtractionStage.CONNECTING ||
                stage == ExtractionStage.ANALYZING ||
                stage == ExtractionStage.CONVERTING ||
                stage == ExtractionStage.CAPTURING ||
                (stage == ExtractionStage.DOWNLOADING && !capturedForSession) ||
                showVerificationView)
        ) {
            delay(350L)
            val wv = headlessWebView ?: continue
            wv.evaluateJavascript(POLL_PORTAL_STATE_JS) { raw ->
                if (raw.isNullOrBlank() || raw == "null") return@evaluateJavascript
                val jsonText = runCatching {
                    JSONObject("{\"v\":$raw}").optString("v", "")
                }.getOrDefault("")
                if (jsonText.isBlank()) return@evaluateJavascript
                val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: return@evaluateJavascript

                val reportedStage = obj.optString("stage")
                if (reportedStage.isNotBlank() && !capturedForSession) {
                    stage = when (reportedStage) {
                        "ANALYZING" -> ExtractionStage.ANALYZING
                        "CONVERTING" -> ExtractionStage.CONVERTING
                        "CAPTURING" -> ExtractionStage.CAPTURING
                        "DOWNLOADING" -> ExtractionStage.CAPTURING
                        else -> stage
                    }
                }
                if (obj.optBoolean("siteCompleted", false) && siteCompletedAtMs == null && !capturedForSession) {
                    siteCompletedAtMs = android.os.SystemClock.elapsedRealtime()
                    AppDiagnosticsLog.log(DiagCategory.DOWNLOAD, "converter reported completed; awaiting capture")
                }
                val detail = obj.optString("detail").trim()
                if (detail.isNotBlank() && !capturedForSession) {
                    stageDetail = detail.replaceFirstChar { it.uppercase() }
                }
                val title = obj.optString("title").trim()
                if (title.isNotBlank()) {
                    extractedSongTitle = title
                }
                val errText = obj.optString("error").trim()
                if (errText.isNotBlank()) {
                    val pendingUrl = activeConversionUrl
                    val nextMirror = activeMirrorIndex + 1
                    if (nextMirror < PORTAL_ENDPOINTS.size &&
                        pendingUrl != null &&
                        !capturedForSession &&
                        !showVerificationView
                    ) {
                        activeMirrorIndex = nextMirror
                        automationInjectedForMirror = -1
                        siteCompletedAtMs = null
                        stage = ExtractionStage.CONNECTING
                        stageDetail = "Switching mirror (${nextMirror + 1}/${PORTAL_ENDPOINTS.size})"
                        stageError = null
                        wv.stopLoading()
                        wv.loadUrl(PORTAL_ENDPOINTS[nextMirror])
                    } else {
                        stage = ExtractionStage.IDLE
                        stageDetail = null
                        siteCompletedAtMs = null
                        stageError = errText
                        buttonState = DownloadButtonState.ERROR
                        recordWebsiteError(errText)
                    }
                }
                val directUrl = obj.optString("directUrl").trim()
                if (directUrl.isNotBlank()) {
                    enqueueCapturedUrl(
                        targetUrl = directUrl,
                        ua = wv.settings.userAgentString,
                        disp = null,
                        mime = null,
                        referer = wv.url,
                        source = "script-direct"
                    )
                }
                val blobUrl = obj.optString("blobUrl").trim()
                if (blobUrl.startsWith("blob:", ignoreCase = true) && !capturedForSession) {
                    AppDiagnosticsLog.log(
                        DiagCategory.DOWNLOAD,
                        "capture source=script-blob domain=${AppDiagnosticsLog.safeDomain(blobUrl)} mime=${obj.optString("blobMime")}"
                    )
                    capturedForSession = true
                    siteCompletedAtMs = null
                    stage = ExtractionStage.DOWNLOADING
                    stageDetail = "Downloading MP3"
                    buttonState = DownloadButtonState.LOADING
                    showVerificationView = false
                    pendingBlobDownload = PendingBlobDownload(
                        blobUrl = blobUrl,
                        suggestedName = obj.optString("blobFileName").trim().ifBlank { null },
                        mimeType = obj.optString("blobMime").trim().ifBlank { null }
                    )
                }
                val possibleUrl = obj.optString("possibleUrl").trim()
                if (possibleUrl.isNotBlank() && !capturedForSession && DownloadSecurity.isSafeHttpUrl(possibleUrl)) {
                    val lower = possibleUrl.lowercase()
                    val host = runCatching { android.net.Uri.parse(possibleUrl).host?.lowercase().orEmpty() }.getOrDefault("")
                    val directAudio = isDirectAudioUrl(lower)
                    if (BLOCKED_AD_HOSTS.none { host == it || host.endsWith(".$it") } &&
                        (directAudio || lower.contains("download") || lower.contains("get.php") || lower.contains("token=") || lower.contains("audio"))
                    ) {
                        enqueueCapturedUrl(
                            targetUrl = possibleUrl,
                            ua = wv.settings.userAgentString,
                            disp = null,
                            mime = null,
                            referer = wv.url,
                            source = "script-open",
                            isExplicitDownload = true
                        )
                    }
                }
            }
        }
    }

    // Compute live determinate progress percentage for the morphing Download button
    val activeTaskProgress = downloadTasks.firstOrNull()?.takeIf { it.status == DownloadStatus.DOWNLOADING }?.progressPercent
    val targetPercent = when (stage) {
        ExtractionStage.CONNECTING -> 15
        ExtractionStage.ANALYZING -> 30
        ExtractionStage.CONVERTING -> 48
        ExtractionStage.CAPTURING -> 60
        ExtractionStage.DOWNLOADING -> {
            val taskPct = activeTaskProgress ?: 0
            (62 + (taskPct * 0.32f).toInt()).coerceIn(62, 94)
        }
        ExtractionStage.VERIFYING -> 96
        ExtractionStage.SAVING -> 99
        else -> 0
    }
    val smoothProgress by animateFloatAsState(
        targetValue = (targetPercent / 100f).coerceIn(0f, 1f),
        animationSpec = MotionTokens.standardTween(MotionTokens.Base),
        label = "dl_btn_progress"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // Headless WebView (lazy-mounted only while extracting or in Portal View)
        if (isWebViewMounted) {
            Box(
                modifier = Modifier.let { mod ->
                    if (showVerificationView) {
                        mod
                            .fillMaxSize()
                            .padding(
                                top = 64.dp,
                                start = 16.dp,
                                end = 16.dp,
                                bottom = if (hasMiniPlayer) 132.dp else 56.dp
                            )
                            .clip(RoundedCornerShape(PulseRadius.Card))
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                    } else {
                        mod.size(1.dp)
                    }
                }
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                // JS is required solely for converter portal DOM rendering; no native JS object is exposed.
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                setSupportMultipleWindows(false)
                                javaScriptCanOpenWindowsAutomatically = false
                                mediaPlaybackRequiresUserGesture = true
                                loadsImagesAutomatically = showVerificationView
                                blockNetworkImage = !showVerificationView
                                // Allowed ONLY on this dedicated converter WebView so HTTPS converter pages
                                // can fetch/download audio from HTTP converter CDN subresources.
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                allowFileAccess = false
                                allowContentAccess = false
                                allowFileAccessFromFileURLs = false
                                allowUniversalAccessFromFileURLs = false
                                setGeolocationEnabled(false)
                                val cleanUa = userAgentString
                                    .orEmpty()
                                    .replace("; wv)", ")")
                                    .replace(Regex("""Version/\d+\.\d+\s+"""), "")
                                if (cleanUa.isNotBlank()) userAgentString = cleanUa
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    // Disabled ONLY on this dedicated converter WebView because Safe Browsing
                                    // stalls converter portals after submit; all other WebView restrictions remain active.
                                    safeBrowsingEnabled = false
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onJsAlert(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: JsResult?
                                ): Boolean {
                                    result?.cancel()
                                    return true
                                }

                                override fun onJsConfirm(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    result: JsResult?
                                ): Boolean {
                                    result?.cancel()
                                    return true
                                }

                                override fun onJsPrompt(
                                    view: WebView?,
                                    url: String?,
                                    message: String?,
                                    defaultValue: String?,
                                    result: JsPromptResult?
                                ): Boolean {
                                    result?.cancel()
                                    return true
                                }
                            }

                            setDownloadListener { dlUrl, ua, disp, mime, contentLen ->
                                if (dlUrl.startsWith("blob:", ignoreCase = true)) {
                                    AppDiagnosticsLog.log(
                                        DiagCategory.DOWNLOAD,
                                        "DownloadListener blob domain=${AppDiagnosticsLog.safeDomain(dlUrl)} mime=${mime.orEmpty()} len=$contentLen"
                                    )
                                    if (!capturedForSession) {
                                        capturedForSession = true
                                        siteCompletedAtMs = null
                                        stage = ExtractionStage.DOWNLOADING
                                        stageDetail = "Downloading MP3"
                                        buttonState = DownloadButtonState.LOADING
                                        showVerificationView = false
                                        pendingBlobDownload = PendingBlobDownload(
                                            blobUrl = dlUrl,
                                            suggestedName = disp?.let { URLUtil.guessFileName(dlUrl, it, mime) },
                                            mimeType = mime
                                        )
                                    }
                                } else {
                                    enqueueCapturedUrl(
                                        targetUrl = dlUrl,
                                        ua = ua,
                                        disp = disp,
                                        mime = mime,
                                        referer = this.url,
                                        source = "DownloadListener",
                                        contentLength = contentLen
                                    )
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val reqUrl = request?.url?.toString()
                                    val isMainFrame = request?.isForMainFrame == true
                                    if (!DownloadSecurity.isAllowedWebViewSubresourceUrl(reqUrl, isMainFrame)) {
                                        AppDiagnosticsLog.log(
                                            DiagCategory.DOWNLOAD,
                                            "blocked request domain=${AppDiagnosticsLog.safeDomain(reqUrl)} reason=${if (isMainFrame) "main-frame-scheme" else "subresource-scheme"}"
                                        )
                                        return WebResourceResponse(
                                            "text/plain",
                                            "utf-8",
                                            403,
                                            "Forbidden",
                                            emptyMap(),
                                            ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                    val host = request?.url?.host?.lowercase().orEmpty()
                                    if (BLOCKED_AD_HOSTS.any { host == it || host.endsWith(".$it") }) {
                                        AppDiagnosticsLog.log(
                                            DiagCategory.DOWNLOAD,
                                            "blocked request domain=$host reason=ad-host"
                                        )
                                        return WebResourceResponse(
                                            "text/plain",
                                            "utf-8",
                                            204,
                                            "No Content",
                                            emptyMap(),
                                            ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                    return super.shouldInterceptRequest(view, request)
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val target = request?.url?.toString() ?: return true
                                    if (!DownloadSecurity.isSafeHttpUrl(target)) {
                                        AppDiagnosticsLog.log(
                                            DiagCategory.DOWNLOAD,
                                            "blocked nav domain=${AppDiagnosticsLog.safeDomain(target)} reason=unsafe-scheme"
                                        )
                                        return true
                                    }
                                    val lower = target.lowercase()
                                    val host = request.url.host?.lowercase().orEmpty()
                                    if (BLOCKED_AD_HOSTS.any { host == it || host.endsWith(".$it") }) {
                                        AppDiagnosticsLog.log(
                                            DiagCategory.DOWNLOAD,
                                            "blocked nav domain=$host reason=ad-host"
                                        )
                                        return true
                                    }
                                    if (isDirectAudioUrl(lower)) {
                                        enqueueCapturedUrl(
                                            targetUrl = target,
                                            ua = settings.userAgentString,
                                            disp = null,
                                            mime = null,
                                            referer = view?.url,
                                            source = "nav-direct-audio"
                                        )
                                        return true
                                    }
                                    AppDiagnosticsLog.log(
                                        DiagCategory.DOWNLOAD,
                                        "nav domain=$host"
                                    )
                                    return false
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: SslErrorHandler?,
                                    error: SslError?
                                ) {
                                    // Always reject invalid TLS certificates
                                    handler?.cancel()
                                    val failedHost = runCatching { android.net.Uri.parse(error?.url.orEmpty()).host?.lowercase() }.getOrNull()
                                    AppDiagnosticsLog.log(
                                        DiagCategory.DOWNLOAD,
                                        "blocked ssl domain=${failedHost ?: "unknown"} reason=ssl-error-${error?.primaryError}"
                                    )
                                    val activeHost = runCatching { android.net.Uri.parse(view?.url.orEmpty()).host?.lowercase() }.getOrNull()
                                    val expectedPortalHost = runCatching {
                                        android.net.Uri.parse(PORTAL_ENDPOINTS.getOrElse(activeMirrorIndex) { PORTAL_ENDPOINT }).host?.lowercase()
                                    }.getOrNull()
                                    val isMainFrameError = !failedHost.isNullOrBlank() &&
                                        (failedHost == activeHost || failedHost == expectedPortalHost)
                                    if (isMainFrameError) {
                                        val nextMirror = activeMirrorIndex + 1
                                        if (nextMirror < PORTAL_ENDPOINTS.size &&
                                            activeConversionUrl != null &&
                                            !capturedForSession &&
                                            !showVerificationView
                                        ) {
                                            activeMirrorIndex = nextMirror
                                            automationInjectedForMirror = -1
                                            siteCompletedAtMs = null
                                            stage = ExtractionStage.CONNECTING
                                            stageDetail = "Switching mirror (${nextMirror + 1}/${PORTAL_ENDPOINTS.size})"
                                            stageError = null
                                            view?.stopLoading()
                                            view?.loadUrl(PORTAL_ENDPOINTS[nextMirror])
                                        } else {
                                            stage = ExtractionStage.IDLE
                                            stageDetail = null
                                            val rawErr = "Blocked insecure TLS connection."
                                            stageError = rawErr
                                            buttonState = DownloadButtonState.ERROR
                                            recordWebsiteError(rawErr)
                                        }
                                    }
                                }

                                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                    AppDiagnosticsLog.log(
                                        DiagCategory.DOWNLOAD,
                                        "page finished domain=${AppDiagnosticsLog.safeDomain(loadedUrl)}"
                                    )
                                    view?.evaluateJavascript(BLOB_AND_OPEN_HOOK_JS, null)
                                    val pendingLink = activeConversionUrl
                                    if (view != null &&
                                        pendingLink != null &&
                                        !showVerificationView &&
                                        stage == ExtractionStage.CONNECTING &&
                                        loadedUrl?.startsWith("http") == true &&
                                        automationInjectedForMirror != activeMirrorIndex
                                    ) {
                                        automationInjectedForMirror = activeMirrorIndex
                                        triggerAutomationScript(view, pendingLink)
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    val desc = error?.description?.toString().orEmpty()
                                    if (request?.isForMainFrame == true && !desc.contains("ERR_ABORTED", ignoreCase = true)) {
                                        val nextMirror = activeMirrorIndex + 1
                                        if (nextMirror < PORTAL_ENDPOINTS.size &&
                                            activeConversionUrl != null &&
                                            !capturedForSession &&
                                            !showVerificationView
                                        ) {
                                            activeMirrorIndex = nextMirror
                                            automationInjectedForMirror = -1
                                            stage = ExtractionStage.CONNECTING
                                            stageDetail = "Retrying mirror ${nextMirror + 1}/${PORTAL_ENDPOINTS.size}"
                                            stageError = null
                                            view?.stopLoading()
                                            view?.loadUrl(PORTAL_ENDPOINTS[nextMirror])
                                        } else {
                                            stage = ExtractionStage.IDLE
                                            stageDetail = null
                                            val rawErr = "Could not reach converter (${desc.ifBlank { "network error" }})."
                                            stageError = rawErr
                                            buttonState = DownloadButtonState.ERROR
                                            recordWebsiteError(rawErr)
                                        }
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    view?.let { deadView ->
                                        destroyWebViewSafely(deadView, removeFromParent = true, rendererAlreadyGone = true)
                                    }
                                    if (headlessWebView === view) headlessWebView = null
                                    isWebViewMounted = false
                                    if (stage != ExtractionStage.IDLE) {
                                        stage = ExtractionStage.IDLE
                                        stageDetail = null
                                        val rawErr = "Converter reset cleanly. Tap Download MP3 to retry."
                                        stageError = rawErr
                                        buttonState = DownloadButtonState.ERROR
                                        recordWebsiteError(rawErr)
                                    }
                                    return true
                                }
                            }

                            headlessWebView = this
                            loadUrl(PORTAL_ENDPOINT)
                        }
                    },
                    update = { wv ->
                        if (wv.settings.loadsImagesAutomatically != showVerificationView) {
                            wv.settings.loadsImagesAutomatically = showVerificationView
                        }
                        val blockImages = !showVerificationView
                        if (wv.settings.blockNetworkImage != blockImages) {
                            wv.settings.blockNetworkImage = blockImages
                        }
                    },
                    onRelease = { wv ->
                        if (headlessWebView === wv) headlessWebView = null
                        destroyWebViewSafely(wv, removeFromParent = true, rendererAlreadyGone = false)
                    }
                )
            }
        }

        // Foreground Calm Native UI
        Box(
            modifier = if (showVerificationView) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .background(tokens.canvas)
                    .pointerInput(Unit) {}
            }
        ) {
            if (!showVerificationView && tokens.isDark) {
                PulseSignatureGlowBackdrop()
            }
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .pressScale()
                            .testTag("portal_back_btn")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (tokens.isDark) tokens.glass else tokens.surfaceRaised)
                                .border(1.dp, if (tokens.isDark) tokens.glassBorder else tokens.outline, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = tokens.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Download songs",
                            style = PulseType.title,
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "One-click MP3 and cover art capture",
                            style = PulseType.caption,
                            color = tokens.textSecondary,
                            maxLines = 1
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    PulseBadgeChip(
                        text = "In-App Only",
                        leadingIcon = Icons.Rounded.Security,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }

            if (showVerificationView) {
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .padding(bottom = if (hasMiniPlayer) 88.dp else 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            val next = (activeMirrorIndex + 1) % PORTAL_ENDPOINTS.size
                            activeMirrorIndex = next
                            headlessWebView?.let { wv ->
                                wv.stopLoading()
                                wv.loadUrl(PORTAL_ENDPOINTS[next])
                            }
                        }
                    ) {
                        Text("Switch mirror (${activeMirrorIndex + 1}/${PORTAL_ENDPOINTS.size})", color = tokens.accent)
                    }
                    TextButton(onClick = { showVerificationView = false }) {
                        Text("Back to studio", color = tokens.textPrimary)
                    }
                }
            }

            if (!showVerificationView) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = PulseSpace.Screen,
                        end = PulseSpace.Screen,
                        top = 8.dp,
                        bottom = if (hasMiniPlayer) 88.dp else 20.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Single unified "Download songs" card
                    item(key = "download_songs_card") {
                        val fieldBorderColor by animateColorAsState(
                            targetValue = if (isUrlFocused) tokens.accent else tokens.outline,
                            animationSpec = MotionTokens.standardTween(MotionTokens.Fast),
                            label = "url_field_border"
                        )
                        val hasValidHttpLink = remember(linkInput) {
                            BuiltInDownloadEngine.extractFirstHttpUrl(linkInput) is DownloadSecurity.UrlValidationResult.Valid
                        }
                        val isDownloadButtonEnabled = hasValidHttpLink && buttonState != DownloadButtonState.LOADING

                        val resolvedYtDlpVersion = remember(engineState) {
                            BuiltInDownloadEngine.currentYtDlpVersion(context)
                                .takeIf { it != "unknown" }
                                ?: (engineState as? EngineInitState.Ready)?.ytDlpVersion
                                ?: "unknown"
                        }

                        fun submitCurrentLink() {
                            if (!isDownloadButtonEnabled) return
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            routeLinkByChoice(
                                rawText = linkInput,
                                choice = downloadEngineChoice,
                                sourceMode = "manual"
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = sec0.value
                                    translationY = (1f - sec0.value) * 12.dp.toPx()
                                }
                                .clip(RoundedCornerShape(PulseRadius.Card))
                                .background(tokens.surface)
                                .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                                .padding(16.dp)
                                .testTag("download_songs_card"),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // 1. Single link field with trailing paste icon button inside (48dp touch target)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(PulseRadius.Field))
                                    .background(tokens.surfaceRaised)
                                    .border(1.5.dp, fieldBorderColor, RoundedCornerShape(PulseRadius.Field))
                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Link,
                                    contentDescription = null,
                                    tint = if (isUrlFocused) tokens.accent else tokens.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (linkInput.isEmpty()) {
                                        Text(
                                            text = "Paste a YouTube or audio link",
                                            style = PulseType.body,
                                            color = tokens.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = linkInput,
                                        onValueChange = {
                                            linkInput = it
                                            stageError = null
                                            routedNotice = null
                                        },
                                        textStyle = PulseType.body.copy(color = tokens.textPrimary),
                                        cursorBrush = SolidColor(tokens.accent),
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = { submitCurrentLink() }),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .onFocusChanged { isUrlFocused = it.isFocused }
                                            .onPreviewKeyEvent { keyEvent ->
                                                if (keyEvent.type == KeyEventType.KeyDown &&
                                                    (keyEvent.key == Key.Paste ||
                                                        (keyEvent.key == Key.V && (keyEvent.isCtrlPressed || keyEvent.isMetaPressed)))
                                                ) {
                                                    val clip = readClipboardText()
                                                    if (clip.isNotBlank()) {
                                                        linkInput = clip
                                                        stageError = null
                                                        routedNotice = null
                                                        pastedFeedback = true
                                                        true
                                                    } else false
                                                } else false
                                            }
                                            .testTag("download_link_input")
                                    )
                                }
                                if (linkInput.isNotEmpty()) {
                                    IconButton(
                                        onClick = {
                                            linkInput = ""
                                            stageError = null
                                            routedNotice = null
                                        },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("clear_link_icon_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear link",
                                            tint = tokens.textSecondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val clipText = readClipboardText()
                                        if (clipText.isNotBlank()) {
                                            linkInput = clipText
                                            stageError = null
                                            routedNotice = null
                                            pastedFeedback = true
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else {
                                            routedNotice = "Clipboard is empty. Copy a link first."
                                        }
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("paste_link_icon_btn")
                                ) {
                                    AnimatedContent(
                                        targetState = pastedFeedback,
                                        transitionSpec = {
                                            fadeIn(MotionTokens.standardTween(MotionTokens.Fast)) togetherWith
                                                fadeOut(MotionTokens.exitTween(MotionTokens.Fast))
                                        },
                                        label = "paste_check_morph"
                                    ) { pasted ->
                                        Icon(
                                            imageVector = if (pasted) Icons.Rounded.Check else Icons.Rounded.ContentPaste,
                                            contentDescription = "Paste link",
                                            tint = if (pasted) tokens.accentAlt else tokens.textSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }

                            // 2. "Built-in | Website | Auto" segmented control
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(PulseRadius.Button))
                                    .background(tokens.surfaceRaised)
                                    .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Button))
                                    .padding(4.dp)
                                    .testTag("download_engine_segmented"),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                DownloadEngineChoice.entries.forEach { option ->
                                    val selected = downloadEngineChoice == option
                                    val tag = when (option) {
                                        DownloadEngineChoice.BUILT_IN -> "engine_choice_built_in"
                                        DownloadEngineChoice.WEBSITE -> "engine_choice_website"
                                        DownloadEngineChoice.AUTO -> "engine_choice_auto"
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(PulseRadius.Field))
                                            .background(if (selected) tokens.accent else tokens.surfaceRaised)
                                            .clickable {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onSelectDownloadEngineChoice(option)
                                            }
                                            .testTag(tag),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = option.label,
                                            style = PulseType.label,
                                            color = if (selected) tokens.onAccent else tokens.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // 3. One status line under the segmented control
                            when (downloadEngineChoice) {
                                DownloadEngineChoice.BUILT_IN -> {
                                    when (val st = engineState) {
                                        is EngineInitState.Ready -> {
                                            Text(
                                                text = buildAnnotatedString {
                                                    withStyle(SpanStyle(color = tokens.accentAlt)) {
                                                        append("● ")
                                                    }
                                                    withStyle(SpanStyle(color = tokens.textSecondary)) {
                                                        append("Ready · yt-dlp $resolvedYtDlpVersion")
                                                    }
                                                },
                                                style = PulseType.caption,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.testTag("download_engine_status_line")
                                            )
                                        }
                                        is EngineInitState.Initializing -> {
                                            Text(
                                                text = "Starting built-in engine…",
                                                style = PulseType.caption,
                                                color = tokens.textSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.testTag("download_engine_status_line")
                                            )
                                        }
                                        is EngineInitState.Failed -> {
                                            Text(
                                                text = st.reason,
                                                style = PulseType.caption,
                                                color = tokens.danger,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.testTag("download_engine_status_line")
                                            )
                                        }
                                    }
                                }
                                DownloadEngineChoice.WEBSITE -> {
                                    Text(
                                        text = "Uses the converter website",
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("download_engine_status_line")
                                    )
                                }
                                DownloadEngineChoice.AUTO -> {
                                    Text(
                                        text = "Built-in first, website only if it fails",
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("download_engine_status_line")
                                    )
                                }
                            }

                            // 4. One full-width "Download MP3" button (disabled until field holds an http(s) link)
                            val btnBg by animateColorAsState(
                                targetValue = when (buttonState) {
                                    DownloadButtonState.IDLE -> if (hasValidHttpLink) tokens.accent else tokens.surfaceRaised
                                    DownloadButtonState.LOADING -> tokens.surfaceRaised
                                    DownloadButtonState.SUCCESS -> tokens.accentAlt
                                    DownloadButtonState.ERROR -> tokens.danger
                                },
                                animationSpec = MotionTokens.standardTween(MotionTokens.Base),
                                label = "dl_btn_bg"
                            )
                            val btnBorderModifier = if (buttonState == DownloadButtonState.IDLE && !hasValidHttpLink) {
                                Modifier.border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Button))
                            } else {
                                Modifier
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .graphicsLayer { translationX = errorShakeX.value.dp.toPx() }
                                    .pressScale(enabled = isDownloadButtonEnabled)
                                    .clip(RoundedCornerShape(PulseRadius.Button))
                                    .background(btnBg)
                                    .then(btnBorderModifier)
                                    .clickable(enabled = isDownloadButtonEnabled) {
                                        submitCurrentLink()
                                    }
                                    .testTag("download_mp3_btn"),
                                contentAlignment = Alignment.Center
                            ) {
                                // Determinate left-to-right progress fill during Website loading
                                if (buttonState == DownloadButtonState.LOADING) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .fillMaxHeight()
                                            .fillMaxWidth(smoothProgress.coerceAtLeast(0.06f))
                                            .background(tokens.accent)
                                    )
                                }

                                AnimatedContent(
                                    targetState = buttonState,
                                    transitionSpec = {
                                        fadeIn(MotionTokens.standardTween(MotionTokens.Fast)) togetherWith
                                            fadeOut(MotionTokens.exitTween(MotionTokens.Fast))
                                    },
                                    label = "dl_btn_content"
                                ) { state ->
                                    when (state) {
                                        DownloadButtonState.IDLE -> {
                                            val idleTint = if (hasValidHttpLink) tokens.onAccent else tokens.textSecondary
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    Icons.Rounded.CloudDownload,
                                                    contentDescription = null,
                                                    tint = idleTint,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "Download MP3",
                                                    style = PulseType.bodyStrong,
                                                    color = idleTint
                                                )
                                            }
                                        }
                                        DownloadButtonState.LOADING -> {
                                            Text(
                                                text = "${targetPercent}%",
                                                style = TabularTimeStyle,
                                                color = if (smoothProgress >= 0.48f) tokens.onAccent else tokens.textPrimary
                                            )
                                        }
                                        DownloadButtonState.SUCCESS -> {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                AnimatedCheckmarkGlyph(
                                                    progress = checkDrawProgress.value,
                                                    color = tokens.onAccent,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Downloaded",
                                                    style = PulseType.bodyStrong,
                                                    color = tokens.onAccent
                                                )
                                            }
                                        }
                                        DownloadButtonState.ERROR -> {
                                            Text(
                                                text = "Try again",
                                                style = PulseType.bodyStrong,
                                                color = tokens.onAccent
                                            )
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = routedNotice != null) {
                                Text(
                                    text = routedNotice.orEmpty(),
                                    style = PulseType.caption,
                                    color = tokens.danger,
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .testTag("routed_notice_text")
                                )
                            }

                            AnimatedVisibility(visible = autoFallbackBannerVisible) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(PulseRadius.Field))
                                        .background(tokens.surfaceRaised)
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("auto_fallback_banner"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapHoriz,
                                        contentDescription = null,
                                        tint = tokens.accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Built-in failed: using website",
                                        style = PulseType.caption,
                                        color = tokens.textPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = { autoFallbackBannerVisible = false },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Dismiss banner",
                                            tint = tokens.textSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(visible = buttonState == DownloadButtonState.LOADING) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val liveText = buildString {
                                        append(stageDetail ?: stage.label)
                                        extractedSongTitle?.let { append(" • $it") }
                                    }
                                    Text(
                                        text = liveText,
                                        style = PulseType.caption,
                                        color = tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (stage != ExtractionStage.DOWNLOADING) {
                                        TextButton(
                                            onClick = {
                                                isWebViewMounted = true
                                                showVerificationView = true
                                            }
                                        ) {
                                            Text("Portal view", style = PulseType.label, color = tokens.accent)
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(visible = stageError != null) {
                                Column {
                                    Text(
                                        text = stageError.orEmpty(),
                                        style = PulseType.caption,
                                        color = tokens.danger,
                                        modifier = Modifier
                                            .clickable { startMp3Download() }
                                            .testTag("portal_stage_error_retry")
                                    )
                                    TextButton(
                                        onClick = {
                                            isWebViewMounted = true
                                            showVerificationView = true
                                            headlessWebView?.let { wv ->
                                                if (wv.url.isNullOrBlank()) wv.loadUrl(PORTAL_ENDPOINT)
                                            }
                                        },
                                        modifier = Modifier.testTag("portal_open_fallback_btn")
                                    ) {
                                        Text("Open portal view", style = PulseType.label, color = tokens.accent)
                                    }
                                }
                            }
                        }
                    }

                    // Section 1: Offline Downloads Header with rolling count
                    item(key = "downloads_section_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    alpha = sec1.value
                                    translationY = (1f - sec1.value) * 12.dp.toPx()
                                },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Offline downloads",
                                    style = PulseType.heading,
                                    color = tokens.textPrimary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                AnimatedContent(
                                    targetState = downloadTasks.size,
                                    transitionSpec = {
                                        (slideInVertically(MotionTokens.standardTween(MotionTokens.Fast)) { -it } +
                                            fadeIn(MotionTokens.standardTween(MotionTokens.Fast))) togetherWith
                                            (slideOutVertically(MotionTokens.exitTween(MotionTokens.Fast)) { it } +
                                                fadeOut(MotionTokens.exitTween(MotionTokens.Fast)))
                                    },
                                    label = "dl_count_roll"
                                ) { count ->
                                    Text(
                                        text = "($count)",
                                        style = TabularTimeStyle,
                                        color = tokens.textSecondary
                                    )
                                }
                            }
                            PulseSmallInfoLine(
                                text = "Saved to Music/Encorde",
                                icon = Icons.Rounded.Folder
                            )
                        }
                    }

                    // Section 2: Download items or calm empty card
                    if (downloadTasks.isEmpty()) {
                        item(key = "empty_downloads_hint") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        alpha = sec2.value
                                        translationY = (1f - sec2.value) * 12.dp.toPx()
                                    }
                                    .clip(RoundedCornerShape(PulseRadius.Card))
                                    .background(tokens.surface)
                                    .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(PulseRadius.MiniPlayerArt))
                                        .background(tokens.surfaceRaised),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Audiotrack,
                                        contentDescription = null,
                                        tint = tokens.accent
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = "Downloaded MP3s and cover art appear here and sync straight into your library.",
                                    style = PulseType.body,
                                    color = tokens.textSecondary
                                )
                            }
                        }
                    } else {
                        items(downloadTasks, key = { it.id }) { task ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(placementSpec = MotionTokens.springSpec())
                                    .clip(RoundedCornerShape(PulseRadius.Card))
                                    .background(tokens.surface)
                                    .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Card))
                            ) {
                                DownloadTaskRow(
                                    task = task,
                                    onPlay = { uri, name -> onPlayDownloadedUri(uri, name) },
                                    onCancel = { id -> EngineDownloadService.cancelDownload(context, id) },
                                    onRetry = { failedTask ->
                                        val url = failedTask.sourceUrl
                                        if (!url.isNullOrBlank()) {
                                            launchWithSpecificEngine(url, failedTask.downloadEngine)
                                        }
                                    },
                                    onTryOtherEngine = { failedTask ->
                                        val url = failedTask.sourceUrl
                                        if (!url.isNullOrBlank()) {
                                            launchWithSpecificEngine(url, failedTask.downloadEngine.other())
                                        }
                                    },
                                    onCopyError = { failedTask ->
                                        val reasonEnum = DownloadErrorReason.entries.firstOrNull {
                                            it.label == failedTask.errorReason
                                        } ?: if (failedTask.downloadEngine == DownloadEngine.BUILT_IN) {
                                            DownloadErrorClassifier.classifyBuiltInError(
                                                failedTask.rawErrorDetails ?: failedTask.errorMessage
                                            )
                                        } else {
                                            DownloadErrorClassifier.classifyWebsiteError(
                                                failedTask.rawErrorDetails ?: failedTask.errorMessage
                                            )
                                        }
                                        val report = DownloadEnginePolicy.buildCopyErrorReport(
                                            engine = failedTask.downloadEngine,
                                            reason = reasonEnum,
                                            rawError = failedTask.rawErrorDetails ?: failedTask.errorMessage,
                                            url = failedTask.sourceUrl,
                                            context = context
                                        )
                                        copyToSystemClipboard("Encorde download error", report)
                                    }
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun AnimatedCheckmarkGlyph(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val p1 = Offset(w * 0.18f, h * 0.52f)
        val p2 = Offset(w * 0.42f, h * 0.76f)
        val p3 = Offset(w * 0.84f, h * 0.26f)
        val stroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val t = progress.coerceIn(0f, 1f)
        val seg1 = (t / 0.42f).coerceIn(0f, 1f)
        if (seg1 > 0f) {
            val mid = Offset(p1.x + (p2.x - p1.x) * seg1, p1.y + (p2.y - p1.y) * seg1)
            drawLine(color = color, start = p1, end = mid, strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        val seg2 = ((t - 0.42f) / 0.58f).coerceIn(0f, 1f)
        if (seg2 > 0f) {
            val end = Offset(p2.x + (p3.x - p2.x) * seg2, p2.y + (p3.y - p2.y) * seg2)
            drawLine(color = color, start = p2, end = end, strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadTaskRow(
    task: DownloadTask,
    onPlay: (savedUri: String, fileName: String) -> Unit,
    onCancel: (taskId: String) -> Unit = {},
    onRetry: (DownloadTask) -> Unit = {},
    onTryOtherEngine: (DownloadTask) -> Unit = {},
    onCopyError: (DownloadTask) -> Unit = {}
) {
    val tokens = EncordeThemeTokens
    val safeThumb = task.thumbnailUrl?.takeIf { DownloadSecurity.isSafeHttpUrl(it) }
    var copiedFeedback by remember(task.id) { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1500L)
            copiedFeedback = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (safeThumb != null) {
                AsyncImage(
                    model = safeThumb,
                    contentDescription = task.fileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(PulseRadius.MiniPlayerArt))
                        .background(tokens.surfaceRaised)
                )
            } else {
                Icon(
                    imageVector = when (task.status) {
                        DownloadStatus.DOWNLOADING -> Icons.Rounded.Downloading
                        DownloadStatus.SAVED -> Icons.Rounded.CheckCircle
                        DownloadStatus.FAILED -> Icons.Rounded.ErrorOutline
                    },
                    contentDescription = null,
                    tint = when (task.status) {
                        DownloadStatus.DOWNLOADING -> tokens.accent
                        DownloadStatus.SAVED -> tokens.accentAlt
                        DownloadStatus.FAILED -> tokens.danger
                    }
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                when (task.status) {
                    DownloadStatus.DOWNLOADING -> {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { (task.progressPercent / 100f).coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = tokens.accent,
                            trackColor = tokens.outline
                        )
                        val detail = task.statusDetail
                        if (!detail.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = detail,
                                style = TabularTimeStyle,
                                color = tokens.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    DownloadStatus.SAVED -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Ready offline",
                                style = MaterialTheme.typography.bodySmall,
                                color = tokens.accentAlt
                            )
                            Text(
                                text = "· ${task.downloadEngine.viaLabel}",
                                style = PulseType.caption,
                                color = tokens.textSecondary,
                                modifier = Modifier.testTag("download_source_label")
                            )
                            val durationDetail = task.statusDetail
                            if (!durationDetail.isNullOrBlank()) {
                                Text(
                                    text = "· $durationDetail",
                                    style = PulseType.tabularCaption,
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("download_duration_label")
                                )
                            }
                        }
                    }
                    DownloadStatus.FAILED -> {
                        val displayReason = task.errorReason
                            ?: task.errorMessage
                            ?: DownloadErrorReason.UNKNOWN_ERROR.label
                        Text(
                            text = displayReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.danger,
                            modifier = Modifier.testTag("download_error_reason")
                        )
                        Text(
                            text = "${task.downloadEngine.displayName} failed",
                            style = PulseType.caption,
                            color = tokens.textSecondary,
                            modifier = Modifier.testTag("download_error_engine")
                        )
                    }
                }
            }
            if (task.status == DownloadStatus.DOWNLOADING && task.isBuiltInEngine) {
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = { onCancel(task.id) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("download_cancel_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Cancel download",
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (task.status == DownloadStatus.SAVED && task.savedUri != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = { onPlay(task.savedUri, task.fileName) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent
                    ),
                    shape = RoundedCornerShape(PulseRadius.Button),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .pressScale()
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Play", style = PulseType.label)
                }
            }
        }

        if (task.status == DownloadStatus.FAILED) {
            val hasSourceUrl = !task.sourceUrl.isNullOrBlank()
            Spacer(modifier = Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (hasSourceUrl) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(PulseRadius.Field))
                            .background(tokens.surfaceRaised)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Field))
                            .clickable { onRetry(task) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("download_retry_btn"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = tokens.textPrimary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Retry",
                            style = PulseType.caption,
                            color = tokens.textPrimary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(PulseRadius.Field))
                            .background(tokens.surfaceRaised)
                            .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Field))
                            .clickable { onTryOtherEngine(task) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("download_try_other_btn"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            tint = tokens.accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Try with the other engine",
                            style = PulseType.caption,
                            color = tokens.accent
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(PulseRadius.Field))
                        .background(tokens.surfaceRaised)
                        .border(1.dp, tokens.outline, RoundedCornerShape(PulseRadius.Field))
                        .clickable {
                            onCopyError(task)
                            copiedFeedback = true
                        }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("download_copy_error_btn"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (copiedFeedback) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = if (copiedFeedback) tokens.accentAlt else tokens.textSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (copiedFeedback) "Copied" else "Copy error",
                        style = PulseType.caption,
                        color = if (copiedFeedback) tokens.accentAlt else tokens.textSecondary
                    )
                }
            }
        }
    }
}

private fun destroyWebViewSafely(
    wv: WebView,
    removeFromParent: Boolean,
    rendererAlreadyGone: Boolean = false
) {
    if (wv.tag == "destroyed") return
    wv.tag = "destroyed"
    runCatching {
        wv.stopLoading()
        wv.onPause()
        wv.setDownloadListener(null)
        wv.webChromeClient = null
        wv.webViewClient = WebViewClient()
        if (removeFromParent) {
            (wv.parent as? ViewGroup)?.removeView(wv)
        }
        wv.removeAllViews()
        if (rendererAlreadyGone) {
            wv.destroy()
        } else {
            Handler(Looper.getMainLooper()).post {
                runCatching { wv.destroy() }
            }
        }
    }
}

private fun isDirectAudioUrl(lowerUrl: String): Boolean {
    return lowerUrl.contains(".mp3") ||
        lowerUrl.contains(".m4a") ||
        lowerUrl.contains(".wav") ||
        lowerUrl.contains(".ogg") ||
        lowerUrl.contains(".flac") ||
        lowerUrl.contains("mime=audio") ||
        lowerUrl.contains("audio/mpeg")
}
