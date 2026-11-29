package com.sphone.os

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.role.RoleManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Base64
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * S Phone OS - əsas ekran (launcher). İnterfeys assets/index.html faylındadır,
 * bu sinif ona telefonun real məlumatlarını və əməliyyatlarını verir.
 * WebView yalnız tətbiqin daxili səhifəsini açır; internet icazəsi yoxdur.
 */
class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var own: OwnBridge
    private val iconCache = ConcurrentHashMap<String, String>()
    private var torchId: String? = null
    @Volatile private var torchOn = false
    @Volatile private var insetTop = 0
    @Volatile private var insetBottom = 0
    /** Kamera kəsimi (dp): mərkəz x, alt kənar, en, hündürlük */
    @Volatile private var cutoutBox: IntArray? = null

    private val cameraManager by lazy { getSystemService(Context.CAMERA_SERVICE) as CameraManager }
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchId) {
                torchOn = enabled
                js("onTorch", "$enabled")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        torchId = findTorch()
        Notify.channels(this)

        web = WebView(this)
        web.setBackgroundColor(Color.rgb(246, 247, 246))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowContentAccess = false
        web.settings.textZoom = 100
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.setOnLongClickListener { true }
        web.webViewClient = object : WebViewClient() {
            // Heç bir xarici səhifə açılmır
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                recreate()
                return true
            }
        }
        web.addJavascriptInterface(Bridge(), "Android")
        web.addJavascriptInterface(SystemBridge(this), "Sys")
        own = OwnBridge(this) { function, args -> js(function, args) }
        web.addJavascriptInterface(own, "Own")
        setContentView(web)
        applyEdgeToEdge()
        hideSystemStatusBar()
        web.loadUrl("file:///android_asset/index.html")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemStatusBar()
            // Sistem pəncərəsi bağlananda menyu və ayarlar təzə dəyərləri göstərir
            js("onFocusBack")
        }
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        ChargeService.start(this)
        cameraManager.registerTorchCallback(torchCallback, null)
        js("onResumeApp")
    }

    override fun onPause() {
        own.pause()
        cameraManager.unregisterTorchCallback(torchCallback)
        web.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        own.close()
        web.destroy()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != 8 && requestCode != 9 && requestCode != OwnBridge.REQUEST) return
        // İcazə pəncərəsi əvvəl rədd edilibsə, Android onu yenidən göstərmir
        if (grantResults.none { it == PackageManager.PERMISSION_GRANTED } &&
            permissions.isNotEmpty() && !shouldShowRequestPermissionRationale(permissions[0])
        ) {
            toast("İcazəni tətbiq məlumatı → İcazələr bölməsindən verin")
        }
        js(if (requestCode == OwnBridge.REQUEST) "onPerms" else "onResumeApp")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == OwnBridge.DELETE && resultCode == RESULT_OK) js("onMediaChanged")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) js("goHome")
        // Kameradakı kiçik şəkil S Phone Qalereyasını açır
        if (intent.getStringExtra(OPEN) == "gallery") js("openOwn", "'gallery'")
    }

    // Əsas ekran olduğu üçün "geri" tətbiqi bağlamır
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        js("onBack")
    }

    private fun applyEdgeToEdge() {
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val id = resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) insetTop = (resources.getDimensionPixelSize(id) / resources.displayMetrics.density).toInt()
            return
        }
        window.setDecorFitsSystemWindows(false)
        web.setOnApplyWindowInsetsListener { _, insets ->
            // Sistem status barı gizlidir, amma onun hündürlüyü qədər yer saxlanılır
            val top = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
            val cutout = insets.getInsets(WindowInsets.Type.displayCutout()).top
            val navigation = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            val keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom
            val density = resources.displayMetrics.density
            insetTop = (maxOf(top, cutout) / density).toInt()
            insetBottom = (maxOf(navigation, keyboard) / density).toInt()
            js("onInsets", "$insetTop,$insetBottom,${Gestures.system(this)}")
            val rect = insets.displayCutout?.boundingRectTop
            if (rect != null && !rect.isEmpty) {
                val box = intArrayOf(
                    (rect.exactCenterX() / density).toInt(), (rect.bottom / density).toInt(),
                    (rect.width() / density).toInt(), (rect.height() / density).toInt()
                )
                cutoutBox = box
                js("onCutout", box.joinToString(","))
            }
            WindowInsets.CONSUMED
        }
    }

    /** Əsas ekranda sistem status barı gizlədilir; yuxarıdan sürüşdürəndə müvəqqəti görünür */
    private fun hideSystemStatusBar() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(WindowInsets.Type.statusBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun js(function: String, args: String = "") {
        runOnUiThread {
            if (::web.isInitialized) web.evaluateJavascript("window.$function && window.$function($args)", null)
        }
    }

    // ---------------- Telefon məlumatları ----------------

    /** Status bar üçün: batareya, şəbəkə, siqnal gücü, təyyarə rejimi */
    private fun collectStatus(): JSONObject {
        val o = JSONObject()

        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (battery != null) {
            val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
            val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            o.put("battery", level * 100 / scale)
            o.put("charging", status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL)
            o.put("temperature", battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0)
            o.put("voltage", battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0))
            o.put("health", battery.getIntExtra(BatteryManager.EXTRA_HEALTH, 0))
        }

        val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
        val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        o.put(
            "network", when {
                caps == null -> "none"
                wifi -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
                else -> "other"
            }
        )
        var wifiLevel = 3
        if (wifi && caps != null && Build.VERSION.SDK_INT >= 29) {
            val dbm = caps.signalStrength
            if (dbm != Int.MIN_VALUE) wifiLevel = if (dbm >= -60) 3 else if (dbm >= -72) 2 else 1
        }
        o.put("wifiLevel", wifiLevel)

        // -1: siqnal göstərilmir (SIM yoxdur və ya məlumat əlçatan deyil)
        var signal = -1
        var netType = ""
        try {
            var telephony = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            // İki SIM olanda mobil internet üçün seçilmiş kart oxunur
            val dataSim = SubscriptionManager.getDefaultDataSubscriptionId()
            if (dataSim != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                telephony = telephony.createForSubscriptionId(dataSim)
            }
            if (Build.VERSION.SDK_INT >= 28 && telephony.simState == TelephonyManager.SIM_STATE_READY) {
                signal = telephony.signalStrength?.level ?: 0
            }
            if (canReadNetworkType()) netType = networkTypeName(telephony.dataNetworkType)
        } catch (e: Exception) {
            // Bəzi telefonlar bu məlumatı vermir; status barda sadəcə göstərilmir
        }
        o.put("signal", signal)
        o.put("netType", netType)
        o.put("airplane", Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1)
        return o
    }

    /** Android 13+ icazəni özü verir, köhnə versiyalarda istifadəçi təsdiq etməlidir */
    private fun phonePermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_BASIC_PHONE_STATE
        else Manifest.permission.READ_PHONE_STATE

    private fun canReadNetworkType(): Boolean =
        checkSelfPermission(phonePermission()) == PackageManager.PERMISSION_GRANTED

    private fun networkTypeName(type: Int): String = when (type) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G"
        TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
        TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA, TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_TD_SCDMA,
        TelephonyManager.NETWORK_TYPE_EVDO_0, TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_EVDO_B, TelephonyManager.NETWORK_TYPE_EHRPD -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE -> "E"
        TelephonyManager.NETWORK_TYPE_GPRS, TelephonyManager.NETWORK_TYPE_GSM,
        TelephonyManager.NETWORK_TYPE_CDMA, TelephonyManager.NETWORK_TYPE_1xRTT -> "2G"
        else -> ""
    }

    private fun collectStats(): JSONObject {
        val o = collectStatus()

        val memory = ActivityManager.MemoryInfo()
        (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        o.put("ramTotal", memory.totalMem).put("ramFree", memory.availMem).put("lowMemory", memory.lowMemory)

        var diskTotal: Long
        var diskFree: Long
        try {
            val storage = getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
            diskTotal = storage.getTotalBytes(StorageManager.UUID_DEFAULT)
            diskFree = storage.getFreeBytes(StorageManager.UUID_DEFAULT)
        } catch (e: Exception) {
            val fs = StatFs(Environment.getDataDirectory().path)
            diskTotal = fs.totalBytes
            diskFree = fs.availableBytes
        }
        o.put("diskTotal", diskTotal).put("diskFree", diskFree)

        o.put("manufacturer", Build.MANUFACTURER)
        o.put("model", Build.MODEL)
        o.put("android", Build.VERSION.RELEASE)
        o.put("sdk", Build.VERSION.SDK_INT)
        o.put("patch", Build.VERSION.SECURITY_PATCH)
        o.put("cores", Runtime.getRuntime().availableProcessors())
        o.put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "")
        o.put("chip", if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE)

        @Suppress("DEPRECATION")
        val display = windowManager.defaultDisplay
        o.put("screenWidth", display.mode.physicalWidth)
        o.put("screenHeight", display.mode.physicalHeight)
        o.put("refresh", Math.round(display.refreshRate))

        o.put("sensors", (getSystemService(Context.SENSOR_SERVICE) as SensorManager).getSensorList(Sensor.TYPE_ALL).size)
        o.put("uptime", SystemClock.elapsedRealtime() / 1000)

        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        o.put("volume", audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
        o.put("hasTorch", torchId != null).put("torch", torchOn)
        o.put("isHome", isHome())
        return o
    }

    // ---------------- Tətbiqlər ----------------

    private fun listApps(): JSONArray {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val collator = Collator.getInstance(Locale("az"))
        val apps = packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map {
                val flags = it.activityInfo.applicationInfo.flags
                Triple(
                    ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString(),
                    it.loadLabel(packageManager).toString(),
                    flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                )
            }
            .sortedWith(Comparator { a, b -> collator.compare(a.second, b.second) })
        val result = JSONArray()
        apps.forEach { result.put(JSONObject().put("id", it.first).put("name", it.second).put("system", it.third)) }
        return result
    }

    /** Dock üçün ilkin tətbiqlər: zəng, mesaj, brauzer, kamera */
    private fun defaultApps(): JSONArray {
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        )
        val result = JSONArray()
        intents.forEach { intent ->
            packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName?.let { result.put(it) }
        }
        return result
    }

    private fun renderIcon(id: String): String {
        val component = ComponentName.unflattenFromString(id) ?: return ""
        return try {
            val icon = packageManager.getActivityIcon(component)
            val size = 168
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            if (icon is AdaptiveIconDrawable) {
                // Android formasını tətbiq etmədən tam kvadrat çəkilir, künclər interfeysdə yumrulanır
                val extra = size / 4
                listOfNotNull(icon.background, icon.foreground).forEach {
                    it.setBounds(-extra, -extra, size + extra, size + extra)
                    it.draw(canvas)
                }
            } else {
                canvas.drawColor(Color.rgb(242, 242, 238))
                val pad = size / 10
                icon.setBounds(pad, pad, size - pad, size - pad)
                icon.draw(canvas)
            }
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            ""
        }
    }

    private fun launchApp(id: String) {
        val component = ComponentName.unflattenFromString(id) ?: return
        start(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        )
    }

    private fun showAppInfo(id: String) {
        val component = ComponentName.unflattenFromString(id) ?: return
        start(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", component.packageName, null)
            )
        )
    }

    // ---------------- Sistem əməliyyatları ----------------

    private fun openTarget(target: String) {
        val action = when (target) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "data" -> Settings.ACTION_WIRELESS_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "privacy" -> Settings.ACTION_PRIVACY_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "about" -> Settings.ACTION_DEVICE_INFO_SETTINGS
            "home" -> Settings.ACTION_HOME_SETTINGS
            "camera" -> MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
            "appinfo" -> {
                start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                return
            }
            else -> Settings.ACTION_SETTINGS
        }
        start(Intent(action))
    }

    private fun start(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: Exception) {
            toast("Açıla bilmədi")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun findTorch(): String? = try {
        val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (e: Exception) {
        null
    }

    private fun switchTorch() {
        val id = torchId
        if (id == null) {
            toast("Bu cihazda fənər tapılmadı")
            return
        }
        try {
            cameraManager.setTorchMode(id, !torchOn)
        } catch (e: Exception) {
            toast("Fənər hazırda əlçatan deyil")
        }
    }

    private fun isHome(): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                return roles.isRoleHeld(RoleManager.ROLE_HOME)
            }
        }
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == packageName
    }

    private fun askToBeHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 7)
                    return
                } catch (e: Exception) {
                    // Aşağıdakı ayarlar pəncərəsi açılır
                }
            }
        }
        openTarget("home")
    }

    // ---------------- Ağıllı Köməkçi: istifadə olunmayan tətbiqlər ----------------

    private fun hasUsageAccess(): Boolean {
        val ops = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        } else {
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** İstifadəçinin quraşdırdığı və 30 gündür açılmayan tətbiqlər */
    private fun unusedApps(): JSONArray {
        val result = JSONArray()
        if (!hasUsageAccess()) return result
        val day = 24L * 60 * 60 * 1000
        val now = System.currentTimeMillis()
        val usage = (getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager)
            .queryAndAggregateUsageStats(now - 365 * day, now)
        val storage = getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(intent, 0)
            .distinctBy { it.activityInfo.packageName }
            .forEach { entry ->
                val name = entry.activityInfo.packageName
                val system = entry.activityInfo.applicationInfo.flags and
                    (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                if (system || name == packageName) return@forEach
                try {
                    val installed = packageManager.getPackageInfo(name, 0).firstInstallTime
                    val last = usage[name]?.lastTimeUsed ?: 0L
                    if (now - installed < 30 * day || now - last < 30 * day) return@forEach
                    val size = try {
                        val stats = storage.queryStatsForPackage(StorageManager.UUID_DEFAULT, name, Process.myUserHandle())
                        stats.appBytes + stats.dataBytes
                    } catch (e: Exception) {
                        -1L
                    }
                    result.put(
                        JSONObject()
                            .put("id", ComponentName(name, entry.activityInfo.name).flattenToString())
                            .put("name", entry.loadLabel(packageManager).toString())
                            .put("days", if (last >= installed) (now - last) / day else -1L)
                            .put("size", size)
                    )
                } catch (e: Exception) {
                    // Tətbiq bu arada silinibsə, siyahıya düşmür
                }
            }
        return result
    }

    // ---------------- İnterfeys körpüsü ----------------

    companion object {
        const val OPEN = "open"
    }

    inner class Bridge {
        /** Enerji bölməsi ayrıca tətbiq kimi açılır */
        @JavascriptInterface
        fun openEnergy() {
            runOnUiThread {
                start(Intent(this@MainActivity, EnergyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        @JavascriptInterface
        fun previewCharge() {
            runOnUiThread { start(ChargeActivity.intent(this@MainActivity, true)) }
        }

        /** Menyu rəngi Enerji bölməsində və şarj ekranında da işlənir */
        @JavascriptInterface
        fun setAccent(accent: String, deep: String) {
            val color = Regex("#[0-9a-fA-F]{6}")
            if (color.matches(accent) && color.matches(deep)) {
                Prefs.set(this@MainActivity, "accent", accent)
                Prefs.set(this@MainActivity, "deep", deep)
            }
        }

        @JavascriptInterface
        fun notificationsAllowed(): Boolean =
            getSystemService(NotificationManager::class.java).areNotificationsEnabled()

        @JavascriptInterface
        fun requestNotifications() {
            runOnUiThread {
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9)
                else start(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }
        }

        @JavascriptInterface
        fun sdk(): Int = Build.VERSION.SDK_INT

        @JavascriptInterface
        fun insets(): String {
            val result = JSONObject().put("top", insetTop).put("bottom", insetBottom)
                .put("gesture", Gestures.system(this@MainActivity))
            cutoutBox?.let { box -> result.put("cutout", JSONArray(box.toList())) }
            return result.toString()
        }

        /** Oxu rejimi. Cavab true olarsa filtr bütün ekrana tətbiq edilib */
        @JavascriptInterface
        fun setReading(on: Boolean, percent: Int): Boolean {
            runOnUiThread { ReadingFilter.apply(this@MainActivity, on, percent) }
            return on && Settings.canDrawOverlays(this@MainActivity)
        }

        @JavascriptInterface
        fun canOverlay(): Boolean = Settings.canDrawOverlays(this@MainActivity)

        @JavascriptInterface
        fun requestOverlay() {
            runOnUiThread {
                start(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
            }
        }

        @JavascriptInterface
        fun netTypeAllowed(): Boolean = canReadNetworkType()

        @JavascriptInterface
        fun requestNetType() {
            runOnUiThread { requestPermissions(arrayOf(phonePermission()), 8) }
        }

        @JavascriptInterface
        fun usageAccess(): Boolean = hasUsageAccess()

        @JavascriptInterface
        fun requestUsage() {
            runOnUiThread { start(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        }

        @JavascriptInterface
        fun unused(): String = unusedApps().toString()

        @JavascriptInterface
        fun stats(): String = collectStats().toString()

        @JavascriptInterface
        fun status(): String = collectStatus().toString()

        @JavascriptInterface
        fun apps(): String = listApps().toString()

        @JavascriptInterface
        fun defaults(): String = defaultApps().toString()

        @JavascriptInterface
        fun icon(id: String): String = iconCache.get(id) ?: renderIcon(id).also { iconCache.put(id, it) }

        @JavascriptInterface
        fun launch(id: String) {
            runOnUiThread { launchApp(id) }
        }

        @JavascriptInterface
        fun appInfo(id: String) {
            runOnUiThread { showAppInfo(id) }
        }

        @JavascriptInterface
        fun open(target: String) {
            runOnUiThread { openTarget(target) }
        }

        @JavascriptInterface
        fun toggleTorch() {
            runOnUiThread { switchTorch() }
        }

        @JavascriptInterface
        fun setVolume(percent: Int) {
            try {
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (percent.coerceIn(0, 100) * max + 50) / 100, 0)
            } catch (e: Exception) {
                // "Narahat etməyin" rejimində sistem dəyişikliyi rədd edə bilər
            }
        }

        @JavascriptInterface
        fun requestHome() {
            runOnUiThread { askToBeHome() }
        }

        @JavascriptInterface
        fun haptic() {
            runOnUiThread { web.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        }
    }
}
