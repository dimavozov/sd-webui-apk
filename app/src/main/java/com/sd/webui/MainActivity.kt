package com.sd.webui
import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.net.Uri
import android.os.*
import android.view.*
import android.webkit.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private lateinit var wv: WebView
    private var cb: ValueCallback<Array<Uri>>? = null
    private val pick = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { u -> cb?.onReceiveValue(u.toTypedArray()); cb = null }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val box = FrameLayout(this)
        wv = WebView(this)
        box.addView(wv, FrameLayout.LayoutParams(-1, -1))
        val btn = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_preferences)
            setBackgroundColor(0x99161B22.toInt())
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
        wv.setDownloadListener { url, ua, cd, mt, _ ->
            val fn = URLUtil.guessFileName(url, cd, mt)
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mt); addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: ""); addRequestHeader("User-Agent", ua)
                setNotificationVisibility(1); setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fn)
            }
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            Toast.makeText(this, "Скачивание: $fn", Toast.LENGTH_SHORT).show()
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (wv.canGoBack()) wv.goBack() else finish() } })
        val url = getSharedPreferences("p", 0).getString("u", null)
        if (url.isNullOrBlank()) askUrl(true) else wv.loadUrl(url)
    }

    private fun askUrl(force: Boolean) {
        val inp = EditText(this).apply { setText(getSharedPreferences("p", 0).getString("u", "http://192.168.0.187:8080")) }
        AlertDialog.Builder(this).setTitle("Адрес SD WebUI").setView(inp).setCancelable(!force).setPositiveButton("OK") { _, _ ->
            var u = inp.text.toString().trim(); if (!u.startsWith("http")) u = "http://$u"; u = u.trimEnd('/')
            getSharedPreferences("p", 0).edit().putString("u", u).apply(); wv.loadUrl(u)
        }.apply { if (!force) setNegativeButton("Отмена", null) }.show()
    }
}