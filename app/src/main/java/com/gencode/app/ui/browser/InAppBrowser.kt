package com.gencode.app.ui.browser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gencode.app.R

/**
 * Uygulama içi tarayıcı. Açık bağlantıyı tutar; [ProvideInAppBrowser] bunu tam ekran bir pencerede gösterir.
 * Tarayıcının çerezleri uygulamaya aittir: GitHub'a burada hangi hesapla girilirse o kullanılır, telefonun varsayılan
 * tarayıcısındaki (ör. Firefox) oturumdan bağımsızdır.
 */
@Stable
class InAppBrowserController(private val context: Context) {
    var url by mutableStateOf<String?>(null)
        private set

    /** Her açılışta artar: aynı adres yeniden istenince sayfa da yeniden yüklensin. */
    var openCount by mutableIntStateOf(0)
        private set

    fun open(rawUrl: String) {
        val normalized = LinkRouting.normalize(rawUrl)
        when (LinkRouting.target(normalized)) {
            LinkRouting.Target.IN_APP -> {
                url = normalized
                openCount++
            }
            LinkRouting.Target.EXTERNAL -> openExternal(normalized)
            LinkRouting.Target.IGNORE -> Unit
        }
    }

    fun close() {
        url = null
    }

    /** Sistem tarayıcısında / ilgili uygulamada açar. Açacak uygulama yoksa sessizce vazgeçer. */
    fun openExternal(target: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("GenCode", text))
    }

    companion object {
        /**
         * Uygulama içi tarayıcıdaki tüm oturumları kapatır (GitHub dahil): çerezler ve site verileri silinir.
         * Başka bir GitHub hesabıyla giriş yapmak için kullanılır.
         */
        fun clearSession() {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
                WebStorage.getInstance().deleteAllData()
            }
        }
    }
}

val LocalInAppBrowser = staticCompositionLocalOf<InAppBrowserController?> { null }

/**
 * Altındaki tüm ekranlarda bağlantılar (sohbetteki Markdown linkleri, GitHub düğmeleri...) uygulama içi tarayıcıda
 * açılır. [LocalUriHandler] değiştirildiği için `LocalUriHandler.current.openUri(...)` kullanan her yer kapsanır.
 */
@Composable
fun ProvideInAppBrowser(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val controller = remember(context) { InAppBrowserController(context.applicationContext) }
    val handler = remember(controller) {
        object : UriHandler {
            override fun openUri(uri: String) = controller.open(uri)
        }
    }
    CompositionLocalProvider(LocalInAppBrowser provides controller, LocalUriHandler provides handler) {
        content()
        controller.url?.let { url -> InAppBrowserDialog(controller, url) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InAppBrowserDialog(controller: InAppBrowserController, startUrl: String) {
    var title by remember { mutableStateOf("") }
    var current by remember { mutableStateOf(startUrl) }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var webView by remember { mutableStateOf<WebView?>(null) }

    Dialog(
        onDismissRequest = controller::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        BackHandler {
            val wv = webView
            if (wv != null && wv.canGoBack()) wv.goBack() else controller.close()
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = controller::close) {
                            Icon(Icons.Filled.Close, stringResource(R.string.browser_close))
                        }
                    },
                    title = {
                        Column {
                            Text(
                                title.ifBlank { LinkRouting.host(current) },
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                LinkRouting.host(current),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    },
                    actions = {
                        if (canGoBack) {
                            IconButton(onClick = { webView?.goBack() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.browser_back))
                            }
                        }
                        IconButton(onClick = { webView?.reload() }) {
                            Icon(Icons.Filled.Refresh, stringResource(R.string.browser_reload))
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, stringResource(R.string.browser_more))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.browser_open_external)) },
                                    onClick = { menu = false; controller.openExternal(current) },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.browser_copy_link)) },
                                    onClick = { menu = false; controller.copy(current) },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.browser_sign_out)) },
                                    onClick = {
                                        menu = false
                                        InAppBrowserController.clearSession()
                                        webView?.clearCache(false)
                                        webView?.reload()
                                    },
                                )
                            }
                        }
                    },
                )
                if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.setSupportMultipleWindows(false)
                            // Yerel dosya / içerik sağlayıcı erişimi kapalı (Android 11 öncesinde allowFileAccess varsayılan açıktır).
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            CookieManager.getInstance().setAcceptCookie(true)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val target = request.url.toString()
                                    return when (LinkRouting.target(target)) {
                                        LinkRouting.Target.IN_APP -> false
                                        LinkRouting.Target.EXTERNAL -> {
                                            controller.openExternal(target)
                                            true
                                        }
                                        LinkRouting.Target.IGNORE -> true
                                    }
                                }

                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                    url?.let { current = it }
                                    canGoBack = view.canGoBack()
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    url?.let { current = it }
                                    canGoBack = view.canGoBack()
                                    CookieManager.getInstance().flush()
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) {
                                    progress = newProgress
                                }

                                override fun onReceivedTitle(view: WebView, t: String?) {
                                    title = t.orEmpty()
                                }
                            }
                            webView = this
                            loadUrl(startUrl)
                        }
                    },
                )
                // Aynı pencere açıkken yeni bir bağlantı istenirse (ör. başka bir düğme) o adrese gidilir.
                val firstOpen = remember { controller.openCount }
                LaunchedEffect(controller.openCount) {
                    val target = controller.url
                    val wv = webView
                    if (controller.openCount != firstOpen && wv != null && target != null) wv.loadUrl(target)
                }
                DisposableEffect(Unit) {
                    onDispose {
                        webView?.apply {
                            stopLoading()
                            destroy()
                        }
                        webView = null
                    }
                }
            }
        }
    }
}
