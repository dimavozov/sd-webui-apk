package com.sd.webui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.util.Base64
import android.view.*
import android.webkit.*
import android.widget.*
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var wv: WebView
    private var cb: ValueCallback<Array<Uri>>? = null

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val box = FrameLayout(this)
        wv = WebView(this)
        box.addView(wv, FrameLayout.LayoutParams(-1, -1))

        val btn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_preferences)
            setBackgroundColor(0x99161B22.toInt()); alpha = 0.75f
        }
        val lp = FrameLayout.LayoutParams(105, 105).apply { gravity = Gravity.END or Gravity.TOP; topMargin = 220; marginEnd = 16 }
        var dX = 0f; var dY = 0f; var moved = false
        btn.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dX = v.x - e.rawX; dY = v.y - e.rawY; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX + dX - v.x) > 10 || Math.abs(e.rawY + dY - v.y) > 10) moved = true
                    v.x = e.rawX + dX; v.y = e.rawY + dY; true
                }
                MotionEvent.ACTION_UP -> { if (!moved) askUrl(false); true }
                else -> false
            }
        }
        box.addView(btn, lp)
        setContentView(box)

        if (Build.VERSION.SDK_INT in 23..28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 101)
        }
        CookieManager.getInstance().apply { setAcceptCookie(true); setAcceptThirdPartyCookies(wv, true) }
        wv.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; databaseEnabled = true; allowFileAccess = true; allowContentAccess = true; mixedContentMode = 0; useWideViewPort = true; loadWithOverviewMode = true }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView?, u: String?) { CookieManager.getInstance().flush() }
            override fun onReceivedError(v: WebView?, r: WebResourceRequest?, e: WebResourceError?) {
                if (r?.isForMainFrame == true) autoDiscoverServer(silentIfFailed = false)
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(v: WebView?, u: String?, m: String?, r: JsResult?): Boolean { AlertDialog.Builder(this@MainActivity).setMessage(m).setPositiveButton("OK") { _, _ -> r?.confirm() }.show(); return true }
            override fun onJsConfirm(v: WebView?, u: String?, m: String?, r: JsResult?): Boolean { AlertDialog.Builder(this@MainActivity).setMessage(m).setPositiveButton("Да") { _, _ -> r?.confirm() }.setNegativeButton("Нет") { _, _ -> r?.cancel() }.show(); return true }
            override fun onShowFileChooser(v: WebView?, f: ValueCallback<Array<Uri>>?, p: FileChooserParams?): Boolean {
                cb?.onReceiveValue(null); cb = f
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE) }, 102)
                return true
            }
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

        val url = getSharedPreferences("p", 0).getString("u", null)
        if (url.isNullOrBlank()) autoDiscoverServer(silentIfFailed = false) else wv.loadUrl(url)
    }

    private fun getLocalSubnet(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val addrs = interfaces.nextElement().inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: ""
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) return ip.substringBeforeLast(".")
                    }
                }
            }
        } catch (_: Exception) {}
        return "192.168.0"
    }

    private fun autoDiscoverServer(silentIfFailed: Boolean) {
        val dlg = ProgressDialog(this).apply { setMessage("🔍 Поиск SD WebUI сервера в Wi-Fi сети..."); setCancelable(false); show() }
        thread {
            val subnet = getLocalSubnet()
            val found = AtomicReference<String?>(null)
            val pool = Executors.newFixedThreadPool(45)
            val saved = getSharedPreferences("p", 0).getString("u", null)
            val candidates = mutableListOf<String>()
            if (!saved.isNullOrBlank()) candidates.add(saved)
            for (i in 1..254) candidates.add(("http:" + "//$subnet.$i:8080")
            if (subnet != "192.168.0") for (i in 1..254) candidates.add("http://192.168.0.$i:8080")
            if (subnet != "192.168.1") for (i in 1..254) candidates.add("http://192.168.1.$i:8080")

            for (target in candidates.distinct()) {
                pool.submit {
                    if (found.get() != null) return@submit
                    try {
                        val c = (URL("$target/ping").openConnection() as HttpURLConnection).apply { connectTimeout = 450; readTimeout = 450 }
                        if (c.responseCode == 200 && c.inputStream.bufferedReader().readText().contains("SD_WEBUI_OK")) {
                            found.compareAndSet(null, target)
                        }
                    } catch (_: Exception) {}
                }
            }
            pool.shutdown()
            var waited = 0
            while (!pool.isTerminated && found.get() == null && waited < 4500) { Thread.sleep(150); waited += 150 }
            pool.shutdownNow()

            runOnUiThread {
                try { dlg.dismiss() } catch (_: Exception) {}
                val res = found.get()
                if (res != null) {
                    getSharedPreferences("p", 0).edit().putString("u", res).apply()
                    Toast.makeText(this, "Сервер найден: $res", Toast.LENGTH_SHORT).show()
                    wv.loadUrl(res)
                } else if (!silentIfFailed) {
                    Toast.makeText(this, "Сервер не найден автоматически", Toast.LENGTH_SHORT).show()
                    askUrl(true)
                }
            }
        }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (req == 102) { cb?.onReceiveValue(if (res == RESULT_OK && data?.data != null) arrayOf(data.data!!) else null); cb = null }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (wv.canGoBack()) wv.goBack() else super.onBackPressed() }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }

    private fun hideBars() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let {
                    it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            }
        } catch (_: Exception) {}
    }

    private fun saveGallery(bytes: ByteArray, name: String, mime: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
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
        AlertDialog.Builder(this).setTitle("Адрес SD WebUI").setView(inp).setCancelable(!force)
            .setPositiveButton("OK") { _, _ ->
                var u = inp.text.toString().trim(); if (!u.startsWith("http:")) u = ("http:" + "//$u"); u = u.trimEnd('/')
                getSharedPreferences("p", 0).edit().putString("u", u).apply(); wv.loadUrl(u)
            }
            .setNeutralButton("🔍 Найти в сети") { _, _ -> autoDiscoverServer(silentIfFailed = false) }
            .apply { if (!force) setNegativeButton("Отмена", null) }.show()
    }
}
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView?, u: String?) { CookieManager.getInstance().flush() }
            override fun onReceivedError(v: WebView?, r: WebResourceRequest?, e: WebResourceError?) {
                if (r?.isForMainFrame == true) autoDiscoverServer(silentIfFailed = false)
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(v: WebView?, u: String?, m: String?, r: JsResult?): Boolean { AlertDialog.Builder(this@MainActivity).setMessage(m).setPositiveButton("OK") { _, _ -> r?.confirm() }.show(); return true }
            override fun onJsConfirm(v: WebView?, u: String?, m: String?, r: JsResult?): Boolean { AlertDialog.Builder(this@MainActivity).setMessage(m).setPositiveButton("Да") { _, _ -> r?.confirm() }.setNegativeButton("Нет") { _, _ -> r?.cancel() }.show(); return true }
            override fun onShowFileChooser(v: WebView?, f: ValueCallback<Array<Uri>>?, p: FileChooserParams?): Boolean {
                cb?.onReceiveValue(null); cb = f
                startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE) }, 102)
                return true
            }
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

        val url = getSharedPreferences("p", 0).getString("u", null)
        if (url.isNullOrBlank()) autoDiscoverServer(silentIfFailed = false) else wv.loadUrl(url)
    }

    private fun getLocalSubnet(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val addrs = interfaces.nextElement().inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: ""
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) return ip.substringBeforeLast(".")
                    }
                }
            }
        } catch (_: Exception) {}
        return "192.168.0"
    }

    private fun autoDiscoverServer(silentIfFailed: Boolean) {
        val dlg = ProgressDialog(this).apply { setMessage("🔍 Поиск SD WebUI сервера в Wi-Fi сети..."); setCancelable(false); show() }
        thread {
            val subnet = getLocalSubnet()
            val found = AtomicReference<String?>(null)
            val pool = Executors.newFixedThreadPool(45)
            val saved = getSharedPreferences("p", 0).getString("u", null)
            val candidates = mutableListOf<String>()
            if (!saved.isNullOrBlank()) candidates.add(saved)
            for (i in 1..254) candidates.add(("http:" + "//$subnet.$i:8080")
            if (subnet != "192.168.0") for (i in 1..254) candidates.add("http://192.168.0.$i:8080")
            if (subnet != "192.168.1") for (i in 1..254) candidates.add("http://192.168.1.$i:8080")

            for (target in candidates.distinct()) {
                pool.submit {
                    if (found.get() != null) return@submit
                    try {
                        val c = (URL("$target/ping").openConnection() as HttpURLConnection).apply { connectTimeout = 450; readTimeout = 450 }
                        if (c.responseCode == 200 && c.inputStream.bufferedReader().readText().contains("SD_WEBUI_OK")) {
                            found.compareAndSet(null, target)
                        }
                    } catch (_: Exception) {}
                }
            }
            pool.shutdown()
            var waited = 0
            while (!pool.isTerminated && found.get() == null && waited < 4500) { Thread.sleep(150); waited += 150 }
            pool.shutdownNow()

            runOnUiThread {
                try { dlg.dismiss() } catch (_: Exception) {}
                val res = found.get()
                if (res != null) {
                    getSharedPreferences("p", 0).edit().putString("u", res).apply()
                    Toast.makeText(this, "Сервер найден: $res", Toast.LENGTH_SHORT).show()
                    wv.loadUrl(res)
                } else if (!silentIfFailed) {
                    Toast.makeText(this, "Сервер не найден автоматически", Toast.LENGTH_SHORT).show()
                    askUrl(true)
                }
            }
        }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (req == 102) { cb?.onReceiveValue(if (res == RESULT_OK && data?.data != null) arrayOf(data.data!!) else null); cb = null }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (wv.canGoBack()) wv.goBack() else super.onBackPressed() }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideBars() }

    private fun hideBars() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let {
                    it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            }
        } catch (_: Exception) {}
    }

    private fun saveGallery(bytes: ByteArray, name: String, mime: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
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
        AlertDialog.Builder(this).setTitle("Адрес SD WebUI").setView(inp).setCancelable(!force)
            .setPositiveButton("OK") { _, _ ->
                var u = inp.text.toString().trim(); if (!u.startsWith("http:")) u = ("http:" + "//$u"); u = u.trimEnd('/')
                getSharedPreferences("p", 0).edit().putString("u", u).apply(); wv.loadUrl(u)
            }
            .setNeutralButton("🔍 Найти в сети") { _, _ -> autoDiscoverServer(silentIfFailed = false) }
            .apply { if (!force) setNegativeButton("Отмена", null) }.show()
    }
}