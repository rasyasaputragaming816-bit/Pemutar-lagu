package com.pemutarlagu.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executor
import java.util.zip.GZIPInputStream

@UnstableApi
class MainActivity : androidx.activity.ComponentActivity() {
    private lateinit var webView: WebView
    private lateinit var assetLoader: WebViewAssetLoader
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var pendingItem: MediaItem? = null
    private var pendingPlay = false
    private var pendingVolume: Float? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor: Executor = Executor { command -> mainHandler.post(command) }
    private val poll = object : Runnable {
        override fun run() {
            publishPlaybackState()
            mainHandler.postDelayed(this, 300)
        }
    }
    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = publishPlaybackState()
        override fun onPlaybackStateChanged(playbackState: Int) = publishPlaybackState()
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            publishError(error.message ?: "Audio tidak dapat diputar.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(11, 12, 20)
        window.navigationBarColor = android.graphics.Color.rgb(11, 12, 20)
        window.decorView.systemUiVisibility = 0

        webView = WebView(this)
        webView.setBackgroundColor(android.graphics.Color.rgb(11, 12, 20))
        setContentView(webView)

        assetLoader = WebViewAssetLoader.Builder()
            .setDomain("appassets.androidplatform.net")
            .addPathHandler("/assets/", GzipAssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            userAgentString = "$userAgentString PemutarLaguAndroid"
        }
        webView.addJavascriptInterface(NativeMusicBridge(this), "PemutarNative")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val uri = request?.url ?: return null
                return assetLoader.shouldInterceptRequest(uri)
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request.url
                return uri.host != "appassets.androidplatform.net"
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.fileCallback?.onReceiveValue(null)
                this@MainActivity.fileCallback = filePathCallback
                val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                intent.addCategory(Intent.CATEGORY_OPENABLE)
                intent.type = "*/*"
                intent.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/mp4", "audio/x-m4a", "audio/m4a", "image/*"))
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                return try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST)
                    true
                } catch (_: Exception) {
                    this@MainActivity.fileCallback = null
                    false
                }
            }
        }

        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        connectMediaController()
        requestNotificationPermissionIfNeeded()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
    }

    private fun connectMediaController() {
        val token = SessionToken(this, ComponentName(this, MusicPlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                val connected = future.get()
                controller = connected
                connected.addListener(playerListener)
                pendingVolume?.let { connected.volume = it; pendingVolume = null }
                pendingItem?.let { connected.setMediaItem(it); connected.prepare(); pendingItem = null }
                if (pendingPlay) { connected.play(); pendingPlay = false }
                publishPlaybackState()
            } catch (_: Exception) {
                publishError("Layanan pemutar Android belum siap. Coba lagi.")
            }
        }, mainExecutor)
    }

    fun selectTrack(id: String, title: String, artist: String, album: String, durationSeconds: Double): Boolean {
        val safeId = safeTrackId(id) ?: return false
        val file = File(File(filesDir, "music"), "$safeId.m4a")
        if (!file.isFile || file.length() <= 0L) return false
        val metadata = MediaMetadata.Builder()
            .setTitle(title.ifBlank { "Pemutar Lagu" })
            .setArtist(artist.ifBlank { "Artis tidak diketahui" })
            .setAlbumTitle(album.ifBlank { "Pemutar Lagu" })
            .build()
        val item = MediaItem.Builder().setMediaId(safeId).setUri(Uri.fromFile(file)).setMediaMetadata(metadata).build()
        mainHandler.post {
            val c = controller
            if (c == null) pendingItem = item else {
                c.setMediaItem(item)
                c.prepare()
            }
            publishPlaybackState()
        }
        return true
    }

    fun playNative(): Boolean {
        mainHandler.post {
            try {
                ContextCompat.startForegroundService(this, Intent(this, MusicPlaybackService::class.java))
                val c = controller
                if (c == null) pendingPlay = true else c.play()
            } catch (_: Exception) {
                publishError("Android tidak dapat memulai pemutaran latar belakang.")
            }
        }
        return true
    }

    fun pauseNative() { mainHandler.post { controller?.pause(); publishPlaybackState() } }
    fun seekNative(positionSeconds: Double) {
        if (!positionSeconds.isFinite()) return
        mainHandler.post { controller?.seekTo((positionSeconds.coerceAtLeast(0.0) * 1000.0).toLong()); publishPlaybackState() }
    }
    fun volumeNative(value: Double) {
        if (!value.isFinite()) return
        mainHandler.post {
            val v = value.coerceIn(0.0, 1.0).toFloat()
            val c = controller
            if (c == null) pendingVolume = v else c.volume = v
        }
    }
    fun boostNative(frequency: Double, gainDb: Double) {
        if (!frequency.isFinite() || !gainDb.isFinite()) return
        mainHandler.post {
            try { MusicPlaybackService.activeInstance?.setFrequencyBoost(frequency.toFloat(), gainDb.toFloat()) }
            catch (_: Throwable) { }
        }
    }

    private fun publishPlaybackState() {
        val c = controller ?: return
        val state = JSONObject()
            .put("time", c.currentPosition.coerceAtLeast(0L) / 1000.0)
            .put("duration", (if (c.duration > 0) c.duration else c.currentPosition).coerceAtLeast(0L) / 1000.0)
            .put("playing", c.isPlaying)
            .put("ended", c.playbackState == Player.STATE_ENDED)
            .toString()
        runOnUiThread {
            if (::webView.isInitialized) webView.evaluateJavascript("window.__nativePlaybackUpdate && window.__nativePlaybackUpdate($state);", null)
        }
    }

    private fun publishError(message: String) {
        val json = JSONObject.quote(message)
        runOnUiThread {
            if (::webView.isInitialized) webView.evaluateJavascript("window.__nativePlaybackError && window.__nativePlaybackError($json);", null)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST)
        }
    }

    override fun onResume() { super.onResume(); if (::webView.isInitialized) webView.onResume(); mainHandler.removeCallbacks(poll); mainHandler.post(poll) }
    override fun onPause() { if (::webView.isInitialized) webView.onPause(); mainHandler.removeCallbacks(poll); super.onPause() }

    @Deprecated("Deprecated in Android SDK; retained for WebView file chooser compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_CHOOSER_REQUEST) {
            val callback = fileCallback ?: return
            fileCallback = null
            val results = if (resultCode == RESULT_OK) WebChromeClient.FileChooserParams.parseResult(resultCode, data) else null
            callback.onReceiveValue(results)
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(poll)
        fileCallback?.onReceiveValue(null)
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("PemutarNative")
            webView.stopLoading(); webView.loadUrl("about:blank"); webView.destroy()
        }
        super.onDestroy()
    }

    private class GzipAssetsPathHandler(private val context: Context) : WebViewAssetLoader.PathHandler {
        private val assets = WebViewAssetLoader.AssetsPathHandler(context)
        override fun handle(path: String): WebResourceResponse? {
            return when (path) {
                "index.html" -> try {
                    WebResourceResponse("text/html", "UTF-8", GZIPInputStream(context.assets.open("index.html.gz")))
                } catch (_: Exception) { null }
                else -> assets.handle(path)
            }
        }
    }

    inner class NativeMusicBridge(private val activity: MainActivity) {
        private val musicDir = File(filesDir, "music").apply { mkdirs() }
        private val streams = mutableMapOf<String, FileOutputStream>()
        private val byteCounts = mutableMapOf<String, Long>()

        @Synchronized
        @android.webkit.JavascriptInterface
        fun beginTrack(id: String, expectedBytes: Long): Boolean {
            val safe = safeTrackId(id) ?: return false
            if (expectedBytes <= 0 || expectedBytes > MAX_TRACK_BYTES) return false
            try {
                streams.remove(safe)?.close()
                val temp = File(musicDir, "$safe.part")
                if (temp.exists()) temp.delete()
                streams[safe] = FileOutputStream(temp)
                byteCounts[safe] = 0L
                return true
            } catch (_: Exception) { return false }
        }

        @Synchronized
        @android.webkit.JavascriptInterface
        fun appendTrackChunk(id: String, chunkBase64: String): Boolean {
            val safe = safeTrackId(id) ?: return false
            val out = streams[safe] ?: return false
            return try {
                val bytes = Base64.decode(chunkBase64, Base64.DEFAULT)
                val total = (byteCounts[safe] ?: 0L) + bytes.size
                if (total > MAX_TRACK_BYTES) return false
                out.write(bytes)
                byteCounts[safe] = total
                true
            } catch (_: Exception) { false }
        }

        @Synchronized
        @android.webkit.JavascriptInterface
        fun finishTrack(id: String): Boolean {
            val safe = safeTrackId(id) ?: return false
            return try {
                streams.remove(safe)?.let { it.flush(); it.fd.sync(); it.close() } ?: return false
                val temp = File(musicDir, "$safe.part")
                val dest = File(musicDir, "$safe.m4a")
                if (!temp.exists() || temp.length() == 0L) return false
                if (dest.exists()) dest.delete()
                temp.renameTo(dest)
            } catch (_: Exception) { false }
        }

        @Synchronized
        @android.webkit.JavascriptInterface
        fun cancelTrack(id: String) {
            val safe = safeTrackId(id) ?: return
            try { streams.remove(safe)?.close() } catch (_: Exception) {}
            byteCounts.remove(safe)
            File(musicDir, "$safe.part").delete()
        }

        @android.webkit.JavascriptInterface
        fun selectTrack(id: String, title: String, artist: String, album: String, durationSeconds: Double): Boolean =
            activity.selectTrack(id, title, artist, album, durationSeconds)

        @android.webkit.JavascriptInterface fun play(): Boolean = activity.playNative()
        @android.webkit.JavascriptInterface fun pause() { activity.pauseNative() }
        @android.webkit.JavascriptInterface fun seek(seconds: Double) { activity.seekNative(seconds) }
        @android.webkit.JavascriptInterface fun setVolume(value: Double) { activity.volumeNative(value) }
        @android.webkit.JavascriptInterface fun setBoost(frequencyHz: Double, gainDb: Double) { activity.boostNative(frequencyHz, gainDb) }

        @android.webkit.JavascriptInterface
        fun deleteTrack(id: String) {
            val safe = safeTrackId(id) ?: return
            File(musicDir, "$safe.m4a").delete()
            File(musicDir, "$safe.part").delete()
        }
    }

    companion object {
        private const val FILE_CHOOSER_REQUEST = 1701
        private const val NOTIFICATION_REQUEST = 1702
        private const val MAX_TRACK_BYTES = 120L * 1024L * 1024L
        private fun safeTrackId(id: String): String? {
            if (id.isBlank() || id.length > 100 || !id.matches(Regex("[A-Za-z0-9_-]+"))) return null
            return id
        }
    }
}

