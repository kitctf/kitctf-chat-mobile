package com.example.mattermost

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONTokener

internal const val SSO_CALLBACK = "mmauth://callback"

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SsoScreen(
    state: Screen.Browser,
    onComplete: (Uri) -> Unit,
    onClose: (String?) -> Unit,
) {
    BackHandler { onClose(null) }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("KITCTF SSO") },
            actions = { TextButton(onClick = { onClose(null) }) { Text("Cancel") } },
        )
    }) { padding ->
        val completion = "${state.server.address.url}/signup/gitlab/complete"
        fun isCompletion(url: String?): Boolean = url?.substringBefore('?') == completion
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(padding),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val url = request.url
                            if (url.scheme == "mmauth" && request.isForMainFrame && isCompletion(view.url)) {
                                onComplete(url)
                            }
                            return url.scheme != "https" && url.scheme != "http"
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            // The server returns HTML. Some WebViews block its automatic external-scheme navigation.
                            if (!isCompletion(url) || !isCompletion(view.url)) return
                            view.evaluateJavascript(
                                "Array.from(document.links).find(a => a.href.startsWith('$SSO_CALLBACK?'))?.href ?? null",
                            ) { value ->
                                val link = runCatching { JSONTokener(value).nextValue() as? String }.getOrNull()
                                if (link != null && isCompletion(view.url)) onComplete(Uri.parse(link))
                            }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame && request.url.scheme != "mmauth") {
                                onClose("Couldn’t load the sign-in page. Try again.")
                            }
                        }

                        override fun onReceivedHttpError(
                            view: WebView,
                            request: WebResourceRequest,
                            errorResponse: WebResourceResponse,
                        ) {
                            if (request.isForMainFrame) onClose("The server couldn’t complete sign-in. Try again.")
                        }
                    }
                    val login = state.server.address.loginUrl(SSO_CALLBACK)
                    CookieManager.getInstance().removeAllCookies {
                        if (tag != true) loadUrl(login)
                    }
                }
            },
            onRelease = { view ->
                view.tag = true
                view.stopLoading()
                view.destroy()
            },
        )
    }
}
