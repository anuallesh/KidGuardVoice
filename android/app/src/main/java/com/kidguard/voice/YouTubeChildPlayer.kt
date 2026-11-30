package com.kidguard.voice

import android.annotation.SuppressLint
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

fun extractYouTubeVideoId(url: String): String {
    val raw = url.trim()
    if (raw.isEmpty()) return "aqz-KE-bpKQ"
    Regex("[?&]v=([a-zA-Z0-9_-]{11})").find(raw)?.let { return it.groupValues[1] }
    Regex("youtu\\.be/([a-zA-Z0-9_-]{11})").find(raw)?.let { return it.groupValues[1] }
    Regex("youtube\\.com/shorts/([a-zA-Z0-9_-]{11})").find(raw)?.let { return it.groupValues[1] }
    Regex("youtube(?:-nocookie)?\\.com/embed/([a-zA-Z0-9_-]{11})").find(raw)?.let { return it.groupValues[1] }
    return "aqz-KE-bpKQ"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeChildPlayer(
    youtubeUrl: String,
    modifier: Modifier = Modifier
) {
    val videoId = remember(youtubeUrl) { extractYouTubeVideoId(youtubeUrl) }
    val embedUrl = remember(videoId) { "https://www.youtube-nocookie.com/embed/$videoId?playsinline=1&rel=0" }
    var loadFailed by remember(embedUrl) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(14.dp))
            .background(KidGuardColors.NavyDeep)
    ) {
        if (!loadFailed) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        webViewClient = object : WebViewClient() {
                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    loadFailed = true
                                }
                            }
                        }
                        loadUrl(embedUrl)
                    }
                },
                update = { webView ->
                    if (webView.url != embedUrl) {
                        webView.loadUrl(embedUrl)
                    }
                }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Safe Video Preview",
                    tint = KidGuardColors.Coral,
                    modifier = Modifier.size(48.dp)
                )
                Text(
                    text = "Safe Kids Preview ($videoId)",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Offline fallback active — YouTube WebView loads when network is available.",
                    color = Color(0xFFBFD0EC),
                    fontSize = 18.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}
