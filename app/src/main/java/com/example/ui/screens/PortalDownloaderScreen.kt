package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.media.AlbumArtCache
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.downloader.DownloadCaptureManager
import com.example.ui.theme.EmeraldSuccess
import kotlinx.coroutines.delay
import org.json.JSONObject

private const val PORTAL_ENDPOINT = "https://y2mate.gs/"

private val BLOCKED_AD_HOSTS = setOf(
    "9hito.com",
    "etacloud.org",
    "doubleclick.net",
    "googlesyndication.com",
    "popads.net",
    "popcash.net",
    "propellerads.com",
    "adsterra.com",
    "highperformanceformat.com",
    "monetag.com",
    "onclicka.com",
    "exoclick.com",
    "juicyads.com",
    "trafficjunky.com",
    "adskeeper.com",
    "mgid.com"
)

private val BLOB_AND_OPEN_HOOK_JS = """
(function() {
  if (window.__pulseHooksInstalled) return;
  window.__pulseHooksInstalled = true;

  // Trap window.open popups cleanly; forward real audio/CDN URLs, ignore ads
  window.open = function(url) {
    try {
      if (url && typeof url === 'string' && url.indexOf('http') === 0) {
        if (window.PulseExtractorBridge) {
          window.PulseExtractorBridge.onPossibleDownloadUrl(url);
        }
      }
    } catch (e) {}
    return null;
  };

  var origCreateObjectURL = URL.createObjectURL;
  window.__pulseBlobUrls = {};
  URL.createObjectURL = function(blob) {
    var blobUrl = origCreateObjectURL.apply(this, arguments);
    try {
      if (blob && blob.size && blob.size > 0) {
        window.__pulseBlobUrls[blobUrl] = blob;
      }
    } catch (e) {}
    return blobUrl;
  };

  document.addEventListener('click', function(ev) {
    var el = ev.target ? ev.target.closest('a') : null;
    if (!el) return;
    var href = el.getAttribute('href') || '';
    if (href.indexOf('blob:') === 0 && window.__pulseBlobUrls[href]) {
      ev.preventDefault();
      var blob = window.__pulseBlobUrls[href];
      var name = el.getAttribute('download') || 'PulseWave_Track.mp3';
      var reader = new FileReader();
      reader.onloadend = function() {
        if (window.PulseExtractorBridge && reader.result) {
          window.PulseExtractorBridge.onBlobCaptured(reader.result, name, blob.type || 'audio/mpeg');
        }
      };
      reader.readAsDataURL(blob);
    }
  }, true);

  var origAnchorClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function() {
    try {
      var href = this.href || '';
      if (href.indexOf('http') === 0 && (this.hasAttribute('download') || href.indexOf('.mp3') >= 0)) {
        if (window.PulseExtractorBridge) {
          window.PulseExtractorBridge.onDirectDownloadUrl(href);
          return;
        }
      }
    } catch (e) {}
    return origAnchorClick.apply(this, arguments);
  };
})();
""".trimIndent()

private enum class ExtractionStage(val label: String) {
    IDLE("Ready"),
    CONNECTING("Connecting to MP3 engine…"),
    ANALYZING("Preparing MP3 conversion…"),
    CONVERTING("Converting audio to MP3…"),
    DOWNLOADING("Saving MP3 & cover art offline…"),
    TIMED_OUT("Conversion took longer than expected")
}

@Suppress("DEPRECATION")
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PortalDownloaderScreen(
    downloadManager: DownloadCaptureManager,
    downloadTasks: List<DownloadTask>,
    hasMiniPlayer: Boolean,
    onBack: () -> Unit,
    onPlayDownloadedUri: (savedUri: String, fileName: String) -> Unit
) {
    val context = LocalContext.current
    val composeClipboard = LocalClipboardManager.current
    var linkInput by remember { mutableStateOf("") }
    var selectedBitrate by remember { mutableStateOf("320") }
    var stage by remember { mutableStateOf(ExtractionStage.IDLE) }
    var stageDetail by remember { mutableStateOf<String?>(null) }
    var stageError by remember { mutableStateOf<String?>(null) }
    var showVerificationView by remember { mutableStateOf(false) }
    var isWebViewMounted by remember { mutableStateOf(false) }
    var headlessWebView by remember { mutableStateOf<WebView?>(null) }
    var activeConversionUrl by remember { mutableStateOf<String?>(null) }
    var activeYoutubeId by remember { mutableStateOf<String?>(null) }
    var extractedSongTitle by remember { mutableStateOf<String?>(null) }

    BackHandler {
        if (showVerificationView) {
            showVerificationView = false
        } else {
            onBack()
        }
    }

    LaunchedEffect(stage, activeConversionUrl) {
        if (stage == ExtractionStage.CONNECTING || stage == ExtractionStage.ANALYZING || stage == ExtractionStage.CONVERTING) {
            delay(75000L)
            if (stage == ExtractionStage.CONNECTING || stage == ExtractionStage.ANALYZING || stage == ExtractionStage.CONVERTING) {
                stage = ExtractionStage.TIMED_OUT
                stageError = "Conversion timed out. Tap Download MP3 to retry or open the manual fallback."
            }
        }
    }

    LaunchedEffect(downloadTasks.firstOrNull()?.status) {
        val latest = downloadTasks.firstOrNull() ?: return@LaunchedEffect
        if (stage == ExtractionStage.DOWNLOADING &&
            (latest.status == DownloadStatus.SAVED || latest.status == DownloadStatus.FAILED)
        ) {
            stage = ExtractionStage.IDLE
            if (!showVerificationView) {
                isWebViewMounted = false
            }
            if (latest.status == DownloadStatus.FAILED) {
                stageError = latest.errorMessage ?: "Could not download audio stream."
            }
        }
    }

    fun triggerAutomationScript(webView: WebView, targetLink: String, bitrate: String) {
        val quotedUrl = JSONObject.quote(targetLink)
        val js = """
            (function() {
              if (window.__pulseTimer) clearInterval(window.__pulseTimer);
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

                // A. Check if converter rendered an error box (e.g., Code: 3.429 or invalid link)
                var errNode = document.querySelector('.form__error--message');
                if (errNode && isVisible(errNode)) {
                  clearInterval(window.__pulseTimer);
                  var errMsg = (errNode.innerText || errNode.textContent || 'Conversion failed').trim();
                  if (window.PulseExtractorBridge) {
                    window.PulseExtractorBridge.onPortalError('Y2Mate error: ' + errMsg);
                  }
                  return;
                }

                // B. Read extracted video/song title cleanly from .form__title
                var titleNode = document.querySelector('.form__title');
                if (titleNode) {
                  var rawT = (titleNode.innerText || titleNode.textContent || '').trim();
                  if (rawT.length > 2 && rawT.toLowerCase().indexOf('paste your youtube link') < 0) {
                    if (window.PulseExtractorBridge) window.PulseExtractorBridge.onTitleExtracted(rawT);
                  }
                }

                // C. Report live progress text from Y2Mate ("preparing conversion", "converting video", "completed")
                var progNode = document.querySelector('.form__input--progress');
                if (progNode && isVisible(progNode)) {
                  var progTxt = (progNode.innerText || progNode.textContent || '').trim();
                  if (progTxt && window.PulseExtractorBridge) {
                    window.PulseExtractorBridge.onStageDetail(progTxt);
                  }
                }

                // D. Wait until the final Download button is ACTUALLY ENABLED (!el.disabled) before clicking!
                var dlBtn = document.querySelector('.form__actions--download button.download, button.download, a.download');
                if (dlBtn && isVisible(dlBtn)) {
                  if (!dlBtn.disabled && !dlBtn.hasAttribute('disabled') && !downloadClicked) {
                    downloadClicked = true;
                    clearInterval(window.__pulseTimer);
                    if (window.PulseExtractorBridge) window.PulseExtractorBridge.onStage('DOWNLOADING');
                    var resolvedHref = dlBtn.href || '';
                    if (resolvedHref && resolvedHref.indexOf('http') === 0 && !dlBtn.onclick && dlBtn.tagName === 'A') {
                      window.PulseExtractorBridge.onDirectDownloadUrl(resolvedHref);
                    } else {
                      dlBtn.click();
                    }
                  } else if (window.PulseExtractorBridge && !downloadClicked) {
                    window.PulseExtractorBridge.onStage('CONVERTING');
                  }
                  return;
                }

                // E. On initial page load: select MP3 format, fill #link input, and submit form
                if (!submitted) {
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
                    input.value = targetUrl;
                    input.dispatchEvent(new Event('input', { bubbles: true }));
                    input.dispatchEvent(new Event('change', { bubbles: true }));
                    var submitBtn = document.querySelector('form button[type="submit"], button[type="submit"]');
                    if (submitBtn) {
                      submitted = true;
                      if (window.PulseExtractorBridge) window.PulseExtractorBridge.onStage('ANALYZING');
                      submitBtn.click();
                    }
                  }
                }
              }, 300);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    fun startMp3Download() {
        val clean = linkInput.trim()
        if (clean.isEmpty()) {
            stageError = "Paste a song or video link first."
            return
        }
        val normalizedUrl = if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            "https://$clean"
        } else clean

        stageError = null
        stageDetail = null
        showVerificationView = false
        extractedSongTitle = null
        activeYoutubeId = AlbumArtCache.extractYoutubeVideoId(normalizedUrl)

        if (isDirectAudioUrl(normalizedUrl.lowercase())) {
            stage = ExtractionStage.DOWNLOADING
            downloadManager.enqueueHttpDownload(
                url = normalizedUrl,
                userAgent = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36",
                contentDisposition = null,
                mimeType = "audio/mpeg",
                refererUrl = null,
                preferredTitle = null,
                youtubeVideoId = activeYoutubeId
            )
            return
        }

        stage = ExtractionStage.CONNECTING
        activeConversionUrl = normalizedUrl
        isWebViewMounted = true
        headlessWebView?.let { wv ->
            wv.stopLoading()
            wv.loadUrl(PORTAL_ENDPOINT)
        }
    }

    fun enqueueCapturedUrl(
        targetUrl: String,
        ua: String,
        disp: String?,
        mime: String?,
        referer: String?,
        isExplicitDownload: Boolean = true
    ) {
        if (isExplicitDownload) {
            stage = ExtractionStage.DOWNLOADING
            showVerificationView = false
        }
        downloadManager.enqueueHttpDownload(
            url = targetUrl,
            userAgent = ua,
            contentDisposition = disp,
            mimeType = mime ?: "audio/mpeg",
            refererUrl = referer,
            preferredTitle = extractedSongTitle,
            youtubeVideoId = activeYoutubeId,
            isExplicitDownload = isExplicitDownload
        )
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        // Headless WebView (lazy-mounted only when needed, safely disposed via onRelease)
        if (isWebViewMounted) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .let { mod ->
                        if (showVerificationView) {
                            mod
                                .padding(top = 64.dp, start = 16.dp, end = 16.dp, bottom = 52.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
                        } else {
                            mod.alpha(0f)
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
                            // Avoid SwiftShader GLES renderer crashes inside emulator containers
                            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                setSupportMultipleWindows(false)
                                javaScriptCanOpenWindowsAutomatically = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                allowFileAccess = false
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    safeBrowsingEnabled = false
                                }
                            }

                            addJavascriptInterface(
                                object {
                                    @JavascriptInterface
                                    fun onStage(stageName: String) {
                                        post {
                                            stage = when (stageName) {
                                                "ANALYZING" -> ExtractionStage.ANALYZING
                                                "CONVERTING" -> ExtractionStage.CONVERTING
                                                "DOWNLOADING" -> ExtractionStage.DOWNLOADING
                                                else -> stage
                                            }
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onStageDetail(detail: String) {
                                        post {
                                            if (detail.isNotBlank()) {
                                                stageDetail = detail.trim().replaceFirstChar { it.uppercase() }
                                            }
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onPortalError(errorText: String) {
                                        post {
                                            stage = ExtractionStage.IDLE
                                            stageDetail = null
                                            stageError = errorText
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onTitleExtracted(title: String) {
                                        post {
                                            if (title.isNotBlank()) {
                                                extractedSongTitle = title.trim()
                                            }
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onDirectDownloadUrl(downloadUrl: String) {
                                        post {
                                            enqueueCapturedUrl(
                                                targetUrl = downloadUrl,
                                                ua = settings.userAgentString,
                                                disp = null,
                                                mime = "audio/mpeg",
                                                referer = url
                                            )
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onPossibleDownloadUrl(candidateUrl: String) {
                                        post {
                                            val lower = candidateUrl.lowercase()
                                            val host = runCatching { android.net.Uri.parse(candidateUrl).host?.lowercase().orEmpty() }.getOrDefault("")
                                            if (BLOCKED_AD_HOSTS.none { host == it || host.endsWith(".$it") } &&
                                                (isDirectAudioUrl(lower) || lower.contains("download") || lower.contains("token="))
                                            ) {
                                                enqueueCapturedUrl(
                                                    targetUrl = candidateUrl,
                                                    ua = settings.userAgentString,
                                                    disp = null,
                                                    mime = "audio/mpeg",
                                                    referer = url,
                                                    isExplicitDownload = isDirectAudioUrl(lower)
                                                )
                                            }
                                        }
                                    }

                                    @JavascriptInterface
                                    fun onBlobCaptured(base64Data: String, fileName: String, mimeType: String) {
                                        post {
                                            stage = ExtractionStage.DOWNLOADING
                                            showVerificationView = false
                                            val cleanName = extractedSongTitle?.let { "$it.mp3" } ?: fileName
                                            downloadManager.saveBase64Blob(
                                                base64Payload = base64Data,
                                                suggestedName = cleanName,
                                                mimeType = mimeType,
                                                youtubeVideoId = activeYoutubeId
                                            )
                                        }
                                    }
                                },
                                "PulseExtractorBridge"
                            )

                            setDownloadListener { dlUrl, ua, disp, mime, _ ->
                                enqueueCapturedUrl(
                                    targetUrl = dlUrl,
                                    ua = ua,
                                    disp = disp,
                                    mime = mime ?: "audio/mpeg",
                                    referer = this.url
                                )
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val host = request?.url?.host?.lowercase().orEmpty()
                                    if (BLOCKED_AD_HOSTS.any { host == it || host.endsWith(".$it") }) {
                                        return WebResourceResponse(
                                            "text/plain",
                                            "utf-8",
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
                                    val lower = target.lowercase()
                                    if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                                        return true
                                    }
                                    val host = request.url.host?.lowercase().orEmpty()
                                    if (BLOCKED_AD_HOSTS.any { host == it || host.endsWith(".$it") }) {
                                        return true
                                    }
                                    if (isDirectAudioUrl(lower)) {
                                        enqueueCapturedUrl(
                                            targetUrl = target,
                                            ua = settings.userAgentString,
                                            disp = null,
                                            mime = "audio/mpeg",
                                            referer = view?.url
                                        )
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                                    view?.evaluateJavascript(BLOB_AND_OPEN_HOOK_JS, null)
                                    val pendingLink = activeConversionUrl
                                    if (view != null && pendingLink != null &&
                                        (stage == ExtractionStage.CONNECTING || stage == ExtractionStage.ANALYZING || stage == ExtractionStage.CONVERTING)
                                    ) {
                                        triggerAutomationScript(view, pendingLink, selectedBitrate)
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        stage = ExtractionStage.IDLE
                                        stageDetail = null
                                        stageError = "Could not reach converter (${error?.description ?: "network error"}). Check connection and retry."
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    view?.let { deadView ->
                                        if (deadView.tag != "destroyed") {
                                            deadView.tag = "destroyed"
                                            deadView.stopLoading()
                                            deadView.removeJavascriptInterface("PulseExtractorBridge")
                                            (deadView.parent as? ViewGroup)?.removeView(deadView)
                                            deadView.removeAllViews()
                                            deadView.destroy()
                                        }
                                    }
                                    if (headlessWebView === view) {
                                        headlessWebView = null
                                    }
                                    isWebViewMounted = false
                                    if (stage != ExtractionStage.IDLE) {
                                        stage = ExtractionStage.IDLE
                                        stageDetail = null
                                        stageError = "Converter engine reset cleanly. Tap Download MP3 to retry."
                                    }
                                    return true
                                }
                            }

                            headlessWebView = this
                            loadUrl(PORTAL_ENDPOINT)
                        }
                    },
                    onRelease = { wv ->
                        if (wv.tag != "destroyed") {
                            wv.tag = "destroyed"
                            wv.stopLoading()
                            wv.removeJavascriptInterface("PulseExtractorBridge")
                            (wv.parent as? ViewGroup)?.removeView(wv)
                            wv.removeAllViews()
                            wv.destroy()
                        }
                        if (headlessWebView === wv) {
                            headlessWebView = null
                        }
                    }
                )
            }
        }

        // Foreground Native Studio UI
        Column(
            modifier = if (showVerificationView) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .pointerInput(Unit) {}
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("portal_back_btn")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to library")
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Download Songs",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "One-click MP3 + cover art capture",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "In-App Only",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }

            if (showVerificationView) {
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .padding(bottom = if (hasMiniPlayer) 84.dp else 8.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { showVerificationView = false }) {
                        Text("Back to Studio")
                    }
                }
            }

            if (!showVerificationView) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = if (hasMiniPlayer) 96.dp else 20.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item(key = "native_downloader_card") {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(24.dp)
                                ),
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            tonalElevation = 4.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                                Color.Transparent
                                            )
                                        )
                                    )
                                    .padding(18.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CloudDownload,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "One-Click MP3 Studio",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Paste link & tap Download — no external pages",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                fun readAndroidClipboard(): String {
                                    val fromCompose = composeClipboard.getText()?.text.orEmpty()
                                    if (fromCompose.isNotBlank()) return fromCompose.trim()
                                    val sysClip = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    return sysClip?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                                }

                                OutlinedTextField(
                                    value = linkInput,
                                    onValueChange = {
                                        linkInput = it
                                        stageError = null
                                    },
                                    label = { Text("YouTube or direct audio URL") },
                                    placeholder = { Text("https://youtu.be/...") },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Link, contentDescription = null)
                                    },
                                    trailingIcon = {
                                        if (linkInput.isNotEmpty()) {
                                            IconButton(onClick = { linkInput = "" }) {
                                                Icon(Icons.Rounded.Close, contentDescription = "Clear link")
                                            }
                                        }
                                    },
                                    maxLines = 2,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (keyEvent.type == KeyEventType.KeyDown &&
                                                (keyEvent.key == Key.Paste ||
                                                    (keyEvent.key == Key.V && (keyEvent.isCtrlPressed || keyEvent.isMetaPressed)))
                                            ) {
                                                val clip = readAndroidClipboard()
                                                if (clip.isNotBlank()) {
                                                    linkInput = clip
                                                    stageError = null
                                                    true
                                                } else false
                                            } else false
                                        }
                                        .testTag("portal_link_input")
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    listOf("320" to "320 kbps", "192" to "192 kbps", "128" to "128 kbps").forEach { (rate, label) ->
                                        FilterChip(
                                            selected = selectedBitrate == rate,
                                            onClick = { selectedBitrate = rate },
                                            label = { Text(label) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                            )
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val clipText = readAndroidClipboard()
                                            if (clipText.isNotBlank()) {
                                                linkInput = clipText
                                                stageError = null
                                            } else {
                                                stageError = "Android clipboard is empty. Sync clipboard in emulator toolbar or type the URL."
                                            }
                                        },
                                        modifier = Modifier
                                            .height(50.dp)
                                            .testTag("portal_paste_fill_btn"),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Paste")
                                    }

                                    Button(
                                        onClick = { startMp3Download() },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp)
                                            .testTag("portal_download_mp3_btn"),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Download MP3", fontWeight = FontWeight.Bold)
                                    }
                                }

                                AnimatedVisibility(visible = stage != ExtractionStage.IDLE && stage != ExtractionStage.TIMED_OUT) {
                                    Column(modifier = Modifier.padding(top = 14.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Downloading,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            val liveText = buildString {
                                                append(stageDetail ?: stage.label)
                                                extractedSongTitle?.let { append(" • $it") }
                                            }
                                            Text(
                                                text = liveText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp)),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }

                                AnimatedVisibility(visible = stageError != null) {
                                    Column(modifier = Modifier.padding(top = 10.dp)) {
                                        Text(
                                            text = stageError.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        if (stage == ExtractionStage.TIMED_OUT) {
                                            TextButton(
                                                onClick = {
                                                    isWebViewMounted = true
                                                    showVerificationView = true
                                                }
                                            ) {
                                                Text("Manual Portal Fallback")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "downloads_section_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Offline Downloads (${downloadTasks.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Saved to Music/PulseWave",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (downloadTasks.isEmpty()) {
                        item(key = "empty_downloads_hint") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Row(
                                    modifier = Modifier.padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Audiotrack,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "Your downloaded MP3s and cover art appear here and sync automatically into your offline Songs library.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(downloadTasks, key = { it.id }) { task ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                DownloadTaskRow(
                                    task = task,
                                    onPlay = { uri, name -> onPlayDownloadedUri(uri, name) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTask,
    onPlay: (savedUri: String, fileName: String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = when (task.status) {
                DownloadStatus.DOWNLOADING -> Icons.Rounded.Downloading
                DownloadStatus.SAVED -> Icons.Rounded.CheckCircle
                DownloadStatus.FAILED -> Icons.Rounded.ErrorOutline
            },
            contentDescription = null,
            tint = when (task.status) {
                DownloadStatus.DOWNLOADING -> MaterialTheme.colorScheme.primary
                DownloadStatus.SAVED -> EmeraldSuccess
                DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
            }
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.fileName,
                style = MaterialTheme.typography.titleSmall,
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
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                DownloadStatus.SAVED -> {
                    Text(
                        text = "Saved to Music/PulseWave • Ready offline",
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldSuccess
                    )
                }
                DownloadStatus.FAILED -> {
                    Text(
                        text = task.errorMessage ?: "Download failed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        if (task.status == DownloadStatus.SAVED && task.savedUri != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = { onPlay(task.savedUri, task.fileName) },
                modifier = Modifier.height(40.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Play")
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
