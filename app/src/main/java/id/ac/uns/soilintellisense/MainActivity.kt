package id.ac.uns.soilintellisense

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/** Soil-IntelliSense Android: native USB Soil Meter 8-in-1, native screens, and local SQLite data. */
class MainActivity : AppCompatActivity() {
    private enum class Screen { HOME, FARMS, MEASURE, ANALYSIS, DETAIL, COMPARE, SENSOR, HISTORY, REPORT, SETTINGS, ABOUT, HELP }
    private var screen = Screen.HOME
    private var historyFilter = "Semua"
    private lateinit var db: SoilIntelliSenseLocalDb
    private lateinit var usbManager: UsbManager
    private lateinit var rootFrame: FrameLayout
    private lateinit var rawDataLabel: TextView
    private val mainHandler = Handler(Looper.getMainLooper())
    private val usbOpenExecutor = Executors.newSingleThreadExecutor()
    private val usbReadExecutor = Executors.newCachedThreadPool()
    private val usbWriteExecutor = Executors.newCachedThreadPool()
    @Volatile private var usbRxWorkerSession: WchCh34xUsbSession? = null
    @Volatile private var usbPollWorkerSession: WchCh34xUsbSession? = null
    @Volatile private var usbSession: WchCh34xUsbSession? = null
    @Volatile private var activeUsbDeviceId: Int? = null
    @Volatile private var pendingUsbDevice: UsbDevice? = null
    @Volatile private var usbConnected = false // true only after WCH interface is claimed and initialized
    private val usbOpening = AtomicBoolean(false)
    @Volatile private var usbStateMessage = "Belum ada perangkat USB yang terdeteksi."
    @Volatile private var usbDeviceInfo = ""
    @Volatile private var usbLastError = ""
    @Volatile private var usbPollAttempts = 0L
    @Volatile private var usbTxPackets = 0L // successful full poll packets
    @Volatile private var usbTxBytes = 0L
    @Volatile private var usbTxErrors = 0L
    @Volatile private var usbLastTxResult = 0
    @Volatile private var usbReadTimeouts = 0L
    @Volatile private var usbManualPollRequested = false
    @Volatile private var usbRxReads = 0L
    @Volatile private var usbRxBytes = 0L
    @Volatile private var usbValidFrames = 0L
    @Volatile private var usbLastRxElapsed = 0L
    @Volatile private var usbLastTxElapsed = 0L
    @Volatile private var usbLastRxHex = "-"
    @Volatile private var usbBufferedBytes = 0
    @Volatile private var usbDroppedBytes = 0L
    private var rawHex = "Belum ada frame dari USB Soil Meter 8-in-1."
    @Volatile private var lastSensorSample: SoilMeter8In1Protocol.Sample? = null
    @Volatile private var lastSensorStoredElapsed = 0L
    private var sensorLiveLabel: TextView? = null
    private var sensorUsbStatusLabel: TextView? = null
    private var sensorUsbDiagnosticsLabel: TextView? = null
    private var measureUsbStatusLabel: TextView? = null
    private var measureUsbHintLabel: TextView? = null
    private var measureUsbDiagnosticsLabel: TextView? = null
    private val measureUsbValueLabels = linkedMapOf<String, TextView>()
    private val homeSummaryValueLabels = linkedMapOf<String, TextView>()
    private val homeSummaryStatusLabels = linkedMapOf<String, TextView>()
    private val homeSensorValueLabels = linkedMapOf<String, TextView>()
    private var homeDataSourceLabel: TextView? = null
    private var homeCalibrationLabel: TextView? = null
    private var homeEcValueLabel: TextView? = null
    private var homeEcStatusLabel: TextView? = null
    private var homeRecommendationLabel: TextView? = null
    private val homeRefreshTick = object : Runnable {
        override fun run() {
            if (destroyed) return
            if (screen == Screen.HOME) {
                refreshHomeDashboard()
                mainHandler.postDelayed(this, 1_000L)
            }
        }
    }
    @Volatile private var lastSensorReceivedAtElapsed = 0L
    private var destroyed = false

    companion object {
        private const val ACTION_USB_PERMISSION = "id.ac.uns.soilintellisense.USB_PERMISSION.NATIVE"
        private const val GREEN = 0xFF087348.toInt()
        private const val DARK_GREEN = 0xFF075B3B.toInt()
        private const val TEXT = 0xFF15251D.toInt()
        private const val MUTED = 0xFF68766D.toInt()
        private const val BG = 0xFFF4F7F2.toInt()
        private const val BORDER = 0xFFE2EAE3.toInt()
    }

    private val usbPermissionTimeout = Runnable {
        val waiting = pendingUsbDevice
        if (waiting != null && !usbConnected && !usbOpening.get()) {
            pendingUsbDevice = null
            setUsbError("Android belum mengirim hasil izin USB dalam 30 detik. Tekan Hubungkan USB OTG untuk meminta izin dan mencoba ulang.")
        }
    }

    private fun scheduleInitialUsbDiscovery(attempt: Int = 0) {
        if (attempt > 4) return
        mainHandler.postDelayed({
            if (destroyed || usbConnected || usbOpening.get() || pendingUsbDevice != null) return@postDelayed
            val detected = supportedSoilMeterDevices().firstOrNull()
            if (detected != null) {
                setUsbState("Sensor sudah terpasang · VID %04X / PID %04X · mencoba koneksi otomatis…".format(Locale.US, detected.vendorId, detected.productId))
                requestUsbConnection(detected)
            } else {
                scheduleInitialUsbDiscovery(attempt + 1)
            }
        }, if (attempt == 0) 900L else 1_250L)
    }

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_USB_PERMISSION) return
            mainHandler.removeCallbacks(usbPermissionTimeout)
            val device = usbDeviceFromIntent(intent) ?: pendingUsbDevice
            val expected = pendingUsbDevice
            if (device == null || expected == null || device.deviceId != expected.deviceId) {
                pendingUsbDevice = null
                setUsbError("Respons izin USB tidak cocok dengan perangkat yang sedang diminta. Tekan Hubungkan USB OTG untuk mencoba ulang.")
                toast("Respons izin USB tidak cocok. Sambungkan ulang sensor.")
                return
            }
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                setUsbState("Izin Android diberikan · membuka interface CH34x…")
                if (usbOpening.compareAndSet(false, true)) usbOpenExecutor.execute { openUsbDevice(device) }
            } else {
                pendingUsbDevice = null
                setUsbError("Izin akses USB ditolak oleh Android.")
                toast("Izin akses USB ditolak.")
            }
        }
    }

    private val usbEventReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = usbDeviceFromIntent(intent)
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    if (device != null && isSupportedSoilMeter(device)) {
                        setUsbState("Perangkat terdeteksi · VID %04X / PID %04X · meminta izin Android…".format(Locale.US, device.vendorId, device.productId))
                        toast("Soil Meter 8-in-1 terdeteksi. Meminta izin USB Android…")
                        mainHandler.postDelayed({ if (!destroyed && !usbConnected) requestUsbConnection(device) }, 350)
                    } else {
                        setUsbError("Perangkat USB terpasang tetapi VID/PID tidak termasuk Soil Meter 8-in-1 yang dikenali.")
                        toast("Perangkat USB terpasang, tetapi bukan CH34x Soil Meter yang didukung.")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (device != null && (activeUsbDeviceId == device.deviceId || pendingUsbDevice?.deviceId == device.deviceId)) {
                        disconnectUsb()
                        toast("Sensor USB dilepas.")
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = SoilIntelliSenseLocalDb(this)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        registerUsbReceivers()
        window.statusBarColor = DARK_GREEN
        window.navigationBarColor = BG
        if (Build.VERSION.SDK_INT >= 26) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        rootFrame = FrameLayout(this)
        setContentView(rootFrame)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    drawerOpen -> closeDrawer()
                    screen == Screen.HOME -> finish()
                    screen == Screen.DETAIL -> navigate(Screen.ANALYSIS)
                    else -> navigate(Screen.HOME)
                }
            }
        })
        showSplash()
        // The manifest USB_DEVICE_ATTACHED intent launches the app when it was closed;
        // consume that initial intent here as well as handling later onNewIntent calls.
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val attached = usbDeviceFromIntent(intent)
            if (attached != null && isSupportedSoilMeter(attached)) {
                setUsbState("Perangkat terdeteksi saat aplikasi dibuka · memulai koneksi…")
                mainHandler.postDelayed({ if (!destroyed && !usbConnected) requestUsbConnection(attached) }, 700)
            } else {
                scheduleInitialUsbDiscovery()
            }
        } else {
            // Some OTG adapters enumerate slightly after Activity creation; retry cold-start scan.
            scheduleInitialUsbDiscovery()
        }
    }

    private var drawerOpen = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val device = usbDeviceFromIntent(intent)
            if (device != null && isSupportedSoilMeter(device) && !usbConnected) {
                setUsbState("Perangkat terdeteksi melalui Android USB Host · memulai koneksi…")
                requestUsbConnection(device)
            }
        }
    }

    private fun registerUsbReceivers() {
        val permissionFilter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbPermissionReceiver, permissionFilter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(usbPermissionReceiver, permissionFilter)
        val usbFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbEventReceiver, usbFilter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(usbEventReceiver, usbFilter)
    }

    private fun showSplash() {
        rootFrame.removeAllViews()
        val splash = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0F6870.toInt(), 0xFF0B503C.toInt(), 0xFF172B20.toInt()))
        }
        val splashLogo = ImageView(this).apply {
            setImageResource(R.drawable.ic_soil_intellisense_leaf)
            setColorFilter(0xFFFFFFFF.toInt())
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Logo Soil-IntelliSense"
        }
        splash.addView(splashLogo, LinearLayout.LayoutParams(dp(88), dp(88)).apply { gravity = Gravity.CENTER })
        splash.addView(label("Soil-IntelliSense", 34f, 0xFFFFFFFF.toInt(), true).apply { gravity = Gravity.CENTER })
        splash.addView(label("Soil Intelligence", 17f, 0xFFE5F5E9.toInt(), false).apply { gravity = Gravity.CENTER })
        val gap = View(this); splash.addView(gap, LinearLayout.LayoutParams(1, dp(170)))
        splash.addView(label("Tanah Sehat,\nPanen Meningkat", 20f, 0xFFFFFFFF.toInt(), true).apply { gravity = Gravity.CENTER })
        splash.addView(label("v1.5.0 · Native Android", 12f, 0xFFDCECE2.toInt(), false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(42), 0, 0)
        })
        rootFrame.addView(splash, FrameLayout.LayoutParams(-1, -1))
        mainHandler.postDelayed({ if (!destroyed) navigate(Screen.HOME) }, 850)
    }

    private fun navigate(next: Screen) {
        screen = next
        drawerOpen = false
        render()
    }

    private fun render() {
        rootFrame.removeAllViews()
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        page.addView(buildToolbar())
        val scroll = ScrollView(this).apply { isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(18))
        }
        buildScreenBody(body)
        scroll.addView(body)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        if (screen in listOf(Screen.HOME, Screen.FARMS, Screen.MEASURE, Screen.HISTORY, Screen.COMPARE)) {
            page.addView(buildBottomNav())
        }
        rootFrame.addView(page, FrameLayout.LayoutParams(-1, -1))
        mainHandler.removeCallbacks(homeRefreshTick)
        if (screen == Screen.HOME) mainHandler.postDelayed(homeRefreshTick, 1_000L)
    }

    private fun buildToolbar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(8), dp(15), dp(8))
            setBackgroundColor(0xFFFFFFFF.toInt())
            minimumHeight = dp(58)
            elevation = dp(2).toFloat()
        }
        if (screen == Screen.HOME) {
            val logo = ImageView(this).apply { setImageResource(R.drawable.ic_soil_intellisense_leaf); contentDescription = "Logo Soil-IntelliSense" }
            bar.addView(logo, LinearLayout.LayoutParams(dp(32), dp(32)))
            val titleStack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), 0, 0, 0) }
            titleStack.addView(label("Soil-IntelliSense", 20f, TEXT, true))
            titleStack.addView(label("Soil Intelligence", 10f, MUTED, false))
            bar.addView(titleStack, LinearLayout.LayoutParams(0, -2, 1f))
            bar.addView(iconButton("♧", "Notifikasi") { toast("Belum ada notifikasi baru.") })
            bar.addView(iconButton("☰", "Menu") { openDrawer() })
        } else {
            bar.addView(iconButton("‹", "Kembali") { onBackPressedDispatcher.onBackPressed() })
            val title = screenTitle()
            bar.addView(label(title, 18f, TEXT, true), LinearLayout.LayoutParams(0, -2, 1f))
            bar.addView(iconButton("☰", "Menu") { openDrawer() })
        }
        return bar
    }

    private fun buildBottomNav(): View {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(3), dp(6), dp(3), dp(5))
            setBackgroundColor(0xFFFFFFFF.toInt())
            elevation = dp(8).toFloat()
        }
        val items = listOf(Triple("⌂", "Pantau", Screen.HOME), Triple("⚑", "Lahan", Screen.FARMS),
            Triple("◎", "Ukur", Screen.MEASURE), Triple("▤", "Riwayat", Screen.HISTORY))
        items.forEach { (glyph, text, dest) ->
            val active = screen == dest
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(1), dp(2), dp(1))
                setOnClickListener { navigate(dest) }
            }
            if (dest == Screen.MEASURE) {
                val camera = label("◎", 21f, 0xFFFFFFFF.toInt(), true).apply {
                    gravity = Gravity.CENTER
                    background = rounded(intArrayOf(0xFF0C9360.toInt(), GREEN), 20)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                }
                item.addView(camera, LinearLayout.LayoutParams(dp(38), dp(34)))
            } else {
                item.addView(label(glyph, 20f, if (active) GREEN else MUTED, true).apply { gravity = Gravity.CENTER })
            }
            item.addView(label(text, 10f, if (active) GREEN else MUTED, active).apply { gravity = Gravity.CENTER })
            nav.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setOnClickListener { openDrawer() }
        }
        menu.addView(label("☰", 20f, if (drawerOpen) GREEN else MUTED, true).apply { gravity = Gravity.CENTER })
        menu.addView(label("Menu", 10f, MUTED, false).apply { gravity = Gravity.CENTER })
        nav.addView(menu, LinearLayout.LayoutParams(0, -2, 1f))
        return nav
    }

    private fun buildScreenBody(body: LinearLayout) {
        when (screen) {
            Screen.HOME -> renderHome(body)
            Screen.FARMS -> renderFarms(body)
            Screen.MEASURE -> renderMeasure(body)
            Screen.ANALYSIS -> renderAnalysis(body)
            Screen.DETAIL -> renderDetail(body)
            Screen.COMPARE -> renderCompare(body)
            Screen.SENSOR -> renderSensor(body)
            Screen.HISTORY -> renderHistory(body)
            Screen.REPORT -> renderReport(body)
            Screen.SETTINGS -> renderSettings(body)
            Screen.ABOUT -> renderAbout(body)
            Screen.HELP -> renderHelp(body)
        }
    }

    private fun renderHome(body: LinearLayout) {
        homeSummaryValueLabels.clear()
        homeSummaryStatusLabels.clear()
        homeSensorValueLabels.clear()
        homeDataSourceLabel = null
        homeCalibrationLabel = null
        homeEcValueLabel = null
        homeEcStatusLabel = null
        homeRecommendationLabel = null

        val farm = db.activeFarm()
        val hero = FrameLayout(this).apply {
            background = rounded(intArrayOf(0xFF0D7549.toInt(), 0xFF1C9A60.toInt()), 18)
            clipToOutline = true
            minimumHeight = dp(148)
        }
        val image = ImageView(this).apply {
            setImageResource(R.drawable.coconut_banner)
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.72f
        }
        hero.addView(image, FrameLayout.LayoutParams(-1, -1))
        hero.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xF20A683E.toInt(), 0x55307350.toInt(), 0x22307350.toInt()))
        }, FrameLayout.LayoutParams(-1, -1))
        val heroText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(16), dp(14))
        }
        heroText.addView(label("Lahan Aktif", 12f, 0xFFE7F6EB.toInt(), true))
        heroText.addView(label(farm?.name ?: "Belum ada lahan", 18f, 0xFFFFFFFF.toInt(), true))
        heroText.addView(label(if (farm != null) SoilScience.cropLabel(farm.cropCode, db) else "Tambahkan profil kebun untuk memulai", 13f, 0xFFFFFFFF.toInt(), false))
        heroText.addView(label(if (farm != null) "${SoilScience.fmt(farm.areaHa, 2)} ha" else "＋ Tambah Lahan", 26f, 0xFFFFFFFF.toInt(), true))
        hero.addView(heroText, FrameLayout.LayoutParams(dp(220), -1, Gravity.START))
        hero.setOnClickListener { navigate(Screen.FARMS) }
        body.addView(hero)

        addSection(body, "Ringkasan Kondisi Tanah", "Nilai sensor langsung saat USB aktif; data tersimpan saat sensor tidak aktif")
        homeDataSourceLabel = label("Memeriksa sumber data…", 11f, MUTED, true).apply {
            setPadding(dp(4), dp(3), dp(4), dp(8))
        }
        body.addView(homeDataSourceLabel)
        homeCalibrationLabel = label("Status kalibrasi akan ditampilkan bersama data sensor.", 10f, MUTED, false).apply {
            setPadding(dp(4), 0, dp(4), dp(7))
        }
        body.addView(homeCalibrationLabel)

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tileMeta = listOf(
            Triple("🌱", "N", 0xFFE7F6E9.toInt()),
            Triple("🟠", "P", 0xFFFFF1DC.toInt()),
            Triple("🔵", "K", 0xFFE6F0FF.toInt()),
            Triple("🧪", "pH", 0xFFF0E9FF.toInt())
        )
        tileMeta.chunked(2).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { (icon, key, color) ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(13), dp(10), dp(10), dp(10))
                    background = rounded(intArrayOf(color, 0xFFFFFFFF.toInt()), 16)
                }
                val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                top.addView(label(icon, 21f, GREEN, true))
                top.addView(label("  $key", 17f, TEXT, true))
                val status = label("—", 13f, TEXT, true)
                val value = label("—", 11f, MUTED, false)
                homeSummaryStatusLabels[key] = status
                homeSummaryValueLabels[key] = value
                tile.addView(top); tile.addView(status); tile.addView(value)
                val lp = LinearLayout.LayoutParams(0, dp(103), 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                }
                row.addView(tile, lp)
                tile.setOnClickListener { navigate(Screen.ANALYSIS) }
            }
            grid.addView(row)
        }
        body.addView(grid)

        val ecCard = card()
        ecCard.addView(label("≋  EC · Total Ion Terlarut", 15f, 0xFF1876B7.toInt(), true))
        homeEcValueLabel = label("—", 17f, TEXT, true)
        homeEcStatusLabel = label("—", 12f, MUTED, false)
        ecCard.addView(homeEcValueLabel)
        ecCard.addView(homeEcStatusLabel)
        body.addView(ecCard)

        // Suhu, kelembapan, dan fertility ditampilkan eksplisit pada halaman Pantau.
        val sensorCard = card()
        sensorCard.addView(label("Sensor USB 8-in-1", 15f, TEXT, true))
        val sensorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf(
            Triple("Suhu tanah", "Suhu", "°C"),
            Triple("Kelembapan", "Kelembapan", "%"),
            Triple("Fertility meter", "Fertility", "indeks")
        ).forEach { (title, key, unit) ->
            val metric = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(8), dp(5), dp(8))
                background = rounded(intArrayOf(0xFFF1F8F3.toInt(), 0xFFFFFFFF.toInt()), 12)
            }
            metric.addView(label(title, 10f, MUTED, true))
            val value = label("—", 15f, TEXT, true)
            homeSensorValueLabels[key] = value
            metric.addView(value)
            metric.addView(label(unit, 9f, MUTED, false))
            sensorRow.addView(metric, LinearLayout.LayoutParams(0, -2, 1f).apply {
                setMargins(dp(2), dp(4), dp(2), dp(4))
            })
        }
        sensorCard.addView(sensorRow)
        sensorCard.addView(label("Fertility meter adalah indeks dari alat, bukan klasifikasi kesuburan agronomi Soil-IntelliSense.", 10f, MUTED, false))
        sensorCard.addView(actionButton("Sensor & Konektivitas") { navigate(Screen.SENSOR) })
        body.addView(sensorCard)

        val recommendation = card()
        recommendation.addView(label("✓  Rekomendasi Utama", 15f, GREEN, true))
        homeRecommendationLabel = label("—", 12f, TEXT, false)
        recommendation.addView(homeRecommendationLabel)
        recommendation.addView(actionButton("Lihat Analisis & Pupuk") { navigate(Screen.ANALYSIS) })
        body.addView(recommendation)

        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow.addView(actionButton("＋ Ukur Tanah") { navigate(Screen.MEASURE) }, LinearLayout.LayoutParams(0, -2, 1f))
        actionRow.addView(actionButton("Grafik") { navigate(Screen.COMPARE) }, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(actionRow)
        refreshHomeDashboard()
    }

    /**
     * USB values take precedence only while a fresh USB frame is arriving.
     * When USB is connected but silent, do not present a previous SQLite record as live data.
     */
    private fun refreshHomeDashboard() {
        if (screen != Screen.HOME || destroyed) return
        val farm = db.activeFarm()
        val saved = farm?.let { db.latestReading(it.id) }
        val ageMs = if (lastSensorReceivedAtElapsed > 0L)
            (SystemClock.elapsedRealtime() - lastSensorReceivedAtElapsed).coerceAtLeast(0L) else Long.MAX_VALUE
        val liveRaw = if (usbConnected && ageMs <= 5_000L) lastSensorSample else null
        val live = liveRaw?.let { calibratedSample(it) }
        val liveSource = usbConnected
        val display = when {
            live != null -> SoilReading(
                farmId = farm?.id ?: 0L,
                nitrogen = live.n.takeIf { it.isFinite() && it >= 0.0 },
                phosphorus = live.p.takeIf { it.isFinite() && it >= 0.0 },
                potassium = live.k.takeIf { it.isFinite() && it >= 0.0 },
                ph = live.ph.takeIf { it.isFinite() && it in 0.0..14.0 },
                ec = live.ecUs.takeIf { it.isFinite() && it >= 0.0 }, ecUnit = "us",
                moisture = live.moisture.takeIf { it.isFinite() && it >= 0.0 },
                temperature = live.temperature.takeIf { it.isFinite() && it >= 0.0 },
                fertility = live.fertility.takeIf { it.isFinite() && it >= 0.0 },
                source = "usb-live", pMethod = "sensor", kMethod = "sensor", ecMethod = "sensor"
            )
            liveSource -> null // Connected but no fresh frame: hide old database values.
            else -> saved
        }
        val isLive = live != null && display != null
        homeDataSourceLabel?.apply {
            text = when {
                isLive -> "● USB LIVE · data sensor aktual · ${ageMs / 1_000L} detik lalu"
                usbConnected -> "● USB tersambung · menunggu frame baru; data tersimpan tidak ditampilkan sebagai data live"
                saved != null -> "Data tersimpan · ${formatDate(saved.measuredAt)}"
                else -> "Belum ada data pengukuran"
            }
            setTextColor(when { isLive -> GREEN; usbConnected -> 0xFFB36A17.toInt(); else -> MUTED })
        }

        val waitingForUsb = liveSource && live == null
        homeCalibrationLabel?.apply {
            text = when {
                live != null -> live.calibrationNote
                waitingForUsb -> "Kalibrasi belum dapat diterapkan: menunggu frame USB baru."
                saved != null && saved.calibrationApplied.isNotBlank() -> "Kalibrasi tersimpan diterapkan pada: ${saved.calibrationApplied}."
                saved != null -> "Tidak ada koreksi kalibrasi yang tercatat pada pengukuran ini."
                else -> "Belum ada data kalibrasi/pengukuran."
            }
            setTextColor(if (live?.appliedParameters?.isNotEmpty() == true) GREEN else MUTED)
        }
        fun displayValue(value: Double?, digits: Int, suffix: String = ""): String = when {
            value == null -> when { waitingForUsb -> "Menunggu USB"; isLive -> "Tidak valid"; else -> "Belum diukur" }
            !value.isFinite() -> "Tidak valid"
            else -> SoilScience.fmt(value, digits) + suffix
        }
        val n = display?.nitrogen
        val p = display?.phosphorus
        val k = display?.potassium
        val ph = display?.ph
        mapOf(
            "N" to displayValue(n, 1, " mg/kg"),
            "P" to displayValue(p, 1, " mg/kg"),
            "K" to displayValue(k, 1, " mg/kg"),
            "pH" to displayValue(ph, 2)
        ).forEach { (key, text) -> homeSummaryValueLabels[key]?.text = text }
        homeSummaryStatusLabels["N"]?.text = if (n != null) SoilScience.nitrogenClass(n, db).label else if (waitingForUsb) "Menunggu" else "—"
        homeSummaryStatusLabels["P"]?.text = if (p != null) SoilScience.phosphorusClass(p, display?.pMethod ?: "sensor", db).label else if (waitingForUsb) "Menunggu" else "—"
        homeSummaryStatusLabels["K"]?.text = if (k != null) SoilScience.potassiumClass(k, display?.kMethod ?: "sensor", db).label else if (waitingForUsb) "Menunggu" else "—"
        homeSummaryStatusLabels["pH"]?.text = when {
            ph != null -> SoilScience.phClass(ph).label
            waitingForUsb -> "Menunggu"
            live != null -> "Tidak valid"
            else -> "—"
        }

        val ec = display?.ec
        homeEcValueLabel?.text = displayValue(ec, if (display?.ecUnit == "ds") 2 else 0,
            if (display?.ecUnit == "ds") " dS/m" else " µS/cm")
        homeEcStatusLabel?.text = if (display != null && ec != null) SoilScience.ecClass(display, db).label else if (waitingForUsb) "Menunggu data USB" else "—"
        homeSensorValueLabels["Suhu"]?.text = displayValue(display?.temperature, 1)
        homeSensorValueLabels["Kelembapan"]?.text = displayValue(display?.moisture, 1)
        homeSensorValueLabels["Fertility"]?.text = displayValue(display?.fertility, 0)

        homeRecommendationLabel?.text = when {
            waitingForUsb -> "Menunggu data baru dari USB. Data riwayat tidak digunakan sebagai pengganti nilai sensor langsung."
            display == null -> "Belum ada pengukuran. Hubungkan sensor atau masukkan hasil tanah untuk memperoleh analisis dan rekomendasi."
            n != null && p != null &&
                SoilScience.nitrogenClass(n, db).label in listOf("Sangat rendah", "Rendah") &&
                SoilScience.phosphorusClass(p, display?.pMethod ?: "sensor", db).label in listOf("Sangat rendah", "Rendah") ->
                "Periksa kecukupan N dan P berdasarkan nilai ${if (isLive) "sensor langsung" else "pengukuran tersimpan"}. Pastikan kalibrasi dan metode telah sesuai."
            else -> "Hasil ${if (isLive) "sensor langsung" else "pengukuran tersimpan"} siap ditinjau. Periksa rekomendasi sesuai komoditas dan umur tanaman."
        }
    }

    private fun renderFarms(body: LinearLayout) {
        addPageIntro(body, "Daftar Lahan", "Kelola komoditas, umur tanaman, luas, populasi ideal, dan parameter pengapuran.")
        body.addView(actionButton("＋ Tambah Lahan") { showFarmDialog(null) })
        val farms = db.farms()
        if (farms.isEmpty()) addEmpty(body, "Belum ada lahan", "Tambahkan profil lahan sebelum membuat pengukuran.")
        farms.forEach { farm ->
            val c = card()
            c.addView(label(if (farm.active) "● LAHAN AKTIF" else "LAHAN", 10f, if (farm.active) GREEN else MUTED, true))
            c.addView(label(farm.name, 17f, TEXT, true))
            c.addView(label("${SoilScience.cropLabel(farm.cropCode, db)} · umur ${SoilScience.fmt(farm.plantAge, 1)} tahun", 12f, MUTED, false))
            c.addView(label("${SoilScience.fmt(farm.areaHa, 2)} ha · populasi ideal ${SoilScience.fmt(farm.population, 0)} pohon/ha", 12f, MUTED, false))
            val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            buttons.addView(actionButton(if (farm.active) "Terpilih" else "Jadikan Aktif") { db.setActiveFarm(farm.id); render() }, LinearLayout.LayoutParams(0, -2, 1f))
            buttons.addView(actionButton("Edit") { showFarmDialog(farm) }, LinearLayout.LayoutParams(0, -2, 1f))
            buttons.addView(actionButton("Hapus") { confirmDeleteFarm(farm) }, LinearLayout.LayoutParams(0, -2, 1f))
            c.addView(buttons)
            body.addView(c)
        }
    }

    private fun renderMeasure(body: LinearLayout) {
        measureUsbValueLabels.clear()
        measureUsbStatusLabel = null
        measureUsbHintLabel = null

        val farm = db.activeFarm()
        addPageIntro(body, "Pengukuran Tanah", "Pembacaan USB OTG tampil otomatis. Input manual tetap tersedia sebagai alternatif.")

        val connection = card()
        connection.addView(label("Koneksi Soil Meter 8-in-1", 16f, TEXT, true))
        measureUsbStatusLabel = label(usbStateMessage, 13f, if (usbConnected) GREEN else 0xFFB36A17.toInt(), true)
        connection.addView(measureUsbStatusLabel)
        measureUsbDiagnosticsLabel = label(usbDiagnosticsText(), 10f, MUTED, false)
        connection.addView(measureUsbDiagnosticsLabel)
        connection.addView(label(if (farm == null) "Pilih atau buat lahan aktif agar hasil USB dapat disimpan otomatis." else "Lahan aktif: ${farm.name}", 12f, MUTED, false))
        val usbActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val connectButton = actionButton(if (usbConnected) "Putuskan USB" else "Hubungkan USB OTG") {
            if (usbConnected) disconnectUsb() else requestUsbConnection()
        }
        usbActions.addView(connectButton, LinearLayout.LayoutParams(0, -2, 1f))
        usbActions.addView(actionButton("Status sensor") { navigate(Screen.SENSOR) }, LinearLayout.LayoutParams(0, -2, 1f))
        connection.addView(usbActions)
        connection.addView(actionButton("Kirim polling sekarang") { requestImmediateSensorPoll() })
        body.addView(connection)

        val live = card()
        live.addView(label("HASIL SENSOR OTOMATIS", 15f, GREEN, true))
        live.addView(label("Nilai berikut diperbarui setiap kali respons USB diterima. Koreksi kalibrasi aktif diterapkan sebelum nilai ditampilkan.", 11f, MUTED, false))

        fun liveRow(key: String, title: String, unit: String) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(9), dp(8), dp(9))
            }
            val left = label(title, 13f, TEXT, false)
            val value = label("—", 14f, TEXT, true).apply { gravity = Gravity.END }
            measureUsbValueLabels[key] = value
            row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(value)
            if (unit.isNotBlank()) row.addView(label(" $unit", 11f, MUTED, false))
            live.addView(row)
            live.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, dp(1)))
        }
        liveRow("N", "N tersedia", "mg/kg")
        liveRow("P", "P tersedia", "mg/kg")
        liveRow("K", "K tersedia", "mg/kg")
        liveRow("pH", "pH tanah", "")
        liveRow("EC_µS/cm", "EC / konduktivitas", "µS/cm")
        liveRow("Suhu", "Suhu tanah", "°C")
        liveRow("Kelembapan", "Kelembapan / AWC*", "%")
        liveRow("Fertility", "Fertility (indeks meter)", "")
        measureUsbHintLabel = label("Menunggu frame dari sensor. Pastikan izin USB diberikan dan meter mengirim respons.", 11f, MUTED, false)
        measureUsbHintLabel?.setPadding(0, dp(10), 0, dp(2))
        live.addView(measureUsbHintLabel)
        live.addView(label("*Kelembapan menjadi AWC 0–100% hanya setelah kalibrasi PWP–FC tersimpan. N dibaca sebagai N-tersedia.", 10f, MUTED, false))
        live.addView(actionButton("Simpan pembacaan USB sekarang") {
            val sample = lastSensorSample
            when {
                farm == null -> toast("Pilih lahan aktif terlebih dahulu.")
                !usbConnected || sample == null -> toast("Belum ada data langsung dari USB Soil Meter.")
                !calibratedSample(sample).valid -> toast(calibratedSample(sample).calibrationNote)
                persistUsbSample(sample, force = true) -> toast("Pembacaan USB berhasil disimpan ke riwayat ${farm.name}.")
                else -> toast("Pembacaan USB belum dapat disimpan.")
            }
        })
        live.addView(label("Penyimpanan otomatis: satu rekaman per menit selama USB aktif dan lahan sudah dipilih. Nilai pada tabel tetap diperbarui pada setiap respons sensor.", 10f, MUTED, false))
        body.addView(live)

        val manual = card()
        manual.addView(label("INPUT MANUAL / LABORATORIUM", 15f, TEXT, true))
        manual.addView(label("Gunakan hanya bila pembacaan USB tidak tersedia atau Anda memasukkan hasil analisis laboratorium. Metode P dan K tetap harus dipilih.", 11f, MUTED, false))
        manual.addView(actionButton("＋ Masukkan Data Manual") {
            if (farm == null) toast("Tambahkan lahan terlebih dahulu.") else showMeasurementDialog()
        })
        body.addView(manual)

        val latest = farm?.let { db.latestReading(it.id) }
        if (latest != null) {
            val saved = card()
            saved.addView(label("PENGUKURAN TERSIMPAN TERAKHIR", 14f, GREEN, true))
            saved.addView(label(formatDate(latest.measuredAt), 11f, MUTED, false))
            parameterRow(saved, "N tersedia", "${SoilScience.fmt(latest.nitrogen)} mg/kg", latest.source)
            parameterRow(saved, "P tersedia", "${SoilScience.fmt(latest.phosphorus)} mg/kg", "")
            parameterRow(saved, "K tersedia", "${SoilScience.fmt(latest.potassium)} mg/kg", "")
            parameterRow(saved, "pH", SoilScience.fmt(latest.ph, 2), if (latest.ph != null && latest.ph !in 0.0..14.0) "Tidak valid" else "")
            parameterRow(saved, "EC", "${SoilScience.fmt(latest.ec)} ${if (latest.ecUnit == "ds") "dS/m" else "µS/cm"}", "")
            parameterRow(saved, "Suhu tanah", "${SoilScience.fmt(latest.temperature, 1)} °C", "")
            parameterRow(saved, "Kelembapan tanah", "${SoilScience.fmt(latest.moisture, 1)} %", "")
            parameterRow(saved, "Fertility meter", SoilScience.fmt(latest.fertility, 0), "Indeks alat")
            if (latest.calibrationApplied.isNotBlank()) {
                saved.addView(label("Kalibrasi diterapkan: ${latest.calibrationApplied}", 10f, GREEN, false))
            } else {
                saved.addView(label("Tidak ada koreksi kalibrasi yang tercatat pada rekaman ini.", 10f, MUTED, false))
            }
            body.addView(saved)
        }

        val liveSample = currentLiveSample()
        updateMeasureLiveValues(liveSample)
    }

    private fun updateMeasureLiveValues(sample: SoilMeter8In1Protocol.Sample?) {
        if (sample == null) {
            measureUsbValueLabels.values.forEach { it.text = "—" }
            measureUsbStatusLabel?.text = usbStateMessage
            measureUsbStatusLabel?.setTextColor(if (usbConnected) GREEN else 0xFFB36A17.toInt())
            measureUsbHintLabel?.text = if (usbConnected) "Port USB aktif, tetapi belum ada frame data yang valid. Lihat TX/RX dan diagnostik di atas untuk mengetahui apakah sensor membalas perintah polling." else "Belum ada data sensor live. Nilai tersimpan terakhir, bila ada, ditampilkan pada kartu terpisah di bawah."
            measureUsbDiagnosticsLabel?.text = usbDiagnosticsText()
            return
        }
        val value = calibratedSample(sample)
        val display = mapOf(
            "N" to SoilScience.fmt(value.n, 1),
            "P" to SoilScience.fmt(value.p, 1),
            "K" to SoilScience.fmt(value.k, 1),
            "pH" to SoilScience.fmt(value.ph, 2),
            "EC_µS/cm" to SoilScience.fmt(value.ecUs, 0),
            "Suhu" to SoilScience.fmt(value.temperature, 1),
            "Kelembapan" to SoilScience.fmt(value.moisture, 1),
            "Fertility" to SoilScience.fmt(value.fertility, 0)
        )
        display.forEach { (key, text) -> measureUsbValueLabels[key]?.text = text }
        val age = if (lastSensorReceivedAtElapsed > 0L) ((SystemClock.elapsedRealtime() - lastSensorReceivedAtElapsed) / 1000L).coerceAtLeast(0L) else 0L
        val connectedAndFresh = usbConnected && age <= 5L
        measureUsbStatusLabel?.text = when {
            !usbConnected -> "● USB terputus · sampel live tidak aktif"
            connectedAndFresh -> "● Data sensor live diterima · parameter dikalibrasi sebelum ditampilkan"
            else -> "● Port USB aktif · menunggu frame baru"
        }
        measureUsbStatusLabel?.setTextColor(if (connectedAndFresh) GREEN else 0xFFB36A17.toInt())
        measureUsbHintLabel?.text = if (value.valid) {
            "Frame diterima ${age} detik lalu · ${value.calibrationNote} · pH valid."
        } else {
            "DATA TIDAK VALID · ${value.calibrationNote}"
        }
        measureUsbHintLabel?.setTextColor(if (value.valid) MUTED else 0xFFB36A17.toInt())
        measureUsbDiagnosticsLabel?.text = usbDiagnosticsText()
    }

    private fun renderAnalysis(body: LinearLayout) {
        val farm=db.activeFarm(); val reading=farm?.let{db.latestReading(it.id)}
        addPageIntro(body,"Hasil Analisis Tanah",farm?.let{"${it.name} · ${SoilScience.cropLabel(it.cropCode,db)}"} ?: "Pilih lahan aktif terlebih dahulu.")
        if(farm==null){addEmpty(body,"Belum ada lahan aktif","Buat atau pilih profil lahan.");body.addView(actionButton("Buka Lahan"){navigate(Screen.FARMS)});return}
        if(reading==null){addEmpty(body,"Belum ada data analisis","Input pengukuran tanah untuk menampilkan kelas hara dan rekomendasi.");body.addView(actionButton("Input Pengukuran"){navigate(Screen.MEASURE)});return}
        addSection(body,"Hasil Analisis Tanah","Metode, satuan, dan asal data digunakan saat menentukan kelas")
        val n=SoilScience.nitrogenAssessment(reading,db)
        parameterRow(body,"N tersedia", "${SoilScience.fmt(n.availableMgKg)} mg/kg", "${n.classLabel} · ${n.source}")
        parameterRow(body,"Estimasi N-total", "${SoilScience.fmt(n.estimatedTotalPct,4)} %", "N-tersedia / 0,063 / 10.000; estimasi kerja")
        parameterRow(body,"P tersedia", "${SoilScience.fmt(reading.phosphorus)}", "${SoilScience.phosphorusClass(reading.phosphorus,reading.pMethod,db).label} · ${reading.pMethod}")
        parameterRow(body,"K tersedia", "${SoilScience.fmt(reading.potassium)}", "${SoilScience.potassiumClass(reading.potassium,reading.kMethod,db).label} · ${reading.kMethod}")
        parameterRow(body,"pH",SoilScience.fmt(reading.ph,2),SoilScience.phClass(reading.ph,db).label)
        parameterRow(body,"EC · total ion terlarut","${SoilScience.fmt(reading.ec)} ${if(reading.ecUnit=="ds")"dS/m" else "µS/cm"}",SoilScience.ecClass(reading,db).label)
        parameterRow(body,"Kelembapan / AWC","${SoilScience.fmt(reading.moisture)} %",SoilScience.moistureClass(reading,farm,db).label)
        parameterRow(body,"Fertility meter",SoilScience.fmt(reading.fertility),"Indeks meter terpisah; bukan indeks kesuburan agronomi")
        val rec=SoilScience.recommendation(farm,reading,db)
        addSection(body,"Rekomendasi Pemupukan","Dosis acuan per pohon per tahun; koreksi hanya pada unsur terukur")
        if(rec==null){val c=card();c.addView(label("Tabel SOP tidak tersedia untuk kombinasi umur, fase, dan tipe tanah ini.",13f,MUTED,true));c.addView(label("Tidak dilakukan ekstrapolasi dosis. Verifikasi fase tanaman atau rujukan teknis setempat.",12f,MUTED,false));body.addView(c)}
        else {
            val dose=card();dose.addView(label("Produk SOP setelah koreksi sensor",15f,GREEN,true))
            rec.products.forEach{d->val split=rec.splitsPerYear?.let{"${SoilScience.fmt(d.gramsPerTreeYear/it,1)} g × $it aplikasi"}?:"Jadwal berbasis bulan setelah tanam";val kgHa=d.gramsPerTreeYear*farm.population/1000.0;parameterRow(dose,d.name,"${SoilScience.fmt(d.gramsPerTreeYear,1)} g/pohon/tahun","${SoilScience.fmt(kgHa,1)} kg/ha · ${SoilScience.fmt(kgHa*farm.areaHa,1)} kg total · $split")}
            body.addView(dose)
            val nutrients=card();nutrients.addView(label("Target unsur setelah koreksi",14f,TEXT,true));parameterRow(nutrients,"Nitrogen (N)","${SoilScience.fmt(rec.targetNGrams,1)} g/pohon/tahun","${SoilScience.fmt(rec.targetNGrams*farm.population/1000.0,1)} kg N/ha");parameterRow(nutrients,"Fosfat (P₂O₅)","${SoilScience.fmt(rec.targetP2o5Grams,1)} g/pohon/tahun","${SoilScience.fmt(rec.targetP2o5Grams*farm.population/1000.0,1)} kg P₂O₅/ha");parameterRow(nutrients,"Kalium (K₂O)","${SoilScience.fmt(rec.targetK2oGrams,1)} g/pohon/tahun","${SoilScience.fmt(rec.targetK2oGrams*farm.population/1000.0,1)} kg K₂O/ha");body.addView(nutrients)
            val factors=card();factors.addView(label("Model koreksi dosis",14f,TEXT,true));rec.factors.forEach{f->parameterRow(factors,"${f.element} · ambang ${SoilScience.fmt(f.criticalValue)}","${SoilScience.fmt(f.factor*100,1)}% dosis","Pengurangan ${SoilScience.fmt(f.reductionPct,1)}% · nilai ${SoilScience.fmt(f.sensorValue)}")};factors.addView(label("${rec.note}",11f,MUTED,false));body.addView(factors)
            rec.npkSimulation?.let{sim->val c=card();c.addView(label("Simulasi substitusi NPK ${sim.grade}",14f,TEXT,true));parameterRow(c,"NPK majemuk","${SoilScience.fmt(sim.compoundGramsPerTreeYear,1)} g/pohon/tahun","Simulasi matematika; bukan SOP utama");parameterRow(c,"Sisa Urea","${SoilScience.fmt(sim.residualUrea,1)} g/pohon/tahun","");parameterRow(c,"Sisa SP-36","${SoilScience.fmt(sim.residualSp36,1)} g/pohon/tahun","");parameterRow(c,"Sisa KCl","${SoilScience.fmt(sim.residualKcl,1)} g/pohon/tahun","");c.addView(label(sim.note,11f,MUTED,false));body.addView(c)}
            rec.events.forEach{ev->val c=card();c.addView(label("Jadwal sawit TBM · bulan ke-${ev.monthAfterPlanting}",14f,GREEN,true));ev.products.forEach{parameterRow(c,it.name,"${SoilScience.fmt(it.gramsPerTreeYear,1)} g/pohon","Kejadian TBM")};body.addView(c)}
            rec.lime?.let{lime->val c=card();c.addView(label("Estimasi Dolomit pada Piringan",14f,TEXT,true));parameterRow(c,"Dolomit", "${SoilScience.fmt(lime.kgPerTree,2)} kg/pohon","${SoilScience.fmt(lime.kgPerHa,1)} kg/ha");parameterRow(c,"Kebutuhan seluruh lahan","${SoilScience.fmt(lime.fieldKg,1)} kg","Radius ${SoilScience.fmt(lime.radiusM,2)} m · area ${SoilScience.fmt(lime.areaM2,2)} m²/piringan");c.addView(label(lime.note,11f,MUTED,false));if(rec.sopDolomiteGramsPerTree>0)c.addView(label("Catatan: SOP sawit TBM memuat ${SoilScience.fmt(rec.sopDolomiteGramsPerTree,0)} g/pohon/tahun dolomit terpisah. Jangan jumlahkan dengan estimasi pH tanpa peninjauan untuk mencegah pengapuran ganda.",11f,0xFF9B641F.toInt(),false));body.addView(c)}
            val info=card();info.addView(label("Jadwal dan Cara Aplikasi",15f,GREEN,true));info.addView(label(rec.schedule,12f,TEXT,false));info.addView(label(rec.method,12f,TEXT,false));body.addView(info)
            if(rec.warnings.isNotEmpty()){val w=card();w.addView(label("Peringatan / batas rujukan",14f,0xFF9B641F.toInt(),true));rec.warnings.forEach{w.addView(label("• $it",11f,MUTED,false))};body.addView(w)}
            val source=card();source.addView(label("Sumber referensi",13f,TEXT,true));source.addView(label(rec.source,11f,MUTED,false));body.addView(source)
            body.addView(actionButton("Lihat Detail Lengkap"){navigate(Screen.DETAIL)})
        }
        body.addView(actionButton("Grafik & Perbandingan"){navigate(Screen.COMPARE)})
    }

    private fun renderDetail(body: LinearLayout) {
        val farm=db.activeFarm();val reading=farm?.let{db.latestReading(it.id)}
        if(farm==null||reading==null){addEmpty(body,"Detail belum tersedia","Tambahkan lahan dan pengukuran terlebih dahulu.");return}
        val rec=SoilScience.recommendation(farm,reading,db)
        val banner=ImageView(this).apply{setImageResource(R.drawable.coconut_banner);scaleType=ImageView.ScaleType.CENTER_CROP;background=rounded(intArrayOf(GREEN,0xFF1D8F5F.toInt()),16);clipToOutline=true}
        body.addView(banner,LinearLayout.LayoutParams(-1,dp(132)))
        body.addView(label("${SoilScience.cropLabel(farm.cropCode,db)} · Umur ${SoilScience.fmt(farm.plantAge,1)} tahun",17f,TEXT,true).apply{setPadding(0,dp(12),0,dp(10))})
        val cardDose=card();cardDose.addView(label("✓ Dosis Setelah Koreksi Sensor",15f,GREEN,true))
        if(rec==null)cardDose.addView(label("SOP dosis untuk fase, umur, atau jenis tanah ini tidak tersedia. Aplikasi tidak mengekstrapolasi.",12f,MUTED,false)) else {
            rec.products.forEach{d->val split=rec.splitsPerYear?.let{"${SoilScience.fmt(d.gramsPerTreeYear/it,1)} g × $it aplikasi"}?:"Jadwal berbasis bulan setelah tanam";val kgHa=d.gramsPerTreeYear*farm.population/1000.0;parameterRow(cardDose,d.name,"${SoilScience.fmt(d.gramsPerTreeYear,1)} g/pohon/tahun","${SoilScience.fmt(kgHa,1)} kg/ha · ${SoilScience.fmt(kgHa*farm.areaHa,1)} kg total · $split")}
            rec.events.forEach{ev->cardDose.addView(label("Bulan ke-${ev.monthAfterPlanting}",13f,GREEN,true));ev.products.forEach{parameterRow(cardDose,it.name,"${SoilScience.fmt(it.gramsPerTreeYear,1)} g/pohon","")}}
        }
        body.addView(cardDose)
        rec?.npkSimulation?.let{sim->val c=card();c.addView(label("Substitusi NPK majemuk (simulasi)",14f,TEXT,true));parameterRow(c,sim.grade,"${SoilScience.fmt(sim.compoundGramsPerTreeYear,1)} g/pohon/tahun","Bukan pengganti dosis produk SOP");parameterRow(c,"Sisa pupuk tunggal","Urea ${SoilScience.fmt(sim.residualUrea)} g · SP-36 ${SoilScience.fmt(sim.residualSp36)} g · KCl ${SoilScience.fmt(sim.residualKcl)} g","Setelah NPK");body.addView(c)}
        rec?.factors?.let{fs->val c=card();c.addView(label("Rincian koreksi sensor",14f,TEXT,true));fs.forEach{parameterRow(c,it.element,"Ambang ${SoilScience.fmt(it.criticalValue)} · nilai ${SoilScience.fmt(it.sensorValue)}","Faktor ${SoilScience.fmt(it.factor*100,1)}% · turun ${SoilScience.fmt(it.reductionPct,1)}%")};body.addView(c)}
        addSection(body,"Cara Aplikasi","");val method=card();method.addView(label(rec?.method?:"Metode aplikasi belum tersedia.",13f,TEXT,false));body.addView(method)
        addSection(body,"Frekuensi & Waktu","");val schedule=card();schedule.addView(label(rec?.schedule?:"Belum ada rekomendasi jadwal.",13f,GREEN,true));body.addView(schedule)
        rec?.lime?.let{lime->val c=card();c.addView(label("Kalkulator Dolomit — Area Piringan",14f,TEXT,true));parameterRow(c,"Dosis", "${SoilScience.fmt(lime.kgPerTree,2)} kg/pohon", "${SoilScience.fmt(lime.kgPerHa,1)} kg/ha");parameterRow(c,"Total lahan","${SoilScience.fmt(lime.fieldKg,1)} kg","${SoilScience.fmt(farm.areaHa,2)} ha");parameterRow(c,"Geometri","r=${SoilScience.fmt(lime.radiusM,2)} m","${SoilScience.fmt(lime.areaM2,2)} m²/piringan");parameterRow(c,"Tanah dihitung","${SoilScience.fmt(lime.soilMassKg,1)} kg/piringan","Kedalaman ${SoilScience.fmt(lime.depthCm,0)} cm");parameterRow(c,"Parameter","pH target ${SoilScience.fmt(lime.targetPh,1)}","Buffer ${SoilScience.fmt(lime.bufferCapacity)} · BD ${SoilScience.fmt(lime.bulkDensity)} · CCE ${SoilScience.fmt(lime.cce)}%");c.addView(label(lime.note,11f,MUTED,false));body.addView(c)}
        rec?.warnings?.takeIf{it.isNotEmpty()}?.let{w->val c=card();c.addView(label("Peringatan",14f,0xFF9B641F.toInt(),true));w.forEach { warning -> c.addView(label("• $warning",11f,MUTED,false)) };body.addView(c)}
        rec?.let{val c=card();c.addView(label("Sumber SOP",13f,TEXT,true));c.addView(label(it.source,11f,MUTED,false));body.addView(c)}
        body.addView(actionButton("⇩ Simpan PDF"){saveReportPdf(farm,reading,rec)})
    }

    private fun renderCompare(body: LinearLayout) {
        val farm = db.activeFarm()
        addPageIntro(body, "Grafik & Perbandingan", farm?.name ?: "Pilih lahan aktif")
        val readings = farm?.let { db.readings(it.id, 40).reversed() } ?: emptyList()
        val toggle = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toggle.addView(actionButton("Tren pH") { render() }, LinearLayout.LayoutParams(0, -2, 1f))
        toggle.addView(actionButton("Perbandingan") { navigate(Screen.HISTORY) }, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(toggle)
        val chartCard = card(); chartCard.addView(label("pH Tanah · riwayat pengukuran", 15f, TEXT, true))
        if (readings.isEmpty()) chartCard.addView(label("Belum ada data untuk digrafikkan.", 12f, MUTED, false))
        else chartCard.addView(SoilLineChart(this, readings))
        body.addView(chartCard)
        val recent = readings.lastOrNull()
        val status = card(); status.addView(label("Status Kesuburan", 15f, TEXT, true))
        if (recent == null) status.addView(label("Belum tersedia", 13f, MUTED, false)) else {
            val classes = listOf(SoilScience.nitrogenClass(recent.nitrogen, db).label, SoilScience.phosphorusClass(recent.phosphorus, recent.pMethod, db).label, SoilScience.potassiumClass(recent.potassium, recent.kMethod, db).label)
            status.addView(label("N: ${classes[0]}\nP: ${classes[1]}\nK: ${classes[2]}\npH: ${SoilScience.phClass(recent.ph, db).label}", 13f, TEXT, false))
        }
        body.addView(status)
        body.addView(actionButton("Lihat Riwayat Pengukuran") { navigate(Screen.HISTORY) })
    }

    private fun renderSensor(body: LinearLayout) {
        addPageIntro(body, "Sensor & Konektivitas", "USB OTG · Soil Meter 8-in-1 CH34x · protokol pembacaan dari Soil Detector 1.0.2-2.")
        val sensor = card()
        sensor.addView(label("🔌  USB Soil Meter 8-in-1", 17f, TEXT, true))
        val hasRecentFrame = currentLiveSample() != null
        sensorUsbStatusLabel = label(usbStateMessage, 13f, if (hasRecentFrame) GREEN else 0xFFB36A17.toInt(), true)
        sensor.addView(sensorUsbStatusLabel)
        sensor.addView(label("WCH CH34x native bulk USB · 9600 baud · 8 data bit · tanpa parity · 1 stop bit", 11f, MUTED, false))
        val devices = supportedSoilMeterDevices()
        if (devices.isEmpty()) {
            sensor.addView(label("Belum ada perangkat yang kompatibel. Sambungkan meter melalui kabel USB OTG; Android akan meminta izin akses saat perangkat ditemukan.", 12f, MUTED, false))
        } else {
            devices.forEachIndexed { index, device ->
                val pid = "%04X".format(Locale.US, device.productId)
                val product = try { device.productName?.takeIf { it.isNotBlank() } ?: "USB Soil Meter / CH34x" } catch (_: Exception) { "USB Soil Meter / CH34x" }
                sensor.addView(label("${index + 1}. $product · VID %04X / PID %s · ${device.interfaceCount} interface".format(Locale.US, device.vendorId, pid), 12f, TEXT, true))
            }
        }
        sensor.addView(actionButton(if (usbConnected) "Putuskan Sensor USB" else "Hubungkan Sensor USB") {
            if (usbConnected) disconnectUsb() else requestUsbConnection()
        })
        sensor.addView(actionButton("Kirim polling sekarang") { requestImmediateSensorPoll() })
        sensor.addView(actionButton("Pindai Ulang Perangkat USB") {
            val found = supportedSoilMeterDevices()
            if (found.isEmpty()) setUsbState("Belum terdeteksi perangkat dengan VID/PID Soil Meter 8-in-1.")
            else setUsbState("Ditemukan ${found.size} perangkat USB: " + found.joinToString { "%04X:%04X".format(Locale.US, it.vendorId, it.productId) })
            render()
        })
        sensorUsbDiagnosticsLabel = label(usbDiagnosticsText(), 10f, MUTED, false)
        sensor.addView(sensorUsbDiagnosticsLabel)
        body.addView(sensor)

        val live = card()
        live.addView(label("Pembacaan Sensor Langsung", 15f, TEXT, true))
        sensorLiveLabel = label(sensorSampleSummary(currentLiveSample()), 13f, TEXT, false)
        live.addView(sensorLiveLabel)
        body.addView(live)

        val farm = db.activeFarm()
        val latest = farm?.let { db.latestReading(it.id) }
        val measured = card(); measured.addView(label("Parameter Terakhir Tersimpan", 15f, TEXT, true))
        if (latest == null) {
            measured.addView(label("Belum ada hasil USB yang disimpan. Pilih lahan aktif agar pembacaan sensor masuk ke database lokal.", 12f, MUTED, false))
        } else {
            measured.addView(label("Data terbaru: ${formatDate(latest.measuredAt)} · ${latest.source}", 11f, MUTED, false))
            parameterRow(measured, "N tersedia", "${SoilScience.fmt(latest.nitrogen)} mg/kg", "Data sensor; diinterpretasikan sebagai N-tersedia")
            parameterRow(measured, "P tersedia", "${SoilScience.fmt(latest.phosphorus)} mg/kg", "")
            parameterRow(measured, "K tersedia", "${SoilScience.fmt(latest.potassium)} mg/kg", "")
            parameterRow(measured, "pH", SoilScience.fmt(latest.ph, 1), if (latest.ph != null && latest.ph !in 0.0..14.0) "Tidak valid" else "")
            parameterRow(measured, "EC", "${SoilScience.fmt(latest.ec)} µS/cm", "Pembacaan langsung dari meter")
            parameterRow(measured, "Suhu", "${SoilScience.fmt(latest.temperature, 1)} °C", "")
            parameterRow(measured, "Kelembapan", "${SoilScience.fmt(latest.moisture, 1)} %", "")
            parameterRow(measured, "Fertility (meter)", SoilScience.fmt(latest.fertility), "Field vendor terpisah; bukan kelas kesuburan agronomi")
        }
        body.addView(measured)

        val data = card(); data.addView(label("Diagnostik Frame USB", 15f, TEXT, true))
        rawDataLabel = label(rawHex, 11f, MUTED, false); data.addView(rawDataLabel)
        data.addView(label("Perangkat dikenali otomatis dari VID/PID CH34x. Soil-IntelliSense mengirim perintah polling vendor 48-byte setiap 1 detik dan mengumpulkan payload respons 19-byte sesuai parser APK vendor. Sampel live diperbarui tiap respons; riwayat lokal disimpan maksimal satu kali per menit agar database tidak membengkak.", 11f, MUTED, false))
        body.addView(data)
        body.addView(actionButton("Input Pengukuran Manual") { if (db.activeFarm() == null) toast("Tambahkan lahan dahulu.") else showMeasurementDialog() })
    }

    private data class SensorParameterValue(
        val value: Double,
        val applied: Boolean,
        val status: String
    )

    private data class CalibratedSensorSample(
        val temperature: Double, val moisture: Double, val ecUs: Double, val ph: Double,
        val n: Double, val p: Double, val k: Double, val fertility: Double,
        val calibrated: Boolean, val valid: Boolean, val calibrationNote: String,
        val appliedParameters: List<String>, val skippedCalibrationParameters: List<String>
    )

    /**
     * Apply a calibration only inside the recorded sensor domain and only when the
     * corrected value remains physically admissible. Outside that domain we keep the
     * raw value and expose the reason instead of silently claiming it was calibrated.
     */
    private fun applySensorCalibration(parameter: String, raw: Double): SensorParameterValue {
        val cal = db.calibration(parameter)
            ?: return SensorParameterValue(raw, false, "tanpa kalibrasi")
        if (!cal.enabled) return SensorParameterValue(raw, false, "kalibrasi nonaktif")
        if (!raw.isFinite()) return SensorParameterValue(raw, false, "nilai mentah tidak valid")
        if (raw < cal.minX || raw > cal.maxX) {
            return SensorParameterValue(raw, false, "di luar rentang kalibrasi")
        }
        val transform = CalibrationTransformSpec(
            enabled = cal.enabled, modelType = cal.modelType,
            rawLow = cal.rawLow, valueHigh = cal.valueHigh, rawHigh = cal.rawHigh,
            slope = cal.slope, intercept = cal.intercept, minX = cal.minX, maxX = cal.maxX
        )
        val outcome = SensorCalibrationMath.apply(parameter, raw, transform)
        return if (outcome.applied && outcome.value != null) {
            SensorParameterValue(outcome.value, true, "terkalibrasi")
        } else {
            SensorParameterValue(raw, false, outcome.status)
        }
    }

    private fun calibratedSample(sample: SoilMeter8In1Protocol.Sample): CalibratedSensorSample {
        // The USB meter reports EC in µS/cm. If calibration was entered in dS/m,
        // convert before applying it and convert the corrected result back for storage/display.
        val ecMicroCalibration = db.calibration("EC_µS/cm")
        val ecDsmCalibration = db.calibration("EC_dS/m")
        val ecParameter = when {
            ecMicroCalibration?.enabled == true -> "EC_µS/cm"
            ecDsmCalibration?.enabled == true -> "EC_dS/m"
            ecMicroCalibration != null -> "EC_µS/cm"
            ecDsmCalibration != null -> "EC_dS/m"
            else -> "EC_µS/cm"
        }
        val ecRawInSelectedUnit = if (ecParameter == "EC_dS/m") sample.ecMicroSiemensCm / 1000.0 else sample.ecMicroSiemensCm
        val values = listOf(
            "Suhu" to sample.temperatureC,
            "Kelembapan" to sample.moisturePercent,
            ecParameter to ecRawInSelectedUnit,
            "pH" to sample.ph,
            "N" to sample.nitrogenAvailableMgKg,
            "P" to sample.phosphorusMgKg,
            "K" to sample.potassiumMgKg,
            "Fertility" to sample.fertilityValue
        ).map { (key, raw) -> key to applySensorCalibration(key, raw) }
        val map = values.associate { it.first to it.second.value }
        val appliedParameters = values.filter { it.second.applied }.map { it.first }
        val skippedCalibrationParameters = values.filter {
            it.second.status != "tanpa kalibrasi" && !it.second.applied
        }.map { "${it.first} (${it.second.status})" }
        val wasCalibrated = appliedParameters.isNotEmpty()
        val temp = map["Suhu"] ?: Double.NaN
        val moisture = map["Kelembapan"] ?: Double.NaN
        val ecInSelectedUnit = map[ecParameter] ?: Double.NaN
        val ec = if (ecParameter == "EC_dS/m") ecInSelectedUnit * 1000.0 else ecInSelectedUnit
        val ph = map["pH"] ?: Double.NaN
        val n = map["N"] ?: Double.NaN
        val p = map["P"] ?: Double.NaN
        val k = map["K"] ?: Double.NaN
        val fertility = map["Fertility"] ?: Double.NaN
        val valid = sample.phValid && ph in 0.0..14.0 && listOf(temp, moisture, ec, n, p, k, fertility).all { it.isFinite() && it >= 0.0 }
        val calibrationParts = buildList {
            if (appliedParameters.isNotEmpty()) add("kalibrasi diterapkan: ${appliedParameters.joinToString(", ")}")
            if (skippedCalibrationParameters.isNotEmpty()) add("nilai mentah dipertahankan (${skippedCalibrationParameters.joinToString(", ")})")
            if (appliedParameters.isEmpty() && skippedCalibrationParameters.isEmpty()) add("tidak ada kalibrasi aktif; mengikuti nilai meter")
        }
        val note = calibrationParts.joinToString("; ")
        val statusNote = if (valid) note else "Data tidak valid (pH wajib 0–14 dan semua field sensor harus numerik nonnegatif); $note"
        return CalibratedSensorSample(
            temp, moisture, ec, ph, n, p, k, fertility, wasCalibrated, valid,
            statusNote, appliedParameters, skippedCalibrationParameters
        )
    }

    private fun sensorSampleSummary(sample: SoilMeter8In1Protocol.Sample?): String {
        if (sample == null) return "Menunggu respons sensor. Pastikan sensor terpasang, izin USB diberikan, dan probe berada dalam kondisi pengukuran yang sesuai."
        val value = calibratedSample(sample)
        val validity = if (value.valid) "pH valid" else "DATA TIDAK VALID · ${value.calibrationNote}"
        return listOf(
            "Suhu: ${SoilScience.fmt(value.temperature, 1)} °C",
            "Kelembapan: ${SoilScience.fmt(value.moisture, 1)} %",
            "EC: ${SoilScience.fmt(value.ecUs)} µS/cm",
            "pH: ${SoilScience.fmt(value.ph, 1)} · $validity",
            "N tersedia: ${SoilScience.fmt(value.n)} mg/kg",
            "P tersedia: ${SoilScience.fmt(value.p)} mg/kg",
            "K tersedia: ${SoilScience.fmt(value.k)} mg/kg",
            "Fertility (field meter): ${SoilScience.fmt(value.fertility)}",
            value.calibrationNote
        ).joinToString("\n")
    }

    private fun onSoilMeterSample(sample: SoilMeter8In1Protocol.Sample) {
        lastSensorSample = sample
        lastSensorReceivedAtElapsed = SystemClock.elapsedRealtime()
        val calibrated = calibratedSample(sample)
        val validMessage = if (calibrated.valid) "Frame valid · 8 field terbaca" else "Frame diterima tetapi hasil tidak valid · ${calibrated.calibrationNote}"
        rawHex = "$validMessage\n${sample.rawFrameHex}"
        usbStateMessage = if (calibrated.valid) "DATA LIVE · 8 parameter diterima dan nilai kalibrasi diterapkan sesuai parameter yang aktif." else "Frame diterima tetapi data tidak valid · ${calibrated.calibrationNote}"
        if (calibrated.valid) persistUsbSample(sample, force = false)
        mainHandler.post {
            if (destroyed) return@post
            sensorLiveLabel?.text = sensorSampleSummary(sample)
            if (screen == Screen.SENSOR && ::rawDataLabel.isInitialized) rawDataLabel.text = rawHex
            if (screen == Screen.MEASURE) updateMeasureLiveValues(sample)
            publishUsbDiagnostics()
            if (screen == Screen.HOME) refreshHomeDashboard()
        }
    }

    /** Save the current calibrated USB sample. Automatic mode rate-limits to one record per minute. */
    private fun persistUsbSample(sample: SoilMeter8In1Protocol.Sample, force: Boolean): Boolean {
        val calibrated = calibratedSample(sample)
        if (!calibrated.valid) return false
        val farm = db.activeFarm() ?: return false
        val now = SystemClock.elapsedRealtime()
        if (!force && lastSensorStoredElapsed != 0L && now - lastSensorStoredElapsed < SoilMeter8In1Protocol.HISTORY_INTERVAL_MS) return false
        return try {
            db.saveReading(SoilReading(
                farmId = farm.id,
                nitrogen = calibrated.n,
                phosphorus = calibrated.p,
                potassium = calibrated.k,
                ph = calibrated.ph,
                ec = calibrated.ecUs,
                ecUnit = "us",
                moisture = calibrated.moisture,
                temperature = calibrated.temperature,
                note = listOf(
                    "Respons Soil Detector 1.0.2-2",
                    "Fertility meter=${SoilScience.fmt(calibrated.fertility)}",
                    calibrated.calibrationNote
                ).joinToString(" · "),
                source = if (calibrated.calibrated) "usb-soil-meter-8in1-calibrated" else "usb-soil-meter-8in1",
                fertility = calibrated.fertility,
                rawFrame = sample.rawFrameHex,
                rawSensorValues = org.json.JSONObject().apply {
                    put("Suhu", sample.temperatureC); put("Kelembapan", sample.moisturePercent); put("EC_µS/cm", sample.ecMicroSiemensCm)
                    put("pH", sample.ph); put("N", sample.nitrogenAvailableMgKg); put("P", sample.phosphorusMgKg); put("K", sample.potassiumMgKg); put("Fertility", sample.fertilityValue)
                }.toString(),
                calibrationApplied = calibrated.appliedParameters.joinToString(","),
                pMethod = "sensor", kMethod = "sensor", ecMethod = "sensor"
            ))
            lastSensorStoredElapsed = now
            true
        } catch (error: Exception) {
            android.util.Log.e("SoilIntelliSense", "Unable to persist USB sample", error)
            false
        }
    }

    private fun renderHistory(body: LinearLayout) {
        val farm = db.activeFarm()
        addPageIntro(body, "Riwayat Pengukuran", farm?.name ?: "Semua lahan")
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Semua", "NPK", "pH", "EC").forEach { f ->
            filters.addView(actionButton(if (historyFilter == f) "● $f" else f) { historyFilter = f; render() }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        body.addView(filters)
        val records = db.readings(farm?.id, 250).filter { r -> when (historyFilter) {
            "NPK" -> r.nitrogen != null || r.phosphorus != null || r.potassium != null
            "pH" -> r.ph != null
            "EC" -> r.ec != null
            else -> true
        } }
        if (records.isEmpty()) addEmpty(body, "Belum ada riwayat", "Simpan pengukuran untuk melihat riwayat pada perangkat ini.")
        records.forEach { r ->
            val recordFarm = db.farm(r.farmId)
            val c = card()
            c.addView(label(formatDate(r.measuredAt), 13f, TEXT, true))
            c.addView(label(recordFarm?.name ?: "Lahan dihapus", 11f, MUTED, false))
            c.addView(label("N:${SoilScience.fmt(r.nitrogen)}  P:${SoilScience.fmt(r.phosphorus)}  K:${SoilScience.fmt(r.potassium)}", 12f, TEXT, true))
            c.addView(label("pH:${SoilScience.fmt(r.ph, 2)}  EC:${SoilScience.fmt(r.ec)} ${if (r.ecUnit == "ds") "dS/m" else "µS/cm"}", 12f, MUTED, false))
            c.addView(label(
                "Suhu tanah: ${SoilScience.fmt(r.temperature, 1)} °C  ·  Kelembapan: ${SoilScience.fmt(r.moisture, 1)} %",
                11f, TEXT, false
            ))
            c.addView(label("Fertility meter: ${SoilScience.fmt(r.fertility, 0)} (indeks alat)", 11f, MUTED, false))
            if (r.calibrationApplied.isNotBlank()) {
                c.addView(label("Kalibrasi diterapkan: ${r.calibrationApplied}", 10f, GREEN, false))
            } else if (r.source.contains("usb-soil-meter-8in1")) {
                c.addView(label("Tidak ada parameter yang dikoreksi pada rekaman ini.", 10f, MUTED, false))
            }
            c.addView(label(r.source.uppercase(Locale.ROOT), 9f, GREEN, true))
            body.addView(c)
        }
        body.addView(actionButton("＋ Tambah Pengukuran") { if (farm == null) toast("Pilih lahan dahulu.") else showMeasurementDialog() })
    }

    private fun renderReport(body: LinearLayout) {
        addPageIntro(body, "Laporan", "Laporan hasil analisis, rekomendasi pupuk, dan riwayat pengukuran.")
        val farm = db.activeFarm(); val reading = farm?.let { db.latestReading(it.id) }
        if (farm == null || reading == null) addEmpty(body, "Data laporan belum tersedia", "Pilih lahan dengan hasil pengukuran tersimpan.")
        else {
            body.addView(actionButton("Simpan Laporan PDF") { saveReportPdf(farm, reading, SoilScience.recommendation(farm, reading, db)) })
            body.addView(actionButton("Ekspor Riwayat CSV") { exportCsv() })
        }
        body.addView(actionButton("Buka Riwayat") { navigate(Screen.HISTORY) })
    }

    private fun renderSettings(body: LinearLayout) {
        addPageIntro(body, "Pengaturan", "Kalibrasi sensor, validitas data, serta pengelolaan data lokal.")

        val calibration = card()
        calibration.addView(label("KALIBRASI SENSOR", 15f, TEXT, true))
        calibration.addView(label("Model kalibrasi diterapkan otomatis ke pembacaan USB OTG maupun input manual. Pilih satu parameter dan metode kalibrasi; aplikasi hanya menampilkan kolom yang diperlukan.", 12f, MUTED, false))
        val savedCalibration = db.calibrations()
        if (savedCalibration.isEmpty()) {
            calibration.addView(label("Belum ada parameter yang dikalibrasi.", 12f, MUTED, false))
        }
        savedCalibration.forEach { c ->
            val modelLabel = when (c.modelType) {
                "linear-two-point" -> "Linear dua titik"
                "ph-buffer" -> "Buffer pH"
                "pwp-fc" -> "PWP–FC → AWC"
                "linear-regression" -> "Regresi linear"
                else -> c.modelType
            }
            val entry = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), dp(8), dp(9), dp(8))
                background = rounded(intArrayOf(0xFFF5F8F4.toInt(), 0xFFF5F8F4.toInt()), 10)
            }
            val parameterLabel = when (c.parameter) {
                "N" -> "N tersedia"; "P" -> "P tersedia"; "K" -> "K tersedia"; "pH" -> "pH tanah"
                "EC_µS/cm" -> "EC (µS/cm)"; "EC_dS/m" -> "EC (dS/m)"; "Suhu" -> "Suhu tanah"
                "Kelembapan" -> "Kelembapan tanah"; "Fertility" -> "Fertility meter"
                else -> c.parameter
            }
            entry.addView(label(parameterLabel, 13f, GREEN, true))
            entry.addView(label("$modelLabel · ${if (c.enabled) "aktif" else "nonaktif"}", 11f, TEXT, true))
            entry.addView(label("Rentang sensor: ${SoilScience.fmt(c.minX, 2)} – ${SoilScience.fmt(c.maxX, 2)}", 10f, MUTED, false))
            entry.addView(label("${SoilScience.fmt(c.rawLow, 3)} → ${SoilScience.fmt(c.valueLow, 3)}  |  ${SoilScience.fmt(c.rawHigh, 3)} → ${SoilScience.fmt(c.valueHigh, 3)}", 10f, MUTED, false))
            if (c.rmse != null || c.mae != null || c.bias != null) {
                entry.addView(label("Validasi · RMSE ${SoilScience.fmt(c.rmse, 4)} · MAE ${SoilScience.fmt(c.mae, 4)} · Bias ${SoilScience.fmt(c.bias, 4)}", 10f, MUTED, false))
            }
            val lp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) }
            calibration.addView(entry, lp)
        }
        calibration.addView(actionButton("Atur / Perbarui Kalibrasi") { showCalibrationDialog() })
        body.addView(calibration)

        val data = card()
        data.addView(label("DATABASE & PRIVASI", 15f, TEXT, true))
        data.addView(label("Data lahan, pengukuran, dan kalibrasi tersimpan pada SQLite lokal di perangkat ini. Tidak ada sinkronisasi atau database cloud.", 12f, MUTED, false))
        data.addView(actionButton("Ekspor Riwayat CSV") { exportCsv() })
        body.addView(data)

        val validation = card()
        validation.addView(label("VALIDASI DATA pH", 15f, TEXT, true))
        validation.addView(label("Rentang pH yang diterima adalah 0,00–14,00. Nilai mentah dan nilai setelah kalibrasi di luar rentang ini ditolak dan tidak disimpan sebagai hasil valid.", 12f, MUTED, false))
        body.addView(validation)

        val refs = db.referenceStats()
        val refCard = card()
        refCard.addView(label("DATABASE REFERENSI AGRONOMI", 15f, TEXT, true))
        refs.forEach { (k, v) -> parameterRow(refCard, k, v.toString(), "SQLite lokal") }
        refCard.addView(label("Model: N-tersedia → N-total (fraksi 0,063); klasifikasi metode P/K; EC absolut; koreksi sensor maksimum 30%; substitusi NPK; dolomit piringan; AWC PWP–FC.", 11f, MUTED, false))
        body.addView(refCard)
        body.addView(actionButton("Tentang Aplikasi") { navigate(Screen.ABOUT) })
    }

    private fun renderAbout(body: LinearLayout) {
        addPageIntro(body, "Tentang Soil-IntelliSense", "Soil Intelligence")
        val c = card(); c.addView(label("Soil-IntelliSense Native Android v1.5.0", 18f, GREEN, true)); c.addView(label("Aplikasi pemantauan kondisi tanah, interpretasi kesuburan, rekomendasi pemupukan, dan pencatatan pengukuran.", 13f, TEXT, false)); c.addView(label("Dibangun untuk mendukung pengamatan lapangan dan penyimpanan data lokal.", 12f, MUTED, false)); body.addView(c)
    }

    private fun renderHelp(body: LinearLayout) {
        addPageIntro(body, "Bantuan", "Panduan penggunaan singkat Soil-IntelliSense.")
        listOf(
            "1. Buat profil lahan dan pilih komoditas serta umur tanaman.",
            "2. Hubungkan sensor USB atau masukkan hasil pengukuran yang sudah dikalibrasi.",
            "3. Simpan hasil N, P, K, pH, EC, suhu, dan kelembapan. pH wajib berada pada 0–14.",
            "4. Periksa Analisis & Pupuk. Kelas P/K sensor bersifat indikatif.",
            "5. Buka Detail Rekomendasi untuk metode, dosis, dan jadwal aplikasi.",
            "6. Ekspor laporan/CSV untuk arsip atau analisis lebih lanjut."
        ).forEach { text -> val c = card(); c.addView(label(text, 13f, TEXT, false)); body.addView(c) }
    }

    private fun buildDrawer(): View {
        val overlay = FrameLayout(this).apply { setBackgroundColor(0x77000000) }
        overlay.setOnClickListener { closeDrawer() }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFFFFFFF.toInt())
            elevation = dp(12).toFloat()
            setPadding(dp(16), dp(20), dp(12), dp(12))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(10), dp(8), dp(20)); background = rounded(intArrayOf(0xFF0B8A53.toInt(), 0xFF087348.toInt()), 16) }
        top.addView(label("❧  Soil-IntelliSense", 21f, 0xFFFFFFFF.toInt(), true)); top.addView(label("Native Android · v1.5.0", 11f, 0xFFDDF2E5.toInt(), false)); panel.addView(top)
        val drawerItems = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val items = listOf(
            "⌂" to ("Beranda" to Screen.HOME), "◎" to ("Pengukuran" to Screen.MEASURE),
            "❧" to ("Analisis & Pupuk" to Screen.ANALYSIS), "▥" to ("Perbandingan" to Screen.COMPARE),
            "▤" to ("Laporan" to Screen.REPORT), "♧" to ("Sensor & Konektivitas" to Screen.SENSOR),
            "⚙" to ("Pengaturan & Kalibrasi" to Screen.SETTINGS),
            "ⓘ" to ("Tentang Aplikasi" to Screen.ABOUT), "?" to ("Bantuan" to Screen.HELP)
        )
        items.forEach { (icon, pair) ->
            val (title, destination) = pair
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(11), dp(8), dp(11))
                setBackgroundColor(if (screen == destination) 0xFFE8F5EC.toInt() else 0x00000000)
                setOnClickListener { navigate(destination) }
            }
            row.addView(label(icon, 20f, GREEN, true)); row.addView(label("  $title", 14f, TEXT, true))
            drawerItems.addView(row)
        }
        val drawerScroll = ScrollView(this).apply { isFillViewport = false; addView(drawerItems) }
        panel.addView(drawerScroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val logout = actionButton("↪  Keluar") {
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Keluar dari Soil-IntelliSense?")
                .setMessage("Aplikasi akan ditutup. Data lokal tetap tersimpan pada perangkat.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Keluar") { _, _ -> finish() }
                .show()
        }
        panel.addView(logout)
        val width = minOf(resources.displayMetrics.widthPixels - dp(58), dp(330))
        overlay.addView(panel, FrameLayout.LayoutParams(width, -1, Gravity.START))
        return overlay
    }

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        rootFrame.addView(buildDrawer(), FrameLayout.LayoutParams(-1, -1))
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        if (rootFrame.childCount > 1) rootFrame.removeViewAt(rootFrame.childCount - 1)
    }

    private fun showFarmDialog(existing: FarmRecord?) {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(6), dp(18), 0) }
        fun field(hint: String, value: String = "", numeric: Boolean = false): EditText = EditText(this).apply {
            this.hint = hint; setSingleLine(true); setText(value); textSize = 14f
            if (numeric) inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        fun addField(title: String, view: android.view.View) { container.addView(label(title, 12f, MUTED, true)); container.addView(view) }
        val name = field("Nama lahan", existing?.name ?: "")
        val cropCodes = listOf("coconut_dalam", "coconut_hybrid", "coconut_genjah", "oilpalm", "cocoa", "coffee_arabica", "coffee_robusta", "coffee_liberica", "coffee_excelsa")
        val cropLabels = cropCodes.map { SoilScience.cropLabel(it, db) }
        val cropSpinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, cropLabels) }
        cropSpinner.setSelection(cropCodes.indexOf(existing?.cropCode ?: "coconut_dalam").coerceAtLeast(0))
        val age = field("Umur tanaman (tahun)", existing?.plantAge?.toString() ?: "5", true)
        val area = field("Luas lahan (ha)", existing?.areaHa?.takeIf { it > 0 }?.toString() ?: "", true)
        val phaseOptions = listOf("Belum menghasilkan", "Menghasilkan", "Panen")
        val phaseSpinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, phaseOptions) }
        phaseSpinner.setSelection(phaseOptions.indexOf(existing?.phase ?: "Menghasilkan").coerceAtLeast(0))
        val soilOptions = listOf("Mineral", "Gambut")
        val soilSpinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, soilOptions) }
        soilSpinner.setSelection(if (existing?.soilType == "peat") 1 else 0)
        val npkOptions = listOf("15-15-15", "16-16-16", "12-12-17", "13-6-27", "15-10-12")
        val npkSpinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, npkOptions) }
        npkSpinner.setSelection(npkOptions.indexOf(existing?.npkGrade ?: "15-15-15").coerceAtLeast(0))
        val profile = db.cropProfile(existing?.cropCode ?: "coconut_dalam")
        val population = field("Populasi ideal (pohon/ha)", (existing?.population ?: profile?.population ?: SoilScience.population("coconut_dalam", db)).toString(), true)
        val region = field("Wilayah / zona rekomendasi", existing?.region ?: "Jawa")
        val address = field("Lokasi / alamat kebun", existing?.address ?: "")
        val buffer = field("Buffer capacity (cmolc/kg/pH) · default 1,0 asumsi", (existing?.bufferCapacity ?: 1.0).toString(), true)
        val bd = field("Bobot isi / bulk density (g/cm³) · default 1,2", (existing?.bulkDensity ?: 1.2).toString(), true)
        val depth = field("Kedalaman perlakuan (cm) · default 30", (existing?.limeDepthCm ?: 30.0).toString(), true)
        val radius = field("Radius piringan dolomit (m) · default otomatis menurut umur", (existing?.limeRadiusM ?: SoilScience.limeRadius(existing?.cropCode ?: "coconut_dalam", existing?.plantAge ?: 5.0, db)).toString(), true)
        val cce = field("CCE dolomit (%) · gunakan label/sertifikat", (existing?.dolomiteCce ?: 100.0).toString(), true)
        val notes = field("Catatan tanah, varietas, klon, penaung, produktivitas", existing?.notes ?: "")
        addField("Nama lahan", name); addField("Komoditas", cropSpinner); addField("Umur tanaman", age); addField("Luas lahan", area)
        addField("Fase tanaman", phaseSpinner); addField("Jenis tanah (khusus sawit mineral/gambut)", soilSpinner); addField("Grade NPK untuk simulasi substitusi", npkSpinner)
        addField("Populasi", population); addField("Wilayah", region); addField("Alamat", address)
        addField("Parameter pengapuran piringan", buffer); addField("Bobot isi", bd); addField("Kedalaman tanah", depth); addField("Radius piringan", radius); addField("CCE dolomit", cce); addField("Catatan", notes)
        val scroll = ScrollView(this).apply { addView(container) }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle(if (existing == null) "Tambah Lahan" else "Edit Lahan")
            .setView(scroll).setNegativeButton("Batal", null).setPositiveButton("Simpan", null).create()
        dialog.setOnShowListener {
            dialog.getButton(-1).setOnClickListener {
                fun n(e: EditText): Double? = e.text.toString().trim().replace(',', '.').toDoubleOrNull()
                val farmName = name.text.toString().trim(); val plantAge = n(age); val areaValue = n(area) ?: 0.0
                val code = cropCodes[cropSpinner.selectedItemPosition]
                val pop = n(population) ?: SoilScience.population(code, db)
                val bufferValue = n(buffer) ?: 1.0; val bdValue = n(bd) ?: 1.2; val depthValue = n(depth) ?: 30.0
                val radiusValue = n(radius) ?: SoilScience.limeRadius(code, plantAge ?: 0.0, db); val cceValue = n(cce) ?: 100.0
                if (farmName.isBlank() || plantAge == null || plantAge < 0 || areaValue < 0 || pop <= 0 || bufferValue <= 0 || bdValue <= 0 || depthValue <= 0 || radiusValue <= 0 || cceValue <= 0) {
                    toast("Periksa nama, umur, luas, populasi, serta parameter pengapuran. Nilai harus positif."); return@setOnClickListener
                }
                val farm = FarmRecord(
                    id=existing?.id ?: 0, name=farmName, cropCode=code, cropLabel=SoilScience.cropLabel(code, db), areaHa=areaValue,
                    plantAge=plantAge, soilType=if (soilSpinner.selectedItemPosition == 1) "peat" else "mineral", phase=phaseSpinner.selectedItem.toString(),
                    population=pop, npkGrade=npkSpinner.selectedItem.toString(), bufferCapacity=bufferValue, bulkDensity=bdValue,
                    limeRadiusM=radiusValue, dolomiteCce=cceValue, active=existing?.active ?: db.farms().isEmpty(),
                    region=region.text.toString().trim().ifBlank { "Jawa" }, address=address.text.toString().trim(), notes=notes.text.toString().trim(), limeDepthCm=depthValue
                )
                val id = db.saveFarm(farm); if (db.activeFarm() == null) db.setActiveFarm(id)
                dialog.dismiss(); render()
            }
        }
        dialog.show()
        cropSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                if (existing == null) {
                    val code=cropCodes[position]; population.setText(SoilScience.population(code, db).toString())
                    val currentAge = age.text.toString().trim().replace(',', '.').toDoubleOrNull() ?: 0.0
                    radius.setText(SoilScience.limeRadius(code, currentAge, db).toString())
                }
            }
        }
    }

    private fun confirmDeleteFarm(farm: FarmRecord) {
        androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Hapus lahan?").setMessage("Data pengukuran terkait lahan ${farm.name} juga akan dihapus dari perangkat ini.")
            .setNegativeButton("Batal", null).setPositiveButton("Hapus") { _, _ ->
                db.deleteFarm(farm.id)
                if (db.activeFarm() == null) db.farms().firstOrNull()?.let { db.setActiveFarm(it.id) }
                render()
            }.show()
    }

    private fun showMeasurementDialog() {
        val farm = db.activeFarm() ?: return
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(4), dp(18), 0) }
        fun numberField(title: String, hintText: String = ""): EditText {
            content.addView(label(title, 12f, MUTED, true))
            return EditText(this).apply { hint=hintText; inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED; textSize=14f; content.addView(this) }
        }
        fun spinner(title: String, items: List<String>): Spinner = Spinner(this).also {
            content.addView(label(title, 12f, MUTED, true)); it.adapter=ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items); content.addView(it)
        }
        val n=numberField("N-tersedia (mg/kg)", "Nilai sensor Soil Meter")
        val nTotal=numberField("N-total laboratorium (%) · opsional", "Dipakai bila N sensor tidak tersedia")
        val p=numberField("P tersedia", "mg/kg P")
        val pMethod=spinner("Metode P", listOf("Sensor (indikatif)","Bray I","Bray II","Olsen"))
        val k=numberField("K tersedia", "mg/kg K")
        val kMethod=spinner("Metode K", listOf("Sensor (indikatif)","K-dd / NH₄OAc","HCl 25%"))
        val ph=numberField("pH (0–14)", "Nilai pH")
        val ec=numberField("EC", "Nilai EC")
        val ecUnit=spinner("Satuan EC", listOf("µS/cm","dS/m"))
        val moisture=numberField("Kelembapan / AWC (%) · opsional", "Kalibrasikan PWP–FC terlebih dahulu")
        val temp=numberField("Suhu tanah (°C) · opsional", "Nilai suhu")
        val note=EditText(this).apply { hint="Catatan dan sumber analisis"; textSize=14f; content.addView(this) }
        content.addView(label("Nilai mentah disimpan sebagai metadata. Koreksi kalibrasi diterapkan hanya pada rentang data pelatihan. pH mentah dan terkoreksi wajib 0–14. Sensor P/K adalah proksi dan tidak setara otomatis dengan ekstraksi laboratorium.", 11f, MUTED, false))
        val scroll=ScrollView(this).apply { addView(content) }
        val dialog=androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Input Pengukuran · ${farm.name}").setView(scroll).setNegativeButton("Batal",null).setPositiveButton("Simpan",null).create()
        dialog.setOnShowListener {
            dialog.getButton(-1).setOnClickListener {
                fun raw(e: EditText): Double?=e.text.toString().trim().replace(',','.').takeIf{it.isNotEmpty()}?.toDoubleOrNull()
                val rawMap=linkedMapOf("N" to raw(n),"P" to raw(p),"K" to raw(k),"pH" to raw(ph),"EC_${if(ecUnit.selectedItemPosition==0) "µS/cm" else "dS/m"}" to raw(ec),"Kelembapan" to raw(moisture),"Suhu" to raw(temp))
                val fields=listOf(n,nTotal,p,k,ph,ec,moisture,temp)
                if(fields.any{it.text.isNotBlank() && raw(it)==null}) { toast("Ada nilai yang tidak valid sebagai angka."); return@setOnClickListener }
                val rawPh=raw(ph); if(rawPh!=null && rawPh !in 0.0..14.0) { toast("pH mentah di luar 0–14. Data ditolak."); return@setOnClickListener }
                fun corrected(key:String):Double? { val x=rawMap[key] ?: return null; return SoilScience.applyCalibration(db.calibration(key),x,key) }
                val nValue=corrected("N"); val pValue=corrected("P"); val kValue=corrected("K"); val phValue=corrected("pH")
                val ecKey=rawMap.keys.first{it.startsWith("EC_")}; val ecValue=corrected(ecKey)
                val moistureValue=corrected("Kelembapan"); val temperatureValue=corrected("Suhu")
                if(phValue!=null && phValue !in 0.0..14.0) { toast("pH hasil kalibrasi di luar rentang 0–14. Data ditolak."); return@setOnClickListener }
                val nonNegative=listOf(nValue,pValue,kValue,ecValue,moistureValue)
                if(nonNegative.any{it!=null && (!it.isFinite() || it<0)} || temperatureValue?.let{!it.isFinite() || it !in -40.0..80.0}==true) { toast("Nilai hasil kalibrasi di luar rentang parameter. Periksa model kalibrasi."); return@setOnClickListener }
                val nt=raw(nTotal); if(nt!=null && nt !in 0.0..100.0) { toast("N-total laboratorium harus 0–100%."); return@setOnClickListener }
                val pMethodCode=listOf("sensor","bray1","bray2","olsen")[pMethod.selectedItemPosition]
                val kMethodCode=listOf("sensor","exchangeable","hcl")[kMethod.selectedItemPosition]
                val applied=rawMap.filter{(key,x)->x!=null && SoilScience.applyCalibrationStrict(db.calibration(key),x,key)!=null}.keys
                val calibrated=applied.isNotEmpty()
                val savedRaw=org.json.JSONObject().apply{rawMap.forEach{(k,v)->if(v!=null)put(k,v)}}.toString()
                db.saveReading(SoilReading(
                    farmId=farm.id,nitrogen=nValue,phosphorus=pValue,potassium=kValue,ph=phValue,ec=ecValue,
                    ecUnit=if(ecUnit.selectedItemPosition==0)"us" else "ds",moisture=moistureValue,temperature=temperatureValue,
                    note=listOf(note.text.toString(),if(calibrated)"Kalibrasi dari database lokal diterapkan." else "").filter{it.isNotBlank()}.joinToString(" · ").ifBlank{"Input manual"},
                    source=if(calibrated)"manual-calibrated" else "manual",nitrogenTotalPct=nt,pMethod=pMethodCode,kMethod=kMethodCode,ecMethod="sensor",
                    rawSensorValues=savedRaw,calibrationApplied=applied.joinToString(",")
                ))
                dialog.dismiss(); navigate(Screen.ANALYSIS)
            }
        }
        dialog.show()
    }

    private fun showCalibrationDialog() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(10))
        }
        val parameterOptions = listOf(
            "N" to "N tersedia (mg/kg)",
            "P" to "P tersedia (mg/kg)",
            "K" to "K tersedia (mg/kg)",
            "pH" to "pH tanah",
            "EC_µS/cm" to "EC (µS/cm)",
            "EC_dS/m" to "EC (dS/m)",
            "Suhu" to "Suhu tanah (°C)",
            "Kelembapan" to "Kelembapan tanah (%)",
            "Fertility" to "Fertility meter (indeks)"
        )
        val parameterKeys = parameterOptions.map { it.first }
        val parameter = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, parameterOptions.map { it.second })
        }
        content.addView(label("1. PILIH PARAMETER", 12f, GREEN, true))
        content.addView(parameter)

        val mode = Spinner(this)
        content.addView(label("2. PILIH METODE KALIBRASI", 12f, GREEN, true).apply { setPadding(0, dp(12), 0, dp(3)) })
        content.addView(mode)

        fun fieldGroup(title: String, hint: String, multiline: Boolean = false, textOnly: Boolean = false): Pair<LinearLayout, EditText> {
            val group = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            val caption = label(title, 11f, MUTED, true)
            val input = EditText(this).apply {
                this.hint = hint
                textSize = 14f
                setTextColor(TEXT)
                setHintTextColor(0xFF8A968D.toInt())
                inputType = if (multiline) {
                    android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                } else if (textOnly) {
                    android.text.InputType.TYPE_CLASS_TEXT
                } else {
                    android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
                }
                setPadding(dp(12), dp(9), dp(12), dp(9))
                background = rounded(intArrayOf(0xFFF5F8F5.toInt(), 0xFFF5F8F5.toInt()), 9)
                if (multiline) {
                    minLines = 4
                    gravity = Gravity.TOP or Gravity.START
                } else {
                    setSingleLine(true)
                }
            }
            group.addView(caption)
            group.addView(input, LinearLayout.LayoutParams(-1, if (multiline) dp(104) else dp(46)))
            return group to input
        }

        val linearSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        linearSection.addView(label("3. MASUKKAN DUA PASANG NILAI", 12f, GREEN, true).apply { setPadding(0, dp(12), 0, dp(2)) })
        val (raw1Group, raw1) = fieldGroup("Nilai sensor titik 1", "Contoh: 125")
        val (ref1Group, ref1) = fieldGroup("Nilai referensi titik 1", "Contoh: 100")
        val (raw2Group, raw2) = fieldGroup("Nilai sensor titik 2", "Contoh: 450")
        val (ref2Group, ref2) = fieldGroup("Nilai referensi titik 2", "Contoh: 400")
        listOf(raw1Group, ref1Group, raw2Group, ref2Group).forEach { linearSection.addView(it) }
        content.addView(linearSection)

        val pHSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pHSection.addView(label("3. KALIBRASI DENGAN LARUTAN BUFFER", 12f, GREEN, true).apply { setPadding(0, dp(12), 0, dp(2)) })
        val (phRaw4Group, phRaw4) = fieldGroup("Pembacaan sensor pada buffer pH 4,00", "Masukkan angka yang tampil di meter")
        val (phRawHighGroup, phRawHigh) = fieldGroup("Pembacaan sensor pada buffer kedua", "Masukkan angka yang tampil di meter")
        val (phRefHighGroup, phRefHigh) = fieldGroup("Nilai buffer kedua", "6,86 atau 7,00")
        phRefHigh.setText("7.00")
        listOf(phRaw4Group, phRawHighGroup, phRefHighGroup).forEach { pHSection.addView(it) }
        content.addView(pHSection)

        val awcSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        awcSection.addView(label("3. KALIBRASI KELEMBAPAN TANAH", 12f, GREEN, true).apply { setPadding(0, dp(12), 0, dp(2)) })
        awcSection.addView(label("Lakukan pembacaan pada sampel/titik tanah yang sama. PWP menjadi 0% AWC dan FC menjadi 100% AWC.", 11f, MUTED, false))
        val (pwpGroup, pwpRaw) = fieldGroup("Nilai sensor saat kondisi PWP", "Pembacaan mentah meter pada PWP")
        val (fcGroup, fcRaw) = fieldGroup("Nilai sensor saat kondisi FC", "Pembacaan mentah meter pada FC")
        awcSection.addView(pwpGroup); awcSection.addView(fcGroup)
        content.addView(awcSection)

        val regressionSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        regressionSection.addView(label("3. DATA REGRESI DAN VALIDASI", 12f, GREEN, true).apply { setPadding(0, dp(12), 0, dp(2)) })
        regressionSection.addView(label("Gunakan pasangan sensor,referensi. Data latih minimal 5 baris dan validasi independen minimal 3 baris.", 11f, MUTED, false))
        val (trainGroup, train) = fieldGroup("Data latih (satu pasangan per baris)", "100,98.5\n200,202\n300,298", true)
        val (validationGroup, validation) = fieldGroup("Data validasi independen", "150,151\n250,249\n350,352", true)
        regressionSection.addView(trainGroup); regressionSection.addView(validationGroup)
        content.addView(regressionSection)

        val (noteGroup, note) = fieldGroup("Catatan (opsional)", "Contoh: tanggal, standar, alat referensi", textOnly = true)
        content.addView(noteGroup)
        val info = label("Koreksi hanya berlaku dalam rentang nilai sensor yang digunakan saat kalibrasi. Nilai pH mentah dan hasil koreksi wajib berada pada rentang 0–14.", 10f, MUTED, false)
        info.setPadding(0, dp(10), 0, dp(2))
        content.addView(info)

        val scroll = ScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Kalibrasi Sensor")
            .setView(scroll)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan Kalibrasi", null)
            .create()

        var availableModes: List<Pair<Int, String>> = emptyList()
        fun selectedModeId(): Int = availableModes.getOrNull(mode.selectedItemPosition)?.first ?: 0
        fun updateModeVisibility() {
            val id = selectedModeId()
            linearSection.visibility = if (id == 0) View.VISIBLE else View.GONE
            pHSection.visibility = if (id == 1) View.VISIBLE else View.GONE
            awcSection.visibility = if (id == 2) View.VISIBLE else View.GONE
            regressionSection.visibility = if (id == 3) View.VISIBLE else View.GONE
            noteGroup.visibility = View.VISIBLE
            info.text = when (id) {
                1 -> "Gunakan buffer pH bersertifikat. Buffer pertama ditetapkan pH 4,00; buffer kedua 6,86 atau 7,00. Hasil koreksi pH wajib 0–14."
                2 -> "PWP–FC mengubah pembacaan kelembapan relatif menjadi AWC 0–100%. Gunakan kondisi dan kedalaman sampel yang sebanding."
                3 -> "Regresi dihitung dari data latih; RMSE, MAE, dan bias dilaporkan dari validasi independen. Koreksi dibatasi pada rentang sensor data latih."
                else -> "Koreksi hanya berlaku dalam rentang nilai sensor yang digunakan saat kalibrasi. Untuk pH, nilai mentah dan hasil koreksi wajib 0–14."
            }
        }
        fun setModeOptions(parameterKey: String) {
            availableModes = when (parameterKey) {
                "pH" -> listOf(0 to "Linear dua titik", 1 to "Buffer pH 4,00 + 6,86/7,00", 3 to "Regresi linear + validasi")
                "Kelembapan" -> listOf(0 to "Linear dua titik", 2 to "PWP–FC → AWC 0–100%", 3 to "Regresi linear + validasi")
                else -> listOf(0 to "Linear dua titik", 3 to "Regresi linear + validasi")
            }
            mode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, availableModes.map { it.second })
            mode.setSelection(0)
            updateModeVisibility()
        }

        dialog.setOnShowListener {
            dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.94f).toInt(), (resources.displayMetrics.heightPixels * 0.84f).toInt())
            parameter.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    setModeOptions(parameterKeys[position])
                }
            }
            mode.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) { updateModeVisibility() }
            }
            setModeOptions(parameterKeys[parameter.selectedItemPosition.coerceIn(parameterKeys.indices)])
            dialog.getButton(-1).setOnClickListener {
                fun number(edit: EditText): Double? = edit.text.toString().trim().replace(',', '.').toDoubleOrNull()
                val key = parameterKeys[parameter.selectedItemPosition.coerceIn(parameterKeys.indices)]
                try {
                    when (selectedModeId()) {
                        0 -> {
                            val x1 = number(raw1) ?: throw IllegalArgumentException("Isi nilai sensor titik 1.")
                            val y1 = number(ref1) ?: throw IllegalArgumentException("Isi nilai referensi titik 1.")
                            val x2 = number(raw2) ?: throw IllegalArgumentException("Isi nilai sensor titik 2.")
                            val y2 = number(ref2) ?: throw IllegalArgumentException("Isi nilai referensi titik 2.")
                            require(x1 != x2) { "Nilai sensor titik 1 dan 2 harus berbeda." }
                            if (key == "pH") require(y1 in 0.0..14.0 && y2 in 0.0..14.0) { "Nilai referensi pH wajib berada pada 0–14." }
                            db.saveCalibration(key, x1, y1, x2, y2, "linear-two-point", note.text.toString())
                        }
                        1 -> {
                            val sensor4 = number(phRaw4) ?: throw IllegalArgumentException("Isi pembacaan sensor pada buffer pH 4,00.")
                            val sensorHigh = number(phRawHigh) ?: throw IllegalArgumentException("Isi pembacaan sensor pada buffer kedua.")
                            val refHigh = number(phRefHigh) ?: throw IllegalArgumentException("Isi nilai buffer kedua: 6,86 atau 7,00.")
                            require(refHigh in 6.86..7.0) { "Buffer kedua harus 6,86 atau 7,00." }
                            db.savePhBufferCalibration(sensor4, sensorHigh, refHigh)
                        }
                        2 -> {
                            val rawPwp = number(pwpRaw) ?: throw IllegalArgumentException("Isi pembacaan sensor pada PWP.")
                            val rawFc = number(fcRaw) ?: throw IllegalArgumentException("Isi pembacaan sensor pada FC.")
                            require(rawPwp != rawFc) { "Nilai sensor pada PWP dan FC harus berbeda." }
                            require(rawPwp in 0.0..100.0 && rawFc in 0.0..100.0) { "Nilai kelembapan mentah harus 0–100%." }
                            db.savePwpFcCalibration(rawPwp, rawFc)
                        }
                        3 -> {
                            val tr = parseCalibrationPairs(train.text.toString())
                            val va = parseCalibrationPairs(validation.text.toString())
                            db.saveRegressionCalibration(key, tr, va)
                        }
                    }
                    toast("Kalibrasi $key tersimpan. Nilai USB dan input manual akan dikoreksi otomatis.")
                    dialog.dismiss()
                    render()
                } catch (ex: Exception) {
                    toast(ex.message ?: "Kalibrasi gagal disimpan.")
                }
            }
        }
        dialog.show()
    }

    private fun parseCalibrationPairs(text: String): List<CalibrationPair> = text.lines().mapNotNull { line ->
        val s=line.trim(); if(s.isBlank()) null else { val p=s.split(Regex("[,;\\t ]+")).filter{it.isNotBlank()}; require(p.size==2){"Format data kalibrasi harus sensor,referensi pada setiap baris."}; val x=p[0].replace(',','.').toDoubleOrNull() ?: throw IllegalArgumentException("Nilai sensor tidak valid: ${p[0]}"); val y=p[1].replace(',','.').toDoubleOrNull() ?: throw IllegalArgumentException("Nilai referensi tidak valid: ${p[1]}"); CalibrationPair(x,y) }
    }

    private fun isSupportedSoilMeter(device: UsbDevice): Boolean =
        device.vendorId == SoilMeter8In1Protocol.VENDOR_ID && device.productId in SoilMeter8In1Protocol.PRODUCT_IDS

    private fun supportedSoilMeterDevices(): List<UsbDevice> = try {
        usbManager.deviceList.values.filter { isSupportedSoilMeter(it) }
    } catch (_: Exception) { emptyList() }

    private fun requestUsbConnection(preferredDevice: UsbDevice? = null) {
        if (usbConnected || usbOpening.get() || pendingUsbDevice != null) {
            toast(when {
                usbConnected -> "Port Soil Meter sudah terbuka."
                pendingUsbDevice != null -> "Menunggu persetujuan izin USB Android."
                else -> "Koneksi USB sedang diproses."
            })
            return
        }
        val devices = supportedSoilMeterDevices()
        val device = preferredDevice ?: devices.firstOrNull()
        if (device == null) {
            setUsbError(if (devices.isEmpty()) "USB belum terdeteksi. Periksa OTG, kabel data, dan daya meter." else "Perangkat USB tidak tersedia.")
            toast("Soil Meter 8-in-1 belum terdeteksi oleh Android USB Host.")
            return
        }
        usbDeviceInfo = "VID %04X / PID %04X · %d interface".format(Locale.US, device.vendorId, device.productId, device.interfaceCount)
        if (!usbManager.hasPermission(device)) {
            pendingUsbDevice = device
            setUsbState("Perangkat terdeteksi ($usbDeviceInfo) · menunggu persetujuan izin Android USB.")
            val pendingIntent = PendingIntent.getBroadcast(
                this,
                device.deviceId,
                Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            )
            try {
                usbManager.requestPermission(device, pendingIntent)
                mainHandler.removeCallbacks(usbPermissionTimeout)
                mainHandler.postDelayed(usbPermissionTimeout, 30_000L)
            } catch (e: Exception) {
                mainHandler.removeCallbacks(usbPermissionTimeout)
                pendingUsbDevice = null
                setUsbError("Gagal meminta izin USB: ${e.message ?: "Unknown error"}")
            }
        } else {
            setUsbState("Izin USB sudah ada · membuka interface CH34x ($usbDeviceInfo)…")
            if (usbOpening.compareAndSet(false, true)) usbOpenExecutor.execute { openUsbDevice(device) }
        }
    }

    private fun openUsbDevice(device: UsbDevice) {
        var opened: WchCh34xUsbSession? = null
        try {
            if (destroyed) return
            if (!isSupportedSoilMeter(device)) throw IllegalStateException("VID/PID bukan Soil Meter CH34x yang dikenali.")
            if (!usbManager.hasPermission(device)) throw IllegalStateException("Izin USB Android belum diberikan.")
            usbDeviceInfo = "VID %04X / PID %04X · %d interface".format(Locale.US, device.vendorId, device.productId, device.interfaceCount)
            setUsbState("Izin diberikan · membuka perangkat dan mencari endpoint Bulk IN/OUT…")
            opened = WchCh34xUsbSession.open(usbManager, device)
            if (destroyed) { opened.close(); return }

            // Never carry a sample from the previous USB session into this new connection.
            lastSensorSample = null
            lastSensorReceivedAtElapsed = 0L
            usbPollAttempts = 0L; usbTxPackets = 0L; usbTxBytes = 0L; usbTxErrors = 0L
            usbLastTxResult = 0; usbReadTimeouts = 0L; usbManualPollRequested = false
            usbRxReads = 0L; usbRxBytes = 0L; usbValidFrames = 0L
            usbLastRxElapsed = 0L; usbLastTxElapsed = 0L; usbLastRxHex = "-"; usbBufferedBytes = 0; usbDroppedBytes = 0L
            usbLastError = ""
            usbDeviceInfo = "$usbDeviceInfo · ${opened.interfaceDescription}"
            usbSession = opened
            activeUsbDeviceId = device.deviceId
            pendingUsbDevice = null
            usbConnected = true
            setUsbState("Port CH34x terbuka dan terinisialisasi · mengirim polling vendor 48-byte, 9600 8-N-1.")
            mainHandler.post {
                if (!destroyed) {
                    toast("Port USB Soil Meter terbuka. Menguji komunikasi sensor…")
                    if (screen in listOf(Screen.SENSOR, Screen.MEASURE, Screen.HOME)) render()
                }
            }
            startUsbReading(opened)
        } catch (e: Exception) {
            try { opened?.close() } catch (_: Exception) {}
            pendingUsbDevice = null
            setUsbError("Gagal membuka/inisialisasi CH34x: ${e.message ?: e.javaClass.simpleName}")
            mainHandler.post { if (!destroyed) toast("USB terdeteksi, tetapi port serial gagal dibuka: ${e.message ?: "I/O error"}") }
            disconnectUsb(preserveError = true)
        } finally {
            usbOpening.set(false)
        }
    }

    /**
     * Start two independent workers, matching the vendor application architecture:
     * a 1-second TimerTask writes the 48-byte poll, while a UsbRequest/requestWait
     * reader continuously drains the 20-request IN queue. TX must never wait for RX.
     */
    private fun startUsbReading(session: WchCh34xUsbSession) {
        if (!usbConnected || usbSession !== session || destroyed) return
        usbManualPollRequested = false

        if (usbRxWorkerSession !== session) {
            usbRxWorkerSession = session
            try {
                usbReadExecutor.execute {
                    val accumulator = SoilMeter8In1FrameAccumulator()
                    try {
                        while (usbRxWorkerSession === session && usbConnected && usbSession === session && !destroyed) {
                            val chunk = session.readAsyncChunk()
                            if (chunk == null) {
                                if (usbRxWorkerSession === session && usbConnected && usbSession === session && !destroyed) {
                                    throw java.io.IOException("UsbDeviceConnection.requestWait() mengembalikan null saat sesi masih aktif")
                                }
                                break
                            }
                            if (chunk.isEmpty()) continue
                            usbRxReads++
                            usbRxBytes += chunk.size.toLong()
                            usbLastRxElapsed = SystemClock.elapsedRealtime()
                            usbLastRxHex = chunk.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }.take(520)
                            val frames = accumulator.append(chunk, chunk.size)
                            usbBufferedBytes = accumulator.bufferedBytes()
                            usbDroppedBytes = accumulator.droppedBytes()
                            if (frames.isNotEmpty()) {
                                frames.forEach { frame ->
                                    val sample = SoilMeter8In1Protocol.parseResponse(frame)
                                    if (sample != null) {
                                        usbValidFrames++
                                        onSoilMeterSample(sample)
                                    }
                                }
                                if (usbValidFrames > 0L) {
                                    usbStateMessage = "DATA LIVE · ${usbValidFrames} frame valid · 8 parameter diterima dari UsbRequest."
                                }
                            } else if (usbRxBytes > 0L && usbValidFrames == 0L) {
                                usbStateMessage = "RX ${usbRxBytes} byte diterima melalui UsbRequest, menunggu frame vendor 19-byte."
                            }
                            publishUsbDiagnostics()
                        }
                    } catch (e: Exception) {
                        if (usbConnected && usbSession === session && !destroyed) {
                            usbLastError = "RX UsbRequest/requestWait: ${e.javaClass.simpleName}: ${e.message ?: "I/O error"}"
                            setUsbError("Pembaca USB vendor berhenti: $usbLastError")
                            mainHandler.post { if (!destroyed) toast("Pembacaan USB berhenti: ${e.message ?: "I/O error"}") }
                            disconnectUsb(preserveError = true)
                        }
                    } finally {
                        if (usbRxWorkerSession === session) usbRxWorkerSession = null
                    }
                }
            } catch (e: Exception) {
                usbRxWorkerSession = null
                throw IllegalStateException("Gagal menjalankan reader UsbRequest vendor: ${e.message}", e)
            }
        }

        if (usbPollWorkerSession !== session) {
            usbPollWorkerSession = session
            setUsbState("PORT USB SIAP · antrean RX 20×32 byte aktif · memulai polling vendor 48-byte tiap 1 detik.")
            try {
                usbWriteExecutor.execute {
                    var nextPollAt = 0L // send the first request immediately, exactly like the vendor timer loop
                    try {
                        while (usbPollWorkerSession === session && usbConnected && usbSession === session && !destroyed) {
                            val now = SystemClock.elapsedRealtime()
                            val manual = usbManualPollRequested
                            if (now >= nextPollAt || manual) {
                                if (manual) usbManualPollRequested = false
                                usbPollAttempts++
                                val sent = try {
                                    session.write(SoilMeter8In1Protocol.POLL_COMMAND, WchCh34xUsbSession.VENDOR_WRITE_TIMEOUT_MS)
                                } catch (txError: Exception) {
                                    usbLastError = "TX vendor bulk OUT: ${txError.javaClass.simpleName}: ${txError.message ?: "I/O error"}"
                                    -1
                                }
                                usbLastTxResult = sent
                                usbLastTxElapsed = SystemClock.elapsedRealtime()
                                if (sent == SoilMeter8In1Protocol.POLL_COMMAND.size) {
                                    if (usbLastError.startsWith("TX vendor bulk OUT:") || usbLastError.startsWith("TX polling gagal")) usbLastError = ""
                                    usbTxPackets++
                                    usbTxBytes += sent.toLong()
                                    usbStateMessage = "POLLING VENDOR AKTIF · ${usbTxPackets} paket 48/48 byte terkirim · RX ${usbRxBytes} byte · frame valid ${usbValidFrames}."
                                } else {
                                    usbTxErrors++
                                    if (!usbLastError.startsWith("TX vendor bulk OUT:")) {
                                        usbLastError = "TX polling vendor gagal/tidak lengkap: hasil bulkTransfer=$sent, target=48 byte."
                                    }
                                    usbStateMessage = "POLLING GAGAL DIKIRIM · hasil TX $sent/48 byte · cek endpoint OUT."
                                }
                                publishUsbDiagnostics()
                                nextPollAt = SystemClock.elapsedRealtime() + SoilMeter8In1Protocol.POLL_INTERVAL_MS
                            }
                            try { Thread.sleep(10L) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); break }
                        }
                    } catch (e: Exception) {
                        if (usbConnected && usbSession === session && !destroyed) {
                            usbLastError = "TX polling vendor: ${e.javaClass.simpleName}: ${e.message ?: "I/O error"}"
                            setUsbError("Pengiriman polling USB berhenti: $usbLastError")
                            disconnectUsb(preserveError = true)
                        }
                    } finally {
                        if (usbPollWorkerSession === session) usbPollWorkerSession = null
                    }
                }
            } catch (e: Exception) {
                usbPollWorkerSession = null
                throw IllegalStateException("Gagal menjalankan TimerTask polling vendor: ${e.message}", e)
            }
        }
    }

    private fun requestImmediateSensorPoll() {
        val session = usbSession
        if (!usbConnected || session == null) {
            toast("Port USB belum terbuka. Hubungkan Soil Meter terlebih dahulu.")
            return
        }
        if (usbPollWorkerSession !== session || usbRxWorkerSession !== session) {
            try {
                startUsbReading(session)
                toast("Worker RX UsbRequest dan polling vendor dimulai ulang.")
            } catch (e: Exception) {
                setUsbError("Gagal memulai worker USB vendor: ${e.message}")
            }
            return
        }
        usbManualPollRequested = true
        setUsbState("POLLING MANUAL DIMINTA · perintah vendor 48-byte dikirim sekarang.")
        toast("Perintah polling vendor dijadwalkan untuk segera dikirim.")
    }

    private fun currentLiveSample(): SoilMeter8In1Protocol.Sample? {
        val sample = lastSensorSample ?: return null
        val received = lastSensorReceivedAtElapsed
        if (!usbConnected || received <= 0L) return null
        return sample.takeIf { SystemClock.elapsedRealtime() - received <= 5_000L }
    }

    private fun usbDiagnosticsText(): String {
        val now = SystemClock.elapsedRealtime()
        val rxAge = if (usbLastRxElapsed > 0L) "${((now - usbLastRxElapsed).coerceAtLeast(0L) / 1000L)} dtk lalu" else "belum ada"
        val txAge = if (usbLastTxElapsed > 0L) "${((now - usbLastTxElapsed).coerceAtLeast(0L) / 1000L)} dtk lalu" else "belum ada"
        return buildString {
            if (usbDeviceInfo.isNotBlank()) append("Perangkat: ").append(usbDeviceInfo).append('\n')
            append("Status: ").append(usbStateMessage).append('\n')
            append("Worker polling vendor: ").append(if (usbPollWorkerSession != null) "AKTIF" else "TIDAK AKTIF").append('\n')
            append("Reader UsbRequest: ").append(if (usbRxWorkerSession != null) "AKTIF · antrean 20×32 byte" else "TIDAK AKTIF").append('\n')
            append("TX polling: ").append(usbPollAttempts).append(" percobaan · ").append(usbTxPackets).append(" sukses / ").append(usbTxBytes).append(" byte · gagal ").append(usbTxErrors).append(" · hasil terakhir ").append(usbLastTxResult).append(" · ").append(txAge).append('\n')
            append("RX UsbRequest: ").append(usbRxReads).append(" completion / ").append(usbRxBytes).append(" byte · pool 20×32 byte · ").append(rxAge).append('\n')
            append("Frame 19-byte valid: ").append(usbValidFrames).append(" · buffer: ").append(usbBufferedBytes).append(" byte · sinkronisasi terbuang: ").append(usbDroppedBytes).append(" byte")
            if (usbLastRxHex != "-") append("\nRX terakhir (HEX): ").append(usbLastRxHex)
            if (usbLastError.isNotBlank()) append("\nError: ").append(usbLastError)
            append("\nPerintah vendor: 48 byte · respons vendor: 19 byte · bukan Modbus/register map.")
        }
    }

    private fun publishUsbDiagnostics() {
        mainHandler.post {
            if (destroyed) return@post
            val text = usbDiagnosticsText()
            sensorUsbDiagnosticsLabel?.text = text
            measureUsbDiagnosticsLabel?.text = text
            sensorUsbStatusLabel?.text = usbStateMessage
            measureUsbStatusLabel?.text = usbStateMessage
            measureUsbStatusLabel?.setTextColor(if (usbConnected && currentLiveSample() != null) GREEN else 0xFFB36A17.toInt())
            if (screen == Screen.SENSOR && ::rawDataLabel.isInitialized) rawDataLabel.text = if (usbLastRxHex != "-") "RX: $usbLastRxHex\n$rawHex" else rawHex
            if (screen == Screen.MEASURE && currentLiveSample() == null) updateMeasureLiveValues(null)
            if (screen == Screen.HOME) refreshHomeDashboard()
        }
    }

    private fun setUsbState(message: String) {
        usbStateMessage = message
        publishUsbDiagnostics()
    }

    private fun setUsbError(message: String) {
        usbLastError = message
        usbStateMessage = message
        publishUsbDiagnostics()
    }

    private fun disconnectUsb(preserveError: Boolean = false) {
        mainHandler.removeCallbacks(usbPermissionTimeout)
        usbConnected = false
        usbManualPollRequested = false
        lastSensorReceivedAtElapsed = 0L
        val session = usbSession
        usbSession = null
        usbRxWorkerSession = null
        usbPollWorkerSession = null
        activeUsbDeviceId = null
        pendingUsbDevice = null
        try { session?.close() } catch (_: Exception) {}
        if (!preserveError) {
            usbStateMessage = if (supportedSoilMeterDevices().isNotEmpty()) "USB terdeteksi · port belum dibuka. Tekan Hubungkan USB OTG." else "USB terputus · menunggu perangkat Soil Meter 8-in-1."
            usbLastError = ""
        }
        if (!destroyed) mainHandler.post {
            publishUsbDiagnostics()
            if (screen in listOf(Screen.SENSOR, Screen.MEASURE, Screen.HOME)) render()
        }
    }

    private fun usbDeviceFromIntent(intent: Intent): UsbDevice? = try {
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
    } catch (_: Exception) { null }

    private fun saveReportPdf(farm: FarmRecord, reading: SoilReading, rec: SoilScience.Recommendation?) {
        try {
            val document = android.graphics.pdf.PdfDocument()
            val pageInfo = android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create()
            val page = document.startPage(pageInfo)
            val canvas = page.canvas
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF14251B.toInt(); textSize = 12f }
            var y = 52f
            fun line(text: String, size: Float = 12f, bold: Boolean = false) {
                paint.textSize = size; paint.typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                canvas.drawText(text.take(84), 42f, y, paint); y += size + 11f
                if (y > 790f) y = 790f
            }
            paint.color = GREEN; line("Soil-IntelliSense · Laporan Analisis Tanah", 20f, true); paint.color = TEXT
            line("Lahan: ${farm.name}"); line("Komoditas: ${SoilScience.cropLabel(farm.cropCode, db)} · umur ${SoilScience.fmt(farm.plantAge)} tahun"); line("Tanggal: ${formatDate(reading.measuredAt)}")
            y += 10f; line("HASIL PENGUKURAN", 15f, true)
            val nAssessment = SoilScience.nitrogenAssessment(reading, db)
            line("N-tersedia: ${SoilScience.fmt(nAssessment.availableMgKg)} mg/kg · ${nAssessment.classLabel}")
            line("Estimasi N-total: ${SoilScience.fmt(nAssessment.estimatedTotalPct,4)}% · ${nAssessment.note}")
            line("P: ${SoilScience.fmt(reading.phosphorus)} mg/kg · ${SoilScience.phosphorusClass(reading.phosphorus, reading.pMethod, db).label}")
            line("K: ${SoilScience.fmt(reading.potassium)} mg/kg · ${SoilScience.potassiumClass(reading.potassium, reading.kMethod, db).label}")
            line("pH: ${SoilScience.fmt(reading.ph, 2)} · ${SoilScience.phClass(reading.ph, db).label}")
            line("EC: ${SoilScience.fmt(reading.ec)} ${if (reading.ecUnit == "ds") "dS/m" else "µS/cm"}")
            if (reading.fertility != null) line("Fertility meter: ${SoilScience.fmt(reading.fertility)} (nilai sensor terpisah)")
            y += 10f; line("REKOMENDASI PUPUK", 15f, true)
            if (rec == null) line("SOP untuk fase/umur ini belum tersedia.") else {
                rec.products.forEach { line("${it.name}: ${SoilScience.fmt(it.gramsPerTreeYear)} g/pohon/tahun") }
                line("Metode: ${rec.method}"); line("Jadwal: ${rec.schedule}")
                line("Dolomit: ${rec.dolomiteKgPerTree?.let { "${SoilScience.fmt(it, 2)} kg/pohon" } ?: "pH belum tersedia"}")
                line("Sumber: ${rec.source}")
            }
            y += 10f; line("Catatan: rekomendasi sensor bersifat indikatif dan bukan pengganti uji tanah/daun.", 9f)
            document.finishPage(page)
            val dir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir
            dir.mkdirs()
            val file = File(dir, "Soil_IntelliSense_${System.currentTimeMillis()}.pdf")
            FileOutputStream(file).use { document.writeTo(it) }; document.close()
            toast("PDF tersimpan: ${file.absolutePath}")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val share = Intent(Intent.ACTION_SEND).apply { type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            startActivity(Intent.createChooser(share, "Bagikan laporan Soil-IntelliSense"))
        } catch (e: Exception) { toast("Gagal membuat PDF: ${e.message}") }
    }

    private fun exportCsv() {
        try {
            val records = db.readings(null, 5000)
            if (records.isEmpty()) { toast("Belum ada data pengukuran untuk diekspor."); return }
            val csv = buildString {
                append("tanggal,lahan,N_tersedia_mgkg,P_mgkg,K_mgkg,pH,EC,EC_unit,suhu_C,kelembapan_pct,fertility_meter,raw_frame,sumber,catatan\n")
                records.forEach { r ->
                    val farm = db.farm(r.farmId)
                    val values = listOf(formatDate(r.measuredAt), farm?.name ?: "", r.nitrogen?.toString() ?: "", r.phosphorus?.toString() ?: "", r.potassium?.toString() ?: "", r.ph?.toString() ?: "", r.ec?.toString() ?: "", r.ecUnit, r.temperature?.toString() ?: "", r.moisture?.toString() ?: "", r.fertility?.toString() ?: "", r.rawFrame ?: "", r.source, r.note)
                    append(values.joinToString(",") { "\"${it.replace("\"", "\"\"")}\"" }); append('\n')
                }
            }
            val file = File(getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir, "Soil_IntelliSense_Riwayat_${System.currentTimeMillis()}.csv")
            file.parentFile?.mkdirs(); file.writeText(csv)
            toast("CSV tersimpan: ${file.absolutePath}")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val share = Intent(Intent.ACTION_SEND).apply { type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            startActivity(Intent.createChooser(share, "Bagikan data CSV"))
        } catch (e: Exception) { toast("Ekspor CSV gagal: ${e.message}") }
    }

    private fun parameterRow(parent: LinearLayout, title: String, value: String, status: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(11), dp(8), dp(11)) }
        val left = label(title, 13f, TEXT, false)
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        right.addView(label(value, 13f, TEXT, true).apply { gravity = Gravity.END })
        if (status.isNotBlank()) right.addView(label(status, 10f, GREEN, true).apply { gravity = Gravity.END })
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(right)
        parent.addView(row)
        parent.addView(View(this).apply { setBackgroundColor(BORDER) }, LinearLayout.LayoutParams(-1, dp(1)))
    }

    private fun addPageIntro(parent: LinearLayout, title: String, subtitle: String) {
        parent.addView(label(title, 20f, TEXT, true).apply { setPadding(0, dp(3), 0, dp(3)) })
        if (subtitle.isNotBlank()) parent.addView(label(subtitle, 12f, MUTED, false).apply { setPadding(0, 0, 0, dp(9)) })
    }

    private fun addSection(parent: LinearLayout, title: String, subtitle: String) {
        parent.addView(label(title, 16f, TEXT, true).apply { setPadding(0, dp(15), 0, dp(5)) })
        if (subtitle.isNotBlank()) parent.addView(label(subtitle, 11f, MUTED, false).apply { setPadding(0, 0, 0, dp(5)) })
    }

    private fun addEmpty(parent: LinearLayout, title: String, detail: String) {
        val c = card(); c.gravity = Gravity.CENTER; c.addView(label("◌", 30f, GREEN, true).apply { gravity = Gravity.CENTER })
        c.addView(label(title, 15f, TEXT, true).apply { gravity = Gravity.CENTER })
        c.addView(label(detail, 12f, MUTED, false).apply { gravity = Gravity.CENTER })
        parent.addView(c)
    }

    private fun screenTitle() = when (screen) {
        Screen.FARMS -> "Lahan"
        Screen.MEASURE -> "Pengukuran"
        Screen.ANALYSIS -> "Analisis & Pupuk"
        Screen.DETAIL -> "Rekomendasi Detail"
        Screen.COMPARE -> "Grafik & Perbandingan"
        Screen.SENSOR -> "Sensor & Konektivitas"
        Screen.HISTORY -> "Riwayat Pengukuran"
        Screen.REPORT -> "Laporan"
        Screen.SETTINGS -> "Pengaturan"
        Screen.ABOUT -> "Tentang Aplikasi"
        Screen.HELP -> "Bantuan"
        else -> "Soil-IntelliSense"
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(12)); background = rounded(intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()), 16)
        val lp = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }; layoutParams = lp
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean): TextView = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color); includeFontPadding = true
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) else typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setPadding(0, dp(3), 0, dp(3))
    }

    private fun iconButton(glyph: String, description: String, action: () -> Unit) = TextView(this).apply {
        text = glyph; textSize = 23f; gravity = Gravity.CENTER; contentDescription = description
        setTextColor(GREEN); setPadding(dp(7), dp(4), dp(7), dp(4)); setOnClickListener { action() }
    }

    private fun actionButton(title: String, action: () -> Unit): Button = Button(this).apply {
        text = title; textSize = 12f; isAllCaps = false; setTextColor(0xFFFFFFFF.toInt())
        background = rounded(intArrayOf(0xFF0C9360.toInt(), GREEN), 26)
        setPadding(dp(14), dp(4), dp(14), dp(4)); minHeight = dp(42); setOnClickListener { action() }
        val lp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5); bottomMargin = dp(5) }; layoutParams = lp
    }

    private fun rounded(colors: IntArray, radius: Int): GradientDrawable = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
        cornerRadius = dp(radius).toFloat(); setStroke(dp(1), if (colors.size == 1) BORDER else 0x00000000)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun formatDate(ms: Long) = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale("id", "ID")).format(Date(ms))
    private fun toast(message: String) = mainHandler.post { if (!destroyed) Toast.makeText(this, message, Toast.LENGTH_LONG).show() }

    override fun onDestroy() {
        destroyed = true; mainHandler.removeCallbacks(homeRefreshTick); disconnectUsb()
        try { unregisterReceiver(usbPermissionReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(usbEventReceiver) } catch (_: Exception) {}
        usbOpenExecutor.shutdownNow(); usbReadExecutor.shutdownNow(); usbWriteExecutor.shutdownNow()
        try { db.close() } catch (_: Exception) {}
        super.onDestroy()
    }
}

/** Lightweight native Canvas chart, so the application does not need a web chart library. */
private class SoilLineChart(context: Context, private val records: List<SoilReading>) : View(context) {
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE4EBE5.toInt(); strokeWidth = dp(1).toFloat() }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF078B57.toInt(); strokeWidth = dp(2).toFloat(); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF078B57.toInt(); style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6B786F.toInt(); textSize = sp(10f) }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) { setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(220)) }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val values = records.mapNotNull { it.ph?.takeIf { v -> v in 0.0..14.0 } }
        if (values.isEmpty()) { canvas.drawText("Belum ada data pH", dp(16).toFloat(), dp(95).toFloat(), textPaint); return }
        val left = dp(35).toFloat(); val right = width - dp(12).toFloat(); val top = dp(20).toFloat(); val bottom = height - dp(35).toFloat()
        val minV = max(0.0, (values.minOrNull() ?: 4.0) - 0.5); val maxV = minOf(14.0, (values.maxOrNull() ?: 7.0) + 0.5).coerceAtLeast(minV + 1.0)
        for (i in 0..4) {
            val y = top + (bottom - top) * i / 4f; canvas.drawLine(left, y, right, y, gridPaint)
            val v = maxV - (maxV - minV) * i / 4.0; canvas.drawText(SoilScience.fmt(v, 1), 0f, y + dp(4), textPaint)
        }
        val path = Path()
        val points = records.mapNotNull { it.ph?.let { v -> v } }
        points.forEachIndexed { i, v ->
            val x = if (points.size == 1) left else left + (right - left) * i / (points.size - 1)
            val y = bottom - ((v - minV) / (maxV - minV)).toFloat() * (bottom - top)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            canvas.drawCircle(x, y, dp(4).toFloat(), dotPaint)
        }
        canvas.drawPath(path, linePaint)
        val datePaint = Paint(textPaint).apply { textSize = sp(9f) }
        records.takeLast(5).forEachIndexed { i, r ->
            val idx = records.size - minOf(records.size, 5) + i
            val x = if (points.size <= 1) left else left + (right - left) * idx / (points.size - 1)
            val date = SimpleDateFormat("d MMM", Locale("id", "ID")).format(Date(r.measuredAt))
            canvas.drawText(date, (x - dp(12)).coerceAtLeast(left), height - dp(8).toFloat(), datePaint)
        }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity
}
