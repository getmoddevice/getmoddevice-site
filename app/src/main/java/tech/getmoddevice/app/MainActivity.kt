package tech.getmoddevice.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.OutputStream
import java.net.URL

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val targetUrl = "https://getmoddevice.github.io/getmoddevice-site/"
    private val allowedHost = "getmoddevice.github.io"
    private val releaseApkUrl = "https://github.com/getmoddevice/getmoddevice-site/releases/latest/download/GETMODDEVICE.apk"

    private data class PendingDownload(
        val url: String,
        val userAgent: String?,
        val contentDisposition: String?,
        val mimeType: String?
    )

    private var pendingDownload: PendingDownload? = null

    companion object {
        private const val REQUEST_WRITE_STORAGE = 1001
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#060b14"))
        }
        setContentView(webView)

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
        }

        // Identify this WebView to the site so the official APK download UI
        // can be hidden for users who already run the native app.
        webView.settings.userAgentString =
            (webView.settings.userAgentString.orEmpty() + " GetModDeviceApp").trim()

        webView.webChromeClient = WebChromeClient()

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                // Safe in-app flag (in addition to the User-Agent token).
                view?.evaluateJavascript("window.__IS_GETMODDEVICE_APK__ = true;", null)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val uri = request?.url ?: return false
                val host = uri.host.orEmpty()
                val scheme = uri.scheme.orEmpty()

                if (scheme != "http" && scheme != "https") {
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                        true
                    } catch (_: Exception) {
                        true
                    }
                }

                // Let the release APK navigate inside the WebView so the
                // DownloadManager (or MediaStore fallback) saves it locally.
                if (isReleaseApkUrl(uri)) return false

                if (host == allowedHost || host.endsWith(".$allowedHost")) {
                    return false
                }

                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    finish()
                }
            }
        })

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            webView.loadUrl(targetUrl)
        }
    }

    private fun isReleaseApkUrl(uri: Uri): Boolean {
        val host = uri.host.orEmpty()
        val path = uri.path.orEmpty()
        if (host == "github.com" &&
            path.startsWith("/getmoddevice/getmoddevice-site/releases/") &&
            path.endsWith(".apk", ignoreCase = true)
        ) return true
        return host == "objects.githubusercontent.com" ||
            host == "release-assets.githubusercontent.com"
    }

    private fun handleDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        // Android 9 (API 28) and below need WRITE_EXTERNAL_STORAGE at runtime.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = PendingDownload(url, userAgent, contentDisposition, mimeType)
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST_WRITE_STORAGE
            )
            Toast.makeText(this, "ডাউনলোডের জন্য স্টোরেজ অনুমতি চেয়ে নিচ্ছি...", Toast.LENGTH_SHORT).show()
            return
        }
        enqueueDownload(url, userAgent, contentDisposition, mimeType)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_WRITE_STORAGE) return
        val pending = pendingDownload
        pendingDownload = null
        if (pending == null) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            enqueueDownload(pending.url, pending.userAgent, pending.contentDisposition, pending.mimeType)
        } else {
            Toast.makeText(this, "অনুমতি না দেওয়ায় ব্রাউজারে খোলা হচ্ছে...", Toast.LENGTH_SHORT).show()
            openInBrowser(pending.url)
        }
    }

    private fun apkFileName(url: String, contentDisposition: String?, mimeType: String?): String {
        val clean = url.substringBefore('?')
        return if (clean.contains("/releases/") && clean.endsWith(".apk", ignoreCase = true)) {
            "GETMODDEVICE.apk"
        } else {
            URLUtil.guessFileName(url, contentDisposition, mimeType)
        }
    }

    private fun enqueueDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ) {
        try {
            val fileName = apkFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType ?: "application/vnd.android.package-archive")
                if (!userAgent.isNullOrBlank()) addRequestHeader("User-Agent", userAgent)
                setTitle(fileName)
                setDescription("Downloading via GETMODDEVICE")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                // Android 10+ (scoped storage): DownloadManager writes to the
                // public Downloads collection without WRITE_EXTERNAL_STORAGE.
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(this, "ডাউনলোড শুরু হয়েছে...", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            // MediaStore fallback for Android 10+; browser fallback below.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && url.equals(releaseApkUrl, ignoreCase = true)) {
                saveViaMediaStore(url)
            } else {
                openInBrowser(url)
            }
        }
    }

    private fun saveViaMediaStore(url: String) {
        Thread {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "GETMODDEVICE.apk")
                    put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore insert failed")
                resolver.openOutputStream(uri)?.use { out: OutputStream ->
                    URL(url).openStream().use { input -> input.copyTo(out) }
                } ?: throw IllegalStateException("MediaStore stream failed")
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                runOnUiThread {
                    Toast.makeText(this, "ডাউনলোড সম্পন্ন — Downloads ফোল্ডারে সংরক্ষিত।", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "ডাউনলোড ব্যর্থ, ব্রাউজারে খোলা হচ্ছে...", Toast.LENGTH_SHORT).show()
                    openInBrowser(url)
                }
            }
        }.start()
    }

    private fun openInBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "ডাউনলোড লিংক খোলা যায়নি", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }
}
