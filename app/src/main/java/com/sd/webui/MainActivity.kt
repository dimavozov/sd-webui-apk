package com.sd.webui

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ContentValues
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.util.Base64
import android.view.*
import android.webkit.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private lateinit var wv: WebView
    private var cb: ValueCallback<Array<Uri>>? = null
    private val pick = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { u -> cb?.onReceiveValue(u.toTypedArray()); cb = null }
    private val perm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        hideBars()
        if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            perm.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        val box = FrameLayout(this)
        wv = WebView(this)
        box.addView(wv, FrameLayout.LayoutParams(-1, -1))
        val btn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_preferences)
            setBackgroundColor(0x99161B22.toInt()); alpha = 0.75f
            setOnClickListener { askUrl(false) }
        }
        box.addView(btn, FrameLayout.LayoutParams(105, 105).apply { gravity = Gravity.END or Gravity.TOP; topMargin = 140; marginEnd = 16 })
        setContentView(box)

        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(wv, true) }
        wv.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; databaseEnabled = true; allowFileAccess = true; allowContentAccess = true; mixedContentMode = 0; useWideViewPort = true; loadWithOverviewMode = true }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView?, u: String?) { CookieManager.getInstance().flush() }
            override fun onReceivedError(v: WebView?, r: WebResourceRequest?, e: WebResourceError?) { if (r?.isForMainFrame == true) Toast.makeText(this@MainActivity, "Сервер недоступен", Toast.LENGTH_LONG).show() }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(v: WebView?, u: String?, m: String?, r: JsResult?): Boolean { AlertDialog.Builder(this@MainActivity).setMessage(m).setPositiveButton("OK") { _, _ -> r?.confirm() }.show(); return true }
            override fun onJsConfirm(v: WebView?, u: String?, m: String?, r: JsResult?): Boolean { AlertDialog.Builder(this@MainActivity).setMessage(m).setPositiveButton("Да") { _, _ -> r?.confirm() }.setNegativeButton("Нет") { _, _ -> r?.cancel() }.show(); return true }
            override fun onShowFileChooser(v: WebView?, f: ValueCallback<Array<Uri>>?, p: FileChooserParams?): Boolean { cb?.onReceiveValue(null); cb = f; pick.launch("image/*"); return true }
        }
        wv.setDownloadListener { url, _, cd, mt, _ ->
            val fn = URLUtil.guessFileName(url, cd, mt).ifBlank { "sd_${System.currentTimeMillis()}.png" }
            val ck = CookieManager.getInstance().getCookie(url) ?: ""
            thread {
                try {
                    val bytes = if (url.startsWith("data:")) Base64.decode(url.substringAfter(","), Base64.DEFAULT)
                    else (URL(url).openConnection() as HttpURLConnection).apply { if (ck.isNotEmpty()) setRequestProperty("Cookie", ck); connectTimeout = 15000; readTimeout = 15000 }.inputStream.use { it.readBytes() }
                    saveGallery(bytes, fn, mt ?: "image/png")
                    runOnUiThread { Toast.makeText(this, "Сохранено в Галерею: $fn", Toast.LENGTH_SHORT).show() }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (wv.canGoBack()) wv.goBack() else finish() } })
        val url = getSharedPreferences("p", 0).getString("u", null)
        if (url.isNullOrBlank()) askUrl(true) else wv.loadUrl(url)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }

    private fun hideBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        }
    }

    private fun saveGallery(bytes: ByteArray, name: String, mime: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/SDWebUI")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: throw Exception("MediaStore error")
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SDWebUI")
            if (!dir.exists()) dir.mkdirs()
            FileOutputStream(File(dir, name)).use { it.write(bytes) }
        }
    }

    private fun askUrl(force: Boolean) {
        val inp = EditText(this).apply { setText(getSharedPreferences("p", 0).getString("u", "http://192.168.0.187:8080")) }
        AlertDialog.Builder(this).setTitle("Адрес SD WebUI").setView(inp).setCancelable(!force).setPositiveButton("OK") { _, _ ->
            var u = inp.text.toString().trim(); if (!u.startsWith("http")) u = "http://$u"; u = u.trimEnd('/')
            getSharedPreferences("p", 0).edit().putString("u", u).apply(); wv.loadUrl(u)
        }.apply { if (!force) setNegativeButton("Отмена", null) }.show()
    }
}