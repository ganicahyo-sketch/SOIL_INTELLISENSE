package id.ac.uns.soilintellisense

import android.app.PendingIntent
import android.app.TimePickerDialog
import android.app.DatePickerDialog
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/** Soil-IntelliSense Android: native USB Soil Meter 8-in-1, native screens, and local SQLite data. */
class MainActivity : AppCompatActivity() {
    private enum class Screen { HOME, FARMS, MEASURE, ANALYSIS, DETAIL, COMPARE, SENSOR, HISTORY, REPORT, SETTINGS, ABOUT, HELP }
    private var screen = Screen.HOME
    private var historyFilter = "Semua"
    private var historyFarmFilterId: Long? = null
    private var historyFromDay: Long? = null
    private var historyToDay: Long? = null
    private var chartParameterFilter = "Semua 8 parameter"
    private var chartFromDay: Long? = null
    private var chartToDay: Long? = null
    private var analysisReadingId: Long? = null
    private var reportReadingId: Long? = null
    private val selectedComparisonFarmIds = linkedSetOf<Long>()
    private lateinit var db: SoilIntelliSenseLocalDb
    private lateinit var usbManager: UsbManager
    private lateinit var rootFrame: FrameLayout
    private lateinit var rawDataLabel: TextView
    private val mainHandler = Handler(Looper.getMainLooper())
    private val usbOpenExecutor = Executors.newSingleThreadExecutor()
    private val usbReadExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var usbRxWorkerSession: Ch34xSerialSession? = null
    @Volatile private var usbPollWorkerSession: Ch34xSerialSession? = null
    @Volatile private var usbSession: Ch34xSerialSession? = null
    @Volatile private var activeUsbDeviceId: Int? = null
    @Volatile private var pendingUsbDevice: UsbDevice? = null
    @Volatile private var usbConnected = false // true only after CH34x serial port is opened and configured
    private val usbOpening = AtomicBoolean(false)
    @Volatile private var usbStateMessage = "Belum ada perangkat USB yang terdeteksi."
    @Volatile private var usbDeviceInfo = ""
    @Volatile private var usbLastError = ""
    @Volatile private var usbPollAttempts = 0L
    @Volatile private var usbTxPackets = 0L // successful Modbus RTU serial requests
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
    private val backupCreateLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) runCatching {
            db.close()
            contentResolver.openOutputStream(uri)?.use { LocalDatabaseBackup.write(this, it) }
                ?: error("Tidak dapat membuka file tujuan.")
        }.onSuccess { toast("Backup database berhasil dibuat.") }
            .onFailure { toast("Backup gagal: ${it.message}") }
            .also { db = SoilIntelliSenseLocalDb(this) }
    }
    private val backupRestoreLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val confirm = androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Pulihkan database?")
                .setMessage("Pemulihan akan mengganti seluruh data lokal saat ini (profil lahan, riwayat, dan kalibrasi) dengan isi backup. Buat backup kondisi sekarang terlebih dahulu jika masih diperlukan.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Pulihkan") { _, _ -> restoreDatabaseFrom(uri) }
                .create()
            confirm.show()
        }
    }
    private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast("Izin notifikasi belum diberikan. Jadwal tetap tersimpan, tetapi pemberitahuan mungkin tidak tampil.")
    }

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
                setUsbState("Izin Android diberikan · membuka port serial CH34x…")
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
        SoilReminderScheduler.ensureChannel(this)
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
        splash.addView(label("v1.6.5 · Native Android", 12f, 0xFFDCECE2.toInt(), false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(42), 0, 0)
        })
        rootFrame.addView(splash, FrameLayout.LayoutParams(-1, -1))
        mainHandler.postDelayed({
            if (!destroyed) {
                navigate(Screen.HOME)
                if (!getSharedPreferences("soil_intellisense_ui", MODE_PRIVATE).getBoolean("first_use_guide_seen", false)) {
                    mainHandler.postDelayed({ if (!destroyed) showFirstUseGuide() }, 350)
                }
            }
        }, 850)
    }

    private fun showFirstUseGuide() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        content.addView(label("1. Buat profil lahan", 14f, TEXT, true))
        content.addView(label("Pilih komoditas, luas, umur tanaman, dan populasi tanaman.", 12f, MUTED, false))
        content.addView(label("2. Ukur kondisi tanah", 14f, TEXT, true))
        content.addView(label("Hubungkan Soil Meter melalui USB OTG atau masukkan hasil pengukuran secara manual/laboratorium.", 12f, MUTED, false))
        content.addView(label("3. Periksa hasil dan rekomendasi", 14f, TEXT, true))
        content.addView(label("Pilih data pengukuran pada Analisis & Pupuk, periksa dosis, lalu simpan laporan bila diperlukan.", 12f, MUTED, false))
        content.addView(label("Catatan: data disimpan lokal di perangkat. Cadangkan data secara berkala melalui fitur ekspor yang tersedia.", 11f, 0xFF9A681E.toInt(), false))
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Selamat datang di Soil-IntelliSense")
            .setView(content)
            .setNegativeButton("Nanti", null)
            .setPositiveButton("Mulai") { _, _ ->
                val destination = if (db.farms().isEmpty()) Screen.FARMS else Screen.MEASURE
                navigate(destination)
            }
            .setOnDismissListener { getSharedPreferences("soil_intellisense_ui", MODE_PRIVATE).edit().putBoolean("first_use_guide_seen", true).apply() }
            .show()
    }

    private fun showDayPicker(initialDay: Long?, onPicked: (Long) -> Unit) {
        val calendar = Calendar.getInstance().apply { timeInMillis = initialDay ?: System.currentTimeMillis() }
        DatePickerDialog(this, { _, year, month, day ->
            val chosen = Calendar.getInstance().apply {
                set(Calendar.YEAR, year); set(Calendar.MONTH, month); set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            onPicked(chosen)
        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun dayEnd(day: Long): Long = day + 24L * 60L * 60L * 1000L - 1L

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
        } else {
            bar.addView(iconButton("‹", "Kembali") { onBackPressedDispatcher.onBackPressed() })
            val title = screenTitle()
            bar.addView(label(title, 18f, TEXT, true), LinearLayout.LayoutParams(0, -2, 1f))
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
            c.addView(label("${SoilScience.cropLabel(farm.cropCode, db)} · umur ${SoilScience.ageDisplay(farm)}", 12f, MUTED, false))
            c.addView(label("${SoilScience.fmt(farm.areaHa, 2)} ha · populasi ideal ${SoilScience.fmt(farm.population, 0)} tanaman/ha", 12f, MUTED, false))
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
        val selectedReading = analysisReadingId?.let { id -> db.readings(null, 1000).firstOrNull { it.id == id } }
        val reading = selectedReading ?: db.activeFarm()?.let { db.latestReading(it.id) }
        val farm = reading?.let { db.farm(it.farmId) } ?: db.activeFarm()
        addPageIntro(body,"Hasil Analisis Tanah",farm?.let{"${it.name} · ${SoilScience.cropLabel(it.cropCode,db)}"} ?: "Pilih lahan aktif terlebih dahulu.")
        body.addView(actionButton(if (selectedReading != null) "Riwayat terpilih · ${formatDate(selectedReading.measuredAt)} · Ganti data" else "Pilih data dari Riwayat Pengukuran") { showAnalysisHistoryPicker() })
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
        addSuitabilityCard(body, farm, reading)
        val rec=SoilScience.recommendation(farm,reading,db)
        addSection(body,"Rekomendasi Pemupukan",if (SoilScience.isSeasonalCrop(farm.cropCode)) "Dosis acuan per tanaman per siklus tanam; koreksi hanya mengurangi N/P/K" else "Dosis acuan per pohon per tahun; koreksi hanya mengurangi N/P/K")
        if(rec==null){val c=card();c.addView(label("Tabel SOP tidak tersedia untuk kombinasi umur, fase, dan tipe tanah ini.",13f,MUTED,true));c.addView(label("Tidak dilakukan ekstrapolasi dosis. Verifikasi fase tanaman atau rujukan teknis setempat.",12f,MUTED,false));body.addView(c)}
        else {
            val dose=card();dose.addView(label("Produk SOP setelah koreksi sensor",15f,GREEN,true))
            rec.products.forEach{d->val split=rec.splitsPerYear?.let{"${SoilScience.fmt(d.gramsPerTreeYear/it,1)} g × $it aplikasi"}?:"Jadwal berbasis bulan setelah tanam";val kgHa=d.gramsPerTreeYear*farm.population/1000.0;parameterRow(dose,d.name,"${SoilScience.fmt(d.gramsPerTreeYear,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","${SoilScience.fmt(kgHa,1)} ${SoilScience.dosePerHaUnit(farm.cropCode)} · ${SoilScience.fmt(kgHa*farm.areaHa,1)} kg total · $split")}
            body.addView(dose)
            val nutrients=card();nutrients.addView(label("Target unsur setelah koreksi",14f,TEXT,true));parameterRow(nutrients,"Nitrogen (N)","${SoilScience.fmt(rec.targetNGrams,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","${SoilScience.fmt(rec.targetNGrams*farm.population/1000.0,1)} kg N/${if (SoilScience.isSeasonalCrop(farm.cropCode)) "ha/musim" else "ha/tahun"}");parameterRow(nutrients,"Fosfat (P₂O₅)","${SoilScience.fmt(rec.targetP2o5Grams,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","${SoilScience.fmt(rec.targetP2o5Grams*farm.population/1000.0,1)} kg P₂O₅/${if (SoilScience.isSeasonalCrop(farm.cropCode)) "ha/musim" else "ha/tahun"}");parameterRow(nutrients,"Kalium (K₂O)","${SoilScience.fmt(rec.targetK2oGrams,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","${SoilScience.fmt(rec.targetK2oGrams*farm.population/1000.0,1)} kg K₂O/${if (SoilScience.isSeasonalCrop(farm.cropCode)) "ha/musim" else "ha/tahun"}");body.addView(nutrients)
            val factors=card();factors.addView(label("Model koreksi dosis",14f,TEXT,true));rec.factors.forEach{f->parameterRow(factors,"${f.element} · ambang ${SoilScience.fmt(f.criticalValue)}","${SoilScience.fmt(f.factor*100,1)}% dosis","Pengurangan ${SoilScience.fmt(f.reductionPct,1)}% · nilai ${SoilScience.fmt(f.sensorValue)}")};factors.addView(label("${rec.note}",11f,MUTED,false));body.addView(factors)
            rec.npkSimulation?.let{sim->val c=card();c.addView(label("Simulasi substitusi NPK ${sim.grade}",14f,TEXT,true));parameterRow(c,"NPK majemuk","${SoilScience.fmt(sim.compoundGramsPerTreeYear,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","Simulasi matematika; bukan SOP utama");parameterRow(c,"Sisa Urea","${SoilScience.fmt(sim.residualUrea,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","");parameterRow(c,"Sisa SP-36","${SoilScience.fmt(sim.residualSp36,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","");parameterRow(c,"Sisa KCl","${SoilScience.fmt(sim.residualKcl,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","");c.addView(label(sim.note,11f,MUTED,false));body.addView(c)}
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
        // Detail must use the same historical measurement selected in Analysis.
        val selected = analysisReadingId?.let { id -> db.readings(null, 5000).firstOrNull { it.id == id } }
        val reading = selected ?: db.activeFarm()?.let { db.latestReading(it.id) }
        val farm = reading?.let { db.farm(it.farmId) } ?: db.activeFarm()
        if (farm == null || reading == null) {
            addEmpty(body,"Detail belum tersedia","Tambahkan lahan dan pengukuran terlebih dahulu.")
            return
        }
        body.addView(label("Data acuan: ${formatDate(reading.measuredAt)} · ${if (reading.source.startsWith("usb", ignoreCase = true)) "USB OTG" else "Input tersimpan"}", 11f, MUTED, false))
        val rec=SoilScience.recommendation(farm,reading,db)
        val banner=ImageView(this).apply{setImageResource(R.drawable.coconut_banner);scaleType=ImageView.ScaleType.CENTER_CROP;background=rounded(intArrayOf(GREEN,0xFF1D8F5F.toInt()),16);clipToOutline=true}
        body.addView(banner,LinearLayout.LayoutParams(-1,dp(132)))
        body.addView(label("${SoilScience.cropLabel(farm.cropCode,db)} · Umur ${SoilScience.ageDisplay(farm)}",17f,TEXT,true).apply{setPadding(0,dp(12),0,dp(10))})
        addSuitabilityCard(body, farm, reading)
        val cardDose=card();cardDose.addView(label("✓ Dosis Setelah Koreksi Sensor",15f,GREEN,true))
        if(rec==null)cardDose.addView(label("SOP dosis untuk fase, umur, atau jenis tanah ini tidak tersedia. Aplikasi tidak mengekstrapolasi.",12f,MUTED,false)) else {
            rec.products.forEach{d->val split=rec.splitsPerYear?.let{"${SoilScience.fmt(d.gramsPerTreeYear/it,1)} g × $it aplikasi"}?:"Jadwal berbasis bulan setelah tanam";val kgHa=d.gramsPerTreeYear*farm.population/1000.0;parameterRow(cardDose,d.name,"${SoilScience.fmt(d.gramsPerTreeYear,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","${SoilScience.fmt(kgHa,1)} ${SoilScience.dosePerHaUnit(farm.cropCode)} · ${SoilScience.fmt(kgHa*farm.areaHa,1)} kg total · $split")}
            rec.events.forEach{ev->cardDose.addView(label("Bulan ke-${ev.monthAfterPlanting}",13f,GREEN,true));ev.products.forEach{parameterRow(cardDose,it.name,"${SoilScience.fmt(it.gramsPerTreeYear,1)} g/pohon","")}}
        }
        body.addView(cardDose)
        rec?.npkSimulation?.let{sim->val c=card();c.addView(label("Substitusi NPK majemuk (simulasi)",14f,TEXT,true));parameterRow(c,sim.grade,"${SoilScience.fmt(sim.compoundGramsPerTreeYear,1)} ${SoilScience.dosePerPlantUnit(farm.cropCode)}","Bukan pengganti dosis produk SOP");parameterRow(c,"Sisa pupuk tunggal","Urea ${SoilScience.fmt(sim.residualUrea)} g · SP-36 ${SoilScience.fmt(sim.residualSp36)} g · KCl ${SoilScience.fmt(sim.residualKcl)} g","Setelah NPK");body.addView(c)}
        rec?.factors?.let{fs->val c=card();c.addView(label("Rincian koreksi sensor",14f,TEXT,true));fs.forEach{parameterRow(c,it.element,"Ambang ${SoilScience.fmt(it.criticalValue)} · nilai ${SoilScience.fmt(it.sensorValue)}","Faktor ${SoilScience.fmt(it.factor*100,1)}% · turun ${SoilScience.fmt(it.reductionPct,1)}%")};body.addView(c)}
        addSection(body,"Cara Aplikasi","");val method=card();method.addView(label(rec?.method?:"Metode aplikasi belum tersedia.",13f,TEXT,false));body.addView(method)
        addSection(body,"Frekuensi & Waktu","");val schedule=card();schedule.addView(label(rec?.schedule?:"Belum ada rekomendasi jadwal.",13f,GREEN,true));body.addView(schedule)
        if (rec != null) body.addView(actionButton("Buat Pengingat dari Jadwal Rekomendasi") { showSoilReminderDialog("Pemupukan ${farm.name}: ${rec.schedule}") })
        rec?.lime?.let{lime->val c=card();c.addView(label("Kalkulator Dolomit — Area Piringan",14f,TEXT,true));parameterRow(c,"Dosis", "${SoilScience.fmt(lime.kgPerTree,2)} kg/pohon", "${SoilScience.fmt(lime.kgPerHa,1)} kg/ha");parameterRow(c,"Total lahan","${SoilScience.fmt(lime.fieldKg,1)} kg","${SoilScience.fmt(farm.areaHa,2)} ha");parameterRow(c,"Geometri","r=${SoilScience.fmt(lime.radiusM,2)} m","${SoilScience.fmt(lime.areaM2,2)} m²/piringan");parameterRow(c,"Tanah dihitung","${SoilScience.fmt(lime.soilMassKg,1)} kg/piringan","Kedalaman ${SoilScience.fmt(lime.depthCm,0)} cm");parameterRow(c,"Parameter","pH target ${SoilScience.fmt(lime.targetPh,1)}","Buffer ${SoilScience.fmt(lime.bufferCapacity)} · BD ${SoilScience.fmt(lime.bulkDensity)} · CCE ${SoilScience.fmt(lime.cce)}%");c.addView(label(lime.note,11f,MUTED,false));body.addView(c)}
        rec?.warnings?.takeIf{it.isNotEmpty()}?.let{w->val c=card();c.addView(label("Peringatan",14f,0xFF9B641F.toInt(),true));w.forEach { warning -> c.addView(label("• $warning",11f,MUTED,false)) };body.addView(c)}
        rec?.let{val c=card();c.addView(label("Sumber SOP",13f,TEXT,true));c.addView(label(it.source,11f,MUTED,false));body.addView(c)}
        body.addView(actionButton("⇩ Simpan PDF"){saveReportPdf(farm,reading,rec)})
    }

    private fun renderCompare(body: LinearLayout) {
        val activeFarm = db.activeFarm()
        val farms = db.farms()
        addPageIntro(body, "Grafik & Perbandingan", activeFarm?.name ?: "Pilih lahan aktif")

        val trendCard = card()
        trendCard.addView(label("Grafik Tren Pengukuran", 15f, TEXT, true))
        trendCard.addView(label("Pilih parameter dan rentang tanggal agar grafik lebih mudah dibaca. Semua parameter menggunakan skala masing-masing.", 11f, MUTED, false))
        val chartOptions = listOf("Semua 8 parameter", "Kelembapan", "Suhu tanah", "EC", "pH", "N-tersedia", "Fosfor (P)", "Kalium (K)", "Indeks kesuburan meter")
        val chartSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, chartOptions)
            setSelection(chartOptions.indexOf(chartParameterFilter).coerceAtLeast(0))
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val chosen = chartOptions[position]
                    if (chartParameterFilter != chosen) { chartParameterFilter = chosen; render() }
                }
            }
        }
        trendCard.addView(label("Parameter grafik", 11f, MUTED, true))
        trendCard.addView(chartSpinner)
        val dateActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dateActions.addView(actionButton(chartFromDay?.let { "Dari ${SimpleDateFormat("d MMM yy", Locale("id", "ID")).format(Date(it))}" } ?: "Tanggal awal") {
            showDayPicker(chartFromDay) { chartFromDay = it; if (chartToDay != null && chartToDay!! < it) chartToDay = it; render() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        dateActions.addView(actionButton(chartToDay?.let { "Sampai ${SimpleDateFormat("d MMM yy", Locale("id", "ID")).format(Date(it))}" } ?: "Tanggal akhir") {
            showDayPicker(chartToDay) { chartToDay = it; if (chartFromDay != null && it < chartFromDay!!) chartFromDay = it; render() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        trendCard.addView(dateActions)
        if (chartFromDay != null || chartToDay != null) trendCard.addView(actionButton("Reset rentang tanggal") { chartFromDay = null; chartToDay = null; render() })
        val readings = activeFarm?.let { db.readings(it.id, 5000).filter { r -> (chartFromDay == null || r.measuredAt >= chartFromDay!!) && (chartToDay == null || r.measuredAt <= dayEnd(chartToDay!!)) }.takeLast(40).reversed() } ?: emptyList()
        if (readings.isEmpty()) trendCard.addView(label("Tidak ada data pada rentang tanggal ini. Ubah rentang atau simpan pengukuran baru.", 12f, MUTED, false))
        else trendCard.addView(SoilEightParameterChart(this, readings, chartParameterFilter))
        trendCard.addView(label("Menampilkan ${readings.size} rekaman${if (activeFarm != null) " dari ${activeFarm.name}" else ""}.", 10f, MUTED, false))
        body.addView(trendCard)

        addSection(body, "Perbandingan Antar-Lahan", "Pilih minimal dua lahan yang terdaftar pada aplikasi/pemilik yang sama.")
        if (selectedComparisonFarmIds.size < 2 && farms.size >= 2) {
            val defaults = buildList {
                activeFarm?.let { add(it) }
                farms.filter { it.id != activeFarm?.id }.firstOrNull()?.let { add(it) }
            }
            if (defaults.size >= 2) {
                selectedComparisonFarmIds.clear()
                selectedComparisonFarmIds.addAll(defaults.map { it.id })
            }
        }
        body.addView(actionButton("Pilih Lahan yang Dibandingkan (${selectedComparisonFarmIds.size})") {
            showComparisonFarmPicker(farms)
        })
        if (farms.size < 2) {
            addEmpty(body, "Belum cukup lahan untuk dibandingkan", "Tambahkan minimal dua profil lahan pada menu Lahan. Perbandingan hanya dilakukan antar-lahan dalam data pemilik yang sama pada perangkat ini.")
        } else {
            val compared = farms.filter { it.id in selectedComparisonFarmIds }
            if (compared.size < 2) {
                addEmpty(body, "Pilih minimal dua lahan", "Gunakan tombol pilih lahan di atas untuk menentukan lahan yang akan dibandingkan.")
            } else {
                val latestByFarm = compared.associateWith { db.latestReading(it.id) }
                val info = card()
                info.addView(label("Lahan yang dibandingkan: ${compared.size}", 14f, TEXT, true))
                compared.forEach { farm ->
                    val reading = latestByFarm[farm]
                    info.addView(label("• ${farm.name} · ${farm.areaHa} ha · ${SoilScience.cropLabel(farm.cropCode, db)}", 12f, TEXT, false))
                    info.addView(label(if (reading == null) "Belum ada pengukuran tersimpan" else "Pengukuran terbaru: ${formatDate(reading.measuredAt)}", 10f, MUTED, false))
                }
                val comparisonDates = latestByFarm.values.filterNotNull().map { it.measuredAt }.distinct()
                if (comparisonDates.size > 1) info.addView(label("Catatan: tanggal pengukuran antar-lahan berbeda. Perbandingan ini menggambarkan rekaman terbaru masing-masing lahan, bukan pengukuran serentak.", 10f, 0xFF9A681E.toInt(), false))
                body.addView(info)

                data class CompareParameter(val title: String, val unit: String, val value: (SoilReading) -> Double?)
                val parameters = listOf(
                    CompareParameter("Kelembapan", "%", { it.moisture }),
                    CompareParameter("Suhu tanah", "°C", { it.temperature }),
                    CompareParameter("EC", "µS/cm", { it.ecAsMicroSiemens() }),
                    CompareParameter("pH", "", { it.ph }),
                    CompareParameter("N-tersedia", "mg/kg", { it.nitrogen }),
                    CompareParameter("Fosfor (P)", "mg/kg", { it.phosphorus }),
                    CompareParameter("Kalium (K)", "mg/kg", { it.potassium }),
                    CompareParameter("Indeks kesuburan meter", "indeks", { it.fertility })
                )
                parameters.forEach { parameter ->
                    val c = card()
                    c.addView(label(parameter.title, 14f, TEXT, true))
                    compared.forEach { farm ->
                        val reading = latestByFarm[farm]
                        val raw = reading?.let { parameter.value(it) }
                        val valid = raw?.takeIf { it.isFinite() && (parameter.title != "pH" || it in 0.0..14.0) }
                        val value = valid?.let { "${SoilScience.fmt(it, 2)} ${parameter.unit}".trim() } ?: "Belum tersedia"
                        c.addView(label(farm.name, 11f, MUTED, true))
                        c.addView(label(value, 14f, if (valid == null) MUTED else GREEN, true))
                    }
                    body.addView(c)
                }
            }
        }
    }

    private fun showComparisonFarmPicker(farms: List<FarmRecord>) {
        if (farms.size < 2) {
            toast("Tambahkan minimal dua lahan terlebih dahulu.")
            return
        }
        val names = farms.map { farm -> "${farm.name} · ${SoilScience.cropLabel(farm.cropCode, db)} · ${SoilScience.fmt(farm.areaHa, 2)} ha" }.toTypedArray()
        val checked = BooleanArray(farms.size) { i -> farms[i].id in selectedComparisonFarmIds }
        if (selectedComparisonFarmIds.isEmpty()) {
            db.activeFarm()?.let { active ->
                farms.indexOfFirst { it.id == active.id }.takeIf { it >= 0 }?.let { checked[it] = true }
            }
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Pilih lahan untuk dibandingkan")
            .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setNegativeButton("Batal", null)
            .setPositiveButton("Bandingkan") { _, _ ->
                val chosen = farms.indices.filter { checked[it] }.map { farms[it].id }
                if (chosen.size < 2) {
                    toast("Pilih minimal dua lahan untuk perbandingan.")
                } else {
                    selectedComparisonFarmIds.clear()
                    selectedComparisonFarmIds.addAll(chosen)
                    render()
                }
            }
            .show()
    }

    private fun renderSensor(body: LinearLayout) {
        addPageIntro(body, "Sensor & Konektivitas", "USB OTG · CH34x USB-serial · Modbus RTU mengikuti pola baca SIM_SAWIT v1.5.31.")
        val sensor = card()
        sensor.addView(label("🔌  USB Soil Meter 8-in-1", 17f, TEXT, true))
        val hasRecentFrame = currentLiveSample() != null
        sensorUsbStatusLabel = label(usbStateMessage, 13f, if (hasRecentFrame) GREEN else 0xFFB36A17.toInt(), true)
        sensor.addView(sensorUsbStatusLabel)
        sensor.addView(label("USB serial CH34x · 9600 baud · 8-N-1 · DTR/RTS aktif · Modbus RTU", 11f, MUTED, false))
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
            parameterRow(measured, "Fertility (meter)", SoilScience.fmt(latest.fertility), "Indeks meter terpisah; bukan kelas kesuburan agronomi")
        }
        body.addView(measured)

        val data = card(); data.addView(label("Diagnostik Frame USB", 15f, TEXT, true))
        rawDataLabel = label(rawHex, 11f, MUTED, false); data.addView(rawDataLabel)
        data.addView(label("Perangkat dikenali dari VID/PID CH34x dan dibuka melalui driver USB-serial. Soil-IntelliSense membaca register Modbus RTU unit 1 pada 9600 baud, 8-N-1: fungsi FC04 menjadi prioritas, FC03 sebagai fallback, dengan pemeriksaan CRC-16. Delapan register dipetakan ke kelembapan, suhu, EC, pH, N, P, K, dan indeks kesuburan. Sampel live diperbarui tiap respons; riwayat lokal disimpan maksimal satu kali per menit.", 11f, MUTED, false))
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
        val allFarms = db.farms()
        val activeFarm = db.activeFarm()
        addPageIntro(body, "Riwayat Pengukuran", "Filter berdasarkan lahan, parameter, dan tanggal.")
        val farmLabels = listOf("Semua lahan") + allFarms.map { "${it.name} · ${SoilScience.cropLabel(it.cropCode, db)}" }
        val farmIds = listOf<Long?>(null) + allFarms.map { it.id }
        val farmSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, farmLabels)
            setSelection(farmIds.indexOf(historyFarmFilterId).coerceAtLeast(0))
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val selectedId = farmIds[position]
                    if (historyFarmFilterId != selectedId) { historyFarmFilterId = selectedId; render() }
                }
            }
        }
        body.addView(label("Pilih lahan", 11f, MUTED, true))
        body.addView(farmSpinner)
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Semua", "NPK", "pH", "EC").forEach { f ->
            filters.addView(actionButton(if (historyFilter == f) "● $f" else f) { historyFilter = f; render() }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        body.addView(filters)
        val dateActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dateActions.addView(actionButton(historyFromDay?.let { "Dari ${SimpleDateFormat("d MMM yy", Locale("id", "ID")).format(Date(it))}" } ?: "Tanggal awal") {
            showDayPicker(historyFromDay) { historyFromDay = it; if (historyToDay != null && historyToDay!! < it) historyToDay = it; render() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        dateActions.addView(actionButton(historyToDay?.let { "Sampai ${SimpleDateFormat("d MMM yy", Locale("id", "ID")).format(Date(it))}" } ?: "Tanggal akhir") {
            showDayPicker(historyToDay) { historyToDay = it; if (historyFromDay != null && it < historyFromDay!!) historyFromDay = it; render() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(dateActions)
        if (historyFarmFilterId != null || historyFromDay != null || historyToDay != null || historyFilter != "Semua") {
            body.addView(actionButton("Reset semua filter") {
                historyFarmFilterId = null; historyFromDay = null; historyToDay = null; historyFilter = "Semua"; render()
            })
        }
        val records = db.readings(historyFarmFilterId, 5000).filter { r ->
            val matchesParameter = when (historyFilter) {
                "NPK" -> r.nitrogen != null || r.phosphorus != null || r.potassium != null
                "pH" -> r.ph != null
                "EC" -> r.ec != null
                else -> true
            }
            matchesParameter && (historyFromDay == null || r.measuredAt >= historyFromDay!!) && (historyToDay == null || r.measuredAt <= dayEnd(historyToDay!!))
        }
        body.addView(label("${records.size} pengukuran ditemukan", 11f, MUTED, true))
        if (records.isEmpty()) addEmpty(body, "Tidak ada riwayat sesuai filter", "Ubah pilihan lahan, parameter, atau rentang tanggal.")
        records.forEach { r ->
            val recordFarm = db.farm(r.farmId)
            val c = card()
            c.addView(label(formatDate(r.measuredAt), 13f, TEXT, true))
            c.addView(label(recordFarm?.name ?: "Lahan dihapus", 11f, MUTED, false))
            c.addView(label("N:${SoilScience.fmt(r.nitrogen)}  P:${SoilScience.fmt(r.phosphorus)}  K:${SoilScience.fmt(r.potassium)}", 12f, TEXT, true))
            c.addView(label("pH:${SoilScience.fmt(r.ph, 2)}  EC:${SoilScience.fmt(r.ec)} ${if (r.ecUnit == "ds") "dS/m" else "µS/cm"}", 12f, MUTED, false))
            c.addView(label("Suhu tanah: ${SoilScience.fmt(r.temperature, 1)} °C  ·  Kelembapan: ${SoilScience.fmt(r.moisture, 1)} %", 11f, TEXT, false))
            c.addView(label("Fertility meter: ${SoilScience.fmt(r.fertility, 0)} (indeks alat)", 11f, MUTED, false))
            if (r.calibrationApplied.isNotBlank()) c.addView(label("Kalibrasi diterapkan: ${r.calibrationApplied}", 10f, GREEN, false))
            else if (r.source.contains("usb-soil-meter-8in1")) c.addView(label("Tidak ada parameter yang dikoreksi pada rekaman ini.", 10f, MUTED, false))
            c.addView(label(r.source.uppercase(Locale.ROOT), 9f, GREEN, true))
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(actionButton("✎ Edit") { showReadingEditDialog(r) }, LinearLayout.LayoutParams(0, -2, 1f))
            actions.addView(actionButton("Hapus") {
                androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Hapus riwayat?")
                    .setMessage("Data pengukuran ${formatDate(r.measuredAt)} akan dihapus permanen.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Hapus") { _, _ -> db.deleteReading(r.id); if (analysisReadingId == r.id) analysisReadingId = null; toast("Riwayat dihapus."); render() }
                    .show()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            c.addView(actions)
            body.addView(c)
        }
        body.addView(actionButton("＋ Tambah Pengukuran") { if (activeFarm == null) toast("Pilih lahan dahulu.") else navigate(Screen.MEASURE) })
    }

    private fun showAnalysisHistoryPicker() {
        val records = db.readings(null, 500)
        if (records.isEmpty()) { toast("Belum ada data pengukuran pada riwayat."); return }
        val labels = records.map { r ->
            val farmName = db.farm(r.farmId)?.name ?: "Lahan dihapus"
            "${formatDate(r.measuredAt)} · $farmName · pH ${SoilScience.fmt(r.ph, 2)} · N ${SoilScience.fmt(r.nitrogen)}"
        }.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Pilih data riwayat untuk analisis pupuk")
            .setItems(labels) { _, which -> analysisReadingId = records[which].id; render() }
            .setNegativeButton("Batal", null).show()
    }

    private fun showReadingEditDialog(existing: SoilReading) {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(4), dp(18), 0) }
        fun edit(title: String, value: Double?, allowNegative: Boolean = false): EditText {
            container.addView(label(title, 11f, MUTED, true))
            return EditText(this).apply {
                setSingleLine(true); textSize = 14f; setText(value?.toString() ?: "")
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or if (allowNegative) android.text.InputType.TYPE_NUMBER_FLAG_SIGNED else 0
                container.addView(this)
            }
        }
        val n = edit("N tersedia (mg/kg)", existing.nitrogen)
        val p = edit("P (mg/kg)", existing.phosphorus)
        val k = edit("K (mg/kg)", existing.potassium)
        val ph = edit("pH (0–14)", existing.ph)
        val ec = edit("EC (${if (existing.ecUnit == "ds") "dS/m" else "µS/cm"})", existing.ec)
        val moisture = edit("Kelembapan (%)", existing.moisture)
        val temperature = edit("Suhu tanah (°C)", existing.temperature, true)
        val fertility = edit("Fertility meter", existing.fertility)
        val note = EditText(this).apply { hint = "Catatan"; setText(existing.note); textSize = 14f; container.addView(this) }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Edit data pengukuran")
            .setView(ScrollView(this).apply { addView(container) })
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ ->
                fun number(v: EditText) = v.text.toString().trim().replace(',', '.').takeIf { it.isNotEmpty() }?.toDoubleOrNull()
                val newPh = number(ph)
                if (newPh != null && newPh !in 0.0..14.0) { toast("pH harus berada pada rentang 0–14."); return@setPositiveButton }
                val farm = db.farm(existing.farmId)
                if (farm == null) { toast("Lahan asal data tidak ditemukan."); return@setPositiveButton }
                val updated = existing.copy(nitrogen=number(n), phosphorus=number(p), potassium=number(k), ph=newPh, ec=number(ec), moisture=number(moisture), temperature=number(temperature), fertility=number(fertility), note=note.text.toString())
                db.updateReading(updated)
                toast("Riwayat berhasil diperbarui.")
                render()
            }.show()
    }

    private fun renderReport(body: LinearLayout) {
        addPageIntro(body, "Laporan", "Buat laporan PDF, lalu buka kembali atau hapus dari arsip laporan tersimpan.")
        val records = db.readings(null, 5000)
        if (records.isNotEmpty()) {
            val selected = reportReadingId?.let { id -> records.firstOrNull { it.id == id } }
                ?: records.firstOrNull().also { reportReadingId = it?.id }
            val farm = selected?.let { db.farm(it.farmId) }
            if (selected != null && farm != null) {
                val selection = card()
                selection.addView(label("DATA SUMBER LAPORAN", 12f, MUTED, true))
                selection.addView(label(farm.name, 16f, TEXT, true))
                selection.addView(label("${SoilScience.cropLabel(farm.cropCode, db)} · ${formatDate(selected.measuredAt)}", 12f, MUTED, false))
                selection.addView(label("pH ${SoilScience.fmt(selected.ph, 2)} · EC ${SoilScience.fmt(selected.ec)} ${if (selected.ecUnit == "ds") "dS/m" else "µS/cm"}", 12f, TEXT, false))
                body.addView(selection)
                body.addView(actionButton("Pilih Lahan / Tanggal Pengukuran") { showReportReadingPicker() })
                body.addView(actionButton("Buat & Simpan Laporan PDF") { saveReportPdf(farm, selected, SoilScience.recommendation(farm, selected, db)) })
            } else addEmpty(body, "Data pengukuran tidak tersedia", "Pilih pengukuran lain dari riwayat.")
        } else {
            addEmpty(body, "Data laporan belum tersedia", "Simpan pengukuran terlebih dahulu melalui menu Pengukuran.")
        }
        body.addView(actionButton("Ekspor Semua Riwayat CSV") { exportCsv() })

        val archive = card()
        archive.addView(label("ARSIP LAPORAN TERSIMPAN", 15f, TEXT, true))
        val saved = db.savedReports()
        archive.addView(label("${saved.size} laporan tersimpan di perangkat ini", 11f, MUTED, false))
        if (saved.isEmpty()) {
            archive.addView(label("Laporan PDF yang dibuat akan otomatis muncul di sini dan dapat dibuka kembali.", 12f, MUTED, false))
        } else saved.forEach { report ->
            val item = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(10), dp(10), dp(10)); background = rounded(intArrayOf(0xFFF5F8F4.toInt(), 0xFFF5F8F4.toInt()), 10) }
            item.addView(label(report.title, 13f, TEXT, true))
            item.addView(label("${report.farmName} · ${report.cropLabel}", 11f, MUTED, false))
            item.addView(label("Pengukuran ${formatDate(report.measuredAt)} · dibuat ${formatDate(report.createdAt)}", 10f, MUTED, false))
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(actionButton("Buka / Review PDF") { openSavedReport(report) }, LinearLayout.LayoutParams(0, -2, 1f))
            actions.addView(actionButton("Hapus") { confirmDeleteSavedReport(report) }, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(actions)
            archive.addView(item)
            val gap = View(this); archive.addView(gap, LinearLayout.LayoutParams(1, dp(7)))
        }
        body.addView(archive)
    }

    private fun openSavedReport(report: SavedReport) {
        val file = File(report.filePath)
        if (!file.isFile) { toast("File PDF tidak ditemukan. Hapus arsip yang rusak atau buat laporan baru."); return }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val view = Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, "application/pdf"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            startActivity(Intent.createChooser(view, "Review laporan Soil-IntelliSense"))
        } catch (e: Exception) { toast("Tidak ada aplikasi pembaca PDF atau file tidak dapat dibuka: ${e.message}") }
    }

    private fun confirmDeleteSavedReport(report: SavedReport) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Hapus laporan tersimpan?")
            .setMessage("${report.title}\nFile PDF dan catatan arsip laporan ini akan dihapus. Data pengukuran asli tidak terpengaruh.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                try { File(report.filePath).delete() } catch (_: Exception) {}
                db.deleteSavedReport(report.id)
                toast("Laporan dihapus dari arsip.")
                render()
            }.show()
    }

    private fun showReportReadingPicker() {
        val records = db.readings(null, 5000)
        if (records.isEmpty()) { toast("Belum ada data pengukuran untuk laporan."); return }
        val labels = records.map { reading ->
            val farmName = db.farm(reading.farmId)?.name ?: "Lahan dihapus"
            "${farmName} · ${formatDate(reading.measuredAt)} · pH ${SoilScience.fmt(reading.ph, 2)}"
        }.toTypedArray()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Pilih pengukuran untuk laporan PDF")
            .setItems(labels) { _, which -> reportReadingId = records[which].id; render() }
            .setNegativeButton("Batal", null)
            .show()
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
        data.addView(actionButton("Buat Backup Database (.zip)") {
            backupCreateLauncher.launch("Soil-IntelliSense_Backup_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}.zip")
        })
        data.addView(actionButton("Pulihkan dari Backup (.zip)") {
            backupRestoreLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
        })
        data.addView(label("Backup mencakup profil lahan, seluruh pengukuran, kalibrasi, pengaturan lokal, dan referensi agronomi. File diperiksa checksum dan integritas SQLite sebelum pemulihan.", 11f, MUTED, false))
        body.addView(data)

        val reminder = card()
        reminder.addView(label("PENGINGAT KEGIATAN KEBUN", 15f, TEXT, true))
        val reminderAt = db.setting("reminder_at").toLongOrNull() ?: 0L
        val reminderMessage = db.setting("reminder_message", "Jadwal pemupukan")
        reminder.addView(label(if (reminderAt > System.currentTimeMillis()) "Terjadwal: ${SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(reminderAt))} · $reminderMessage" else "Belum ada pengingat aktif.", 12f, MUTED, false))
        reminder.addView(actionButton("Atur Pengingat Pemupukan / Kegiatan") { showSoilReminderDialog() })
        if (reminderAt > System.currentTimeMillis()) reminder.addView(actionButton("Batalkan Pengingat") {
            SoilReminderScheduler.cancel(this); render(); toast("Pengingat dibatalkan.")
        })
        reminder.addView(label("Pengingat disimpan secara lokal dan dijadwalkan ulang setelah perangkat dinyalakan kembali. Waktu notifikasi mengikuti kebijakan hemat baterai Android.", 11f, MUTED, false))
        body.addView(reminder)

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

    private fun restoreDatabaseFrom(uri: Uri) {
        var helperClosed = false
        var rollbackReady = false
        var candidate: File? = null
        runCatching {
            val input = contentResolver.openInputStream(uri) ?: error("Tidak dapat membaca file backup.")
            candidate = input.use { LocalDatabaseBackup.validateAndExtract(this, it) }
            val target = getDatabasePath("soil_intellisense_native.db")
            target.parentFile?.mkdirs()
            val rollback = File(target.parentFile, target.name + ".rollback")
            val staged = File(target.parentFile, target.name + ".restore")
            rollback.delete(); staged.delete()
            db.close(); helperClosed = true
            try {
                File(target.parentFile, target.name + "-wal").delete()
                File(target.parentFile, target.name + "-shm").delete()
                File(target.parentFile, target.name + "-journal").delete()
                if (target.exists()) {
                    check(target.renameTo(rollback)) { "Database lama tidak dapat diamankan; pemulihan dibatalkan." }
                    rollbackReady = true
                }
                candidate!!.copyTo(staged, overwrite = true)
                check(staged.renameTo(target)) { "File database hasil backup tidak dapat dipasang." }
                db = SoilIntelliSenseLocalDb(this); helperClosed = false
                db.readableDatabase // open and run idempotent reference seed
                db.farms(); db.calibrations()
                LocalDatabaseBackup.restoreSavedReportFiles(this, candidate!!, db)
                SoilReminderScheduler.restoreAfterBoot(this)
                rollback.delete(); candidate!!.delete()
                File(candidate!!.parentFile, "restore-manifest.json").delete()
                File(candidate!!.parentFile, "reports").deleteRecursively()
                "Database berhasil dipulihkan. Lahan: ${db.farms().size}, kalibrasi: ${db.calibrations().size}."
            } catch (failure: Exception) {
                if (!helperClosed) db.close()
                staged.delete()
                if (rollbackReady && rollback.exists()) {
                    target.delete()
                    check(rollback.renameTo(target)) { "Pemulihan gagal dan database lama tidak dapat dikembalikan: ${failure.message}" }
                }
                db = SoilIntelliSenseLocalDb(this); helperClosed = false
                db.readableDatabase
                throw failure
            }
        }.onSuccess { message -> render(); toast(message) }
            .onFailure {
                if (helperClosed) { db = SoilIntelliSenseLocalDb(this); db.readableDatabase }
                candidate?.delete()
                File(cacheDir, "soil-restore/restore-manifest.json").delete()
                File(cacheDir, "soil-restore/reports").deleteRecursively()
                toast("Pemulihan dibatalkan: ${it.message}")
            }
    }

    private fun showSoilReminderDialog(defaultMessage: String = "Jadwal pemupukan lahan") {
        val now = Calendar.getInstance()
        DatePickerDialog(this, { _, year, month, day ->
            val date = Calendar.getInstance().apply { set(year, month, day) }
            TimePickerDialog(this, { _, hour, minute ->
                date.set(Calendar.HOUR_OF_DAY, hour); date.set(Calendar.MINUTE, minute); date.set(Calendar.SECOND, 0); date.set(Calendar.MILLISECOND, 0)
                if (date.timeInMillis <= System.currentTimeMillis()) { toast("Waktu pengingat harus lebih besar dari waktu sekarang."); return@TimePickerDialog }
                val field = EditText(this).apply { setText(defaultMessage); hint = "Contoh: Pemupukan kelapa sawit Blok A" }
                androidx.appcompat.app.AlertDialog.Builder(this)
                    .setTitle("Keterangan pengingat")
                    .setView(field)
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Simpan") { _, _ ->
                        val message = field.text.toString().trim().ifBlank { "Jadwal pemupukan / kegiatan kebun" }
                        SoilReminderScheduler.schedule(this, date.timeInMillis, message)
                        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        }
                        render(); toast("Pengingat disimpan: ${SimpleDateFormat("dd MMM yyyy, HH:mm", Locale("id", "ID")).format(date.time)}")
                    }.show()
            }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show()
        }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).apply {
            datePicker.minDate = System.currentTimeMillis()
        }.show()
    }

    private fun renderAbout(body: LinearLayout) {
        addPageIntro(body, "Tentang Soil-IntelliSense", "Soil Intelligence")
        val c = card(); c.addView(label("Soil-IntelliSense Native Android v1.6.5", 18f, GREEN, true)); c.addView(label("Aplikasi pemantauan kondisi tanah, interpretasi kesuburan, rekomendasi pemupukan, dan pencatatan pengukuran.", 13f, TEXT, false)); c.addView(label("Dibangun untuk mendukung pengamatan lapangan dan penyimpanan data lokal.", 12f, MUTED, false)); body.addView(c)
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
        top.addView(label("❧  Soil-IntelliSense", 21f, 0xFFFFFFFF.toInt(), true)); top.addView(label("Native Android · v1.6.5", 11f, 0xFFDDF2E5.toInt(), false)); panel.addView(top)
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
        val categoryNames = CropReferenceSeed.categoryCodes.keys.toList()
        val initialCropCode = existing?.cropCode ?: "coconut_dalam"
        val initialCategory = CropReferenceSeed.categoryCodes.entries.firstOrNull { initialCropCode in it.value }?.key ?: "Tanaman Perkebunan"
        val categorySpinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, categoryNames) }
        categorySpinner.setSelection(categoryNames.indexOf(initialCategory).coerceAtLeast(0))
        val cropCodes = mutableListOf<String>()
        val cropSpinner = Spinner(this)
        fun loadCrops(category: String, preferredCode: String? = null) {
            cropCodes.clear()
            cropCodes.addAll(CropReferenceSeed.categoryCodes[category] ?: CropReferenceSeed.categoryCodes.getValue("Tanaman Perkebunan"))
            cropSpinner.adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, cropCodes.map { SoilScience.cropLabel(it, db) })
            cropSpinner.setSelection(cropCodes.indexOf(preferredCode).takeIf { it >= 0 } ?: 0)
        }
        loadCrops(initialCategory, initialCropCode)
        val ageTitleView = label(if (SoilScience.isSeasonalCrop(initialCropCode)) "Umur tanaman (bulan sejak tanam)" else "Umur tanaman (tahun)", 12f, MUTED, true)
        val age = field(if (SoilScience.isSeasonalCrop(initialCropCode)) "Umur tanaman (bulan sejak tanam)" else "Umur tanaman (tahun)", existing?.plantAge?.toString() ?: if (SoilScience.isSeasonalCrop(initialCropCode)) "0" else "5", true)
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
        val profile = db.cropProfile(initialCropCode)
        val population = field("Populasi acuan tanaman/rumpun per ha (untuk dosis pupuk)", (existing?.population ?: profile?.population ?: SoilScience.population(initialCropCode, db)).toString(), true)
        fun referenceText(cropCode: String): String {
            val p = db.cropProfile(cropCode) ?: return "Acuan jarak tanam belum tersedia; masukkan jarak sesuai SOP varietas/lokasi."
            return "Acuan jarak: ${p.spacing}. Populasi referensi: ${SoilScience.fmt(p.population, 0)} tanaman/rumpun per ha. ${p.populationNote}\nSumber: ${p.source}"
        }
        val plantingReference = label(referenceText(initialCropCode), 11f, MUTED, false)
        val defaultSpacing = PlantingMath.defaultSpacing(initialCropCode)
        val rowSpacing = field("Jarak antarbaris (m)", (existing?.rowSpacingM?.takeIf { it > 0 } ?: defaultSpacing.first).toString(), true)
        val plantSpacing = field("Jarak dalam baris (m)", (existing?.plantSpacingM?.takeIf { it > 0 } ?: defaultSpacing.second).toString(), true)
        val patternOptions = listOf("Persegi/persegi panjang" to "rectangular", "Segitiga/hexagonal" to "triangular")
        val defaultPattern = if (initialCropCode in setOf("coconut_dalam", "coconut_hybrid", "coconut_genjah", "oilpalm")) "triangular" else "rectangular"
        val patternSpinner = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, patternOptions.map { it.first }) }
        patternSpinner.setSelection(patternOptions.indexOfFirst { it.second == (existing?.plantingPattern ?: defaultPattern) }.coerceAtLeast(0))
        val effectiveArea = field("Luas efektif tertanami (%) · default 85", (existing?.effectiveAreaPct ?: 85.0).toString(), true)
        val establishment = field("Perkiraan tanaman hidup (%) · default 90", (existing?.establishmentPct ?: 90.0).toString(), true)
        val seedReserve = field("Cadangan benih/bibit (%) · default 10", (existing?.seedReservePct ?: 10.0).toString(), true)
        val plantingPreview = label("Estimasi jumlah tanaman akan tampil setelah luas dan jarak diisi.", 12f, MUTED, false)
        val region = field("Wilayah / zona rekomendasi", existing?.region ?: "Jawa")
        val address = field("Lokasi / alamat kebun", existing?.address ?: "")
        val buffer = field("Buffer capacity (cmolc/kg/pH) · default 1,0 asumsi", (existing?.bufferCapacity ?: 1.0).toString(), true)
        val bd = field("Bobot isi / bulk density (g/cm³) · default 1,2", (existing?.bulkDensity ?: 1.2).toString(), true)
        val depth = field("Kedalaman perlakuan (cm) · default 30", (existing?.limeDepthCm ?: 30.0).toString(), true)
        val radius = field("Radius piringan dolomit (m) · default otomatis menurut umur", (existing?.limeRadiusM ?: SoilScience.limeRadius(existing?.cropCode ?: "coconut_dalam", existing?.plantAge ?: 5.0, db)).toString(), true)
        val cce = field("CCE dolomit (%) · gunakan label/sertifikat", (existing?.dolomiteCce ?: 100.0).toString(), true)
        val notes = field("Catatan tanah, varietas, klon, penaung, produktivitas", existing?.notes ?: "")
        addField("Nama lahan", name); addField("Kelompok tanaman", categorySpinner); addField("Komoditas", cropSpinner)
        container.addView(ageTitleView); container.addView(age); addField("Luas lahan", area)
        addField("Fase tanaman", phaseSpinner); addField("Jenis tanah (khusus sawit mineral/gambut)", soilSpinner); addField("Grade NPK untuk simulasi substitusi", npkSpinner)
        addField("Populasi acuan", population); container.addView(plantingReference)
        addField("Pola tanam", patternSpinner); addField("Jarak antarbaris", rowSpacing); addField("Jarak dalam baris", plantSpacing)
        addField("Luas efektif tertanami", effectiveArea); addField("Perkiraan tanaman hidup", establishment); addField("Cadangan benih/bibit", seedReserve)
        container.addView(plantingPreview); addField("Wilayah", region); addField("Alamat", address)
        addField("Parameter pengapuran piringan (khusus tanaman tahunan; diabaikan untuk semusim)", buffer); addField("Bobot isi", bd); addField("Kedalaman tanah", depth); addField("Radius piringan", radius); addField("CCE dolomit", cce); addField("Catatan", notes)
        val scroll = ScrollView(this).apply { addView(container) }
        fun readNumber(e: EditText, fallback: Double): Double = e.text.toString().trim().replace(',', '.').toDoubleOrNull() ?: fallback
        fun refreshPlantingPreview() {
            val a = readNumber(area, 0.0); val r = readNumber(rowSpacing, 0.0); val q = readNumber(plantSpacing, 0.0)
            val eff = readNumber(effectiveArea, 85.0); val survival = readNumber(establishment, 90.0); val reserve = readNumber(seedReserve, 10.0)
            if (a > 0 && r > 0 && q > 0 && eff in 1.0..100.0 && survival in 1.0..100.0 && reserve in 0.0..50.0) {
                runCatching { PlantingMath.estimate(a, r, q, eff, survival, reserve, patternOptions.getOrNull(patternSpinner.selectedItemPosition)?.second ?: "rectangular") }.onSuccess { e ->
                    plantingPreview.text = "Luas efektif: ${SoilScience.fmt(e.effectiveAreaM2, 0)} m²\n" +
                        "Titik tanam: ${SoilScience.fmt(e.theoreticalPlants.toDouble(), 0)}\n" +
                        "Perkiraan tanaman hidup: ${SoilScience.fmt(e.expectedEstablished.toDouble(), 0)}\n" +
                        "Kebutuhan benih/bibit (+cadangan): ${SoilScience.fmt(e.seedlingRequirement.toDouble(), 0)}\n" +
                        "Kepadatan teoritis: ${SoilScience.fmt(e.densityPerHa, 0)} titik/ha. Area jalan, parit, batas, dan bangunan dikurangi melalui luas efektif."
                }
            } else plantingPreview.text = "Masukkan luas lahan dan jarak tanam yang valid untuk menghitung jumlah tanaman."
        }
        patternSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) { refreshPlantingPreview() }
        }
        listOf(area, rowSpacing, plantSpacing, effectiveArea, establishment, seedReserve).forEach { edit ->
            edit.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refreshPlantingPreview() }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        refreshPlantingPreview()
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this).setTitle(if (existing == null) "Tambah Lahan" else "Edit Lahan")
            .setView(scroll).setNegativeButton("Batal", null).setPositiveButton("Simpan", null).create()
        dialog.setOnShowListener {
            dialog.getButton(-1).setOnClickListener {
                fun n(e: EditText): Double? = e.text.toString().trim().replace(',', '.').toDoubleOrNull()
                val farmName = name.text.toString().trim(); val plantAge = n(age); val areaValue = n(area) ?: 0.0
                val code = cropCodes.getOrNull(cropSpinner.selectedItemPosition) ?: existing?.cropCode ?: "coconut_dalam"
                val seasonal = SoilScience.isSeasonalCrop(code)
                val pop = n(population) ?: SoilScience.population(code, db)
                val rowM = n(rowSpacing) ?: 0.0; val plantM = n(plantSpacing) ?: 0.0
                val effectivePct = n(effectiveArea) ?: 85.0; val survivalPct = n(establishment) ?: 90.0; val reservePct = n(seedReserve) ?: 10.0
                val bufferValue = n(buffer) ?: 1.0; val bdValue = n(bd) ?: 1.2; val depthValue = n(depth) ?: 30.0
                val radiusValue = n(radius) ?: SoilScience.limeRadius(code, plantAge ?: 0.0, db); val cceValue = n(cce) ?: 100.0
                if (farmName.isBlank() || plantAge == null || plantAge < 0 || (seasonal && plantAge > 36.0) || areaValue < 0 || pop <= 0 || rowM <= 0 || plantM <= 0 || effectivePct !in 1.0..100.0 || survivalPct !in 1.0..100.0 || reservePct !in 0.0..50.0 || bufferValue <= 0 || bdValue <= 0 || depthValue <= 0 || (!seasonal && radiusValue <= 0) || cceValue <= 0) {
                    toast(if (seasonal) "Periksa nama, umur (0–36 bulan), luas, populasi, jarak/pola tanam, luas efektif, tanaman hidup, dan cadangan bibit." else "Periksa nama, umur, luas, populasi, jarak/pola tanam, persentase dan parameter pengapuran. Nilai harus valid."); return@setOnClickListener
                }
                val farm = FarmRecord(
                    id=existing?.id ?: 0, name=farmName, cropCode=code, cropLabel=SoilScience.cropLabel(code, db), areaHa=areaValue,
                    plantAge=plantAge, soilType=if (soilSpinner.selectedItemPosition == 1) "peat" else "mineral", phase=phaseSpinner.selectedItem.toString(),
                    population=pop, npkGrade=npkSpinner.selectedItem.toString(), bufferCapacity=bufferValue, bulkDensity=bdValue,
                    limeRadiusM=radiusValue, dolomiteCce=cceValue, active=existing?.active ?: db.farms().isEmpty(),
                    region=region.text.toString().trim().ifBlank { "Jawa" }, address=address.text.toString().trim(), notes=notes.text.toString().trim(), limeDepthCm=depthValue, rowSpacingM=rowM, plantSpacingM=plantM,
                    effectiveAreaPct=effectivePct, establishmentPct=survivalPct, seedReservePct=reservePct,
                    plantingPattern=patternOptions.getOrNull(patternSpinner.selectedItemPosition)?.second ?: "rectangular"
                )
                val id = db.saveFarm(farm); if (db.activeFarm() == null) db.setActiveFarm(id)
                dialog.dismiss(); render()
            }
        }
        dialog.show()
        categorySpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                val desired = existing?.cropCode?.takeIf { categoryNames.getOrNull(position)?.let { c -> it in (CropReferenceSeed.categoryCodes[c] ?: emptyList()) } == true }
                loadCrops(categoryNames[position], desired)
            }
        }
        var previousCropCode = initialCropCode
        cropSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                val code = cropCodes.getOrNull(position) ?: return
                val seasonal = SoilScience.isSeasonalCrop(code)
                val ageCaption = if (seasonal) "Umur tanaman (bulan sejak tanam)" else "Umur tanaman (tahun)"
                age.hint = ageCaption
                ageTitleView.text = ageCaption
                if (code != previousCropCode) {
                    if (seasonal != SoilScience.isSeasonalCrop(previousCropCode)) age.setText("0")
                    if (existing == null || code != existing.cropCode) population.setText(SoilScience.population(code, db).toString())
                    plantingReference.text = referenceText(code)
                    val spacing = PlantingMath.defaultSpacing(code)
                    rowSpacing.setText(spacing.first.toString()); plantSpacing.setText(spacing.second.toString())
                    val pattern = if (code in setOf("coconut_dalam", "coconut_hybrid", "coconut_genjah", "oilpalm")) "triangular" else "rectangular"
                    patternSpinner.setSelection(patternOptions.indexOfFirst { it.second == pattern }.coerceAtLeast(0))
                    val currentAge = age.text.toString().trim().replace(',', '.').toDoubleOrNull() ?: 0.0
                    radius.setText(SoilScience.limeRadius(code, currentAge, db).toString())
                    previousCropCode = code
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
            setUsbState("Izin USB sudah ada · membuka port serial CH34x ($usbDeviceInfo)…")
            if (usbOpening.compareAndSet(false, true)) usbOpenExecutor.execute { openUsbDevice(device) }
        }
    }

    private fun openUsbDevice(device: UsbDevice) {
        var opened: Ch34xSerialSession? = null
        try {
            if (destroyed) return
            if (!isSupportedSoilMeter(device)) throw IllegalStateException("VID/PID bukan Soil Meter CH34x yang dikenali.")
            if (!usbManager.hasPermission(device)) throw IllegalStateException("Izin USB Android belum diberikan.")
            usbDeviceInfo = "VID %04X / PID %04X · %d interface".format(Locale.US, device.vendorId, device.productId, device.interfaceCount)
            setUsbState("Izin diberikan · membuka perangkat dan mencari driver serial CH34x…")
            opened = Ch34xSerialSession.open(usbManager, device)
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
            setUsbState("Port serial CH34x terbuka · 9600 8-N-1 · DTR/RTS aktif · siap membaca register Modbus.")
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
            setUsbError("Gagal membuka/inisialisasi serial CH34x: ${e.message ?: e.javaClass.simpleName}")
            mainHandler.post { if (!destroyed) toast("USB terdeteksi, tetapi port serial gagal dibuka: ${e.message ?: "I/O error"}") }
            disconnectUsb(preserveError = true)
        } finally {
            usbOpening.set(false)
        }
    }

    /**
     * One serial worker owns BOTH write and read operations. The sample app uses
     * UsbSerialPort.write()/read() sequentially; concurrent TX/RX on the same CH34x
     * port would compete for its USB endpoints and can leave RX empty.
     */
    private fun startUsbReading(session: Ch34xSerialSession) {
        if (!usbConnected || usbSession !== session || destroyed) return
        if (usbPollWorkerSession === session && usbRxWorkerSession === session) return

        usbManualPollRequested = false
        usbRxWorkerSession = session
        usbPollWorkerSession = session
        setUsbState("PORT SERIAL SIAP · Modbus RTU 9600 8-N-1 · FC04 register 0x0000–0x0007.")
        try {
            usbReadExecutor.execute {
                try {
                    while (usbRxWorkerSession === session && usbConnected && usbSession === session && !destroyed) {
                        usbPollAttempts++
                        usbLastRxHex = "-"
                        usbLastError = ""
                        val result = try {
                            session.readMeasurement(
                                onTx = { request ->
                                    usbTxPackets++
                                    usbTxBytes += request.size.toLong()
                                    usbLastTxResult = request.size
                                    usbLastTxElapsed = SystemClock.elapsedRealtime()
                                    usbTxErrors = 0L
                                },
                                onRx = { bytes ->
                                    usbRxReads++
                                    usbRxBytes += bytes.size.toLong()
                                    usbLastRxElapsed = SystemClock.elapsedRealtime()
                                    val chunkHex = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                                    usbLastRxHex = (if (usbLastRxHex == "-") chunkHex else "$usbLastRxHex $chunkHex").takeLast(520)
                                },
                                onTimeout = { usbReadTimeouts++ }
                            )
                        } catch (io: Exception) {
                            usbTxErrors++
                            usbLastTxResult = -1
                            usbLastError = "Modbus serial I/O: ${io.javaClass.simpleName}: ${io.message ?: "I/O error"}"
                            null
                        }

                        if (!usbConnected || usbSession !== session || destroyed) break
                        if (result != null) {
                            val sample = SoilMeter8In1Protocol.sampleFromRegisters(result.registers, result.rawFrames)
                            if (sample != null) {
                                usbValidFrames++
                                usbBufferedBytes = 0
                                usbDroppedBytes = 0L
                                usbLastError = ""
                                onSoilMeterSample(sample)
                                usbStateMessage = "DATA LIVE · ${usbValidFrames} respons Modbus CRC valid · fungsi 0x%02X · 8 parameter terbaca.".format(result.functionCode)
                            } else {
                                usbStateMessage = "Respons register diterima tetapi pemetaan 8 parameter tidak valid."
                            }
                        } else {
                            usbStateMessage = if (usbLastTxResult < 0) {
                                "TX Modbus gagal pada port serial; periksa error terakhir dan koneksi USB."
                            } else {
                                "Request Modbus terkirim; belum ada respons CRC valid. Percobaan FC04 lalu FC03 dan baca blok 4+4."
                            }
                            if (usbLastRxHex == "-" && usbLastTxResult >= 0) {
                                usbLastError = "Belum ada byte RX dari port serial setelah request dikirim."
                            } else if (usbLastRxHex != "-" && usbLastError.isBlank()) {
                                usbLastError = "Byte RX ada tetapi belum membentuk frame Modbus dengan CRC valid untuk delapan register."
                            }
                        }
                        publishUsbDiagnostics()

                        // Match sample's one-second polling cadence without blocking the UI thread.
                        val sleepUntil = SystemClock.elapsedRealtime() + SoilMeter8In1Protocol.POLL_INTERVAL_MS
                        while (usbConnected && usbSession === session && !destroyed &&
                            !usbManualPollRequested && SystemClock.elapsedRealtime() < sleepUntil) {
                            try { Thread.sleep(20L) } catch (_: InterruptedException) {
                                Thread.currentThread().interrupt()
                                break
                            }
                        }
                        if (usbManualPollRequested) usbManualPollRequested = false
                    }
                } catch (e: Exception) {
                    if (usbConnected && usbSession === session && !destroyed) {
                        usbLastError = "CH34x serial reader: ${e.javaClass.simpleName}: ${e.message ?: "I/O error"}"
                        setUsbError("Pembacaan serial USB berhenti: $usbLastError")
                        mainHandler.post { if (!destroyed) toast("Pembacaan serial USB berhenti: ${e.message ?: "I/O error"}") }
                        disconnectUsb(preserveError = true)
                    }
                } finally {
                    if (usbRxWorkerSession === session) usbRxWorkerSession = null
                    if (usbPollWorkerSession === session) usbPollWorkerSession = null
                }
            }
        } catch (e: Exception) {
            usbRxWorkerSession = null
            usbPollWorkerSession = null
            throw IllegalStateException("Gagal menjalankan pembaca CH34x serial: ${e.message}", e)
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
                toast("Worker pembacaan Modbus serial dimulai ulang.")
            } catch (e: Exception) {
                setUsbError("Gagal memulai worker USB serial: ${e.message}")
            }
            return
        }
        usbManualPollRequested = true
        setUsbState("PEMBACAAN MANUAL DIMINTA · transaksi Modbus akan segera dijalankan.")
        toast("Pembacaan register Modbus dijadwalkan.")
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
            append("Serial worker (TX/RX berurutan): ").append(if (usbPollWorkerSession != null && usbRxWorkerSession != null) "AKTIF" else "TIDAK AKTIF").append('\n')
            append("Serial TX: ").append(usbPollAttempts).append(" siklus · ").append(usbTxPackets).append(" request sukses / ").append(usbTxBytes).append(" byte · gagal ").append(usbTxErrors).append(" · hasil terakhir ").append(usbLastTxResult).append(" byte · ").append(txAge).append('\n')
            append("Serial RX: ").append(usbRxReads).append(" chunk / ").append(usbRxBytes).append(" byte · timeout ").append(usbReadTimeouts).append(" · ").append(rxAge).append('\n')
            append("Respons Modbus CRC valid: ").append(usbValidFrames)
            if (usbLastRxHex != "-") append("\nRX terakhir (HEX): ").append(usbLastRxHex)
            if (usbLastError.isNotBlank()) append("\nDiagnostik: ").append(usbLastError)
            append("\nRequest utama: 01 04 00 00 00 08 F1 CC · fallback FC03: 01 03 00 00 00 08 44 0C")
            append("\nSerial: 9600 baud · 8 data · 1 stop · parity none · DTR=ON · RTS=ON")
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
        val createdAt = System.currentTimeMillis()
        val crop = SoilScience.cropLabel(farm.cropCode, db)
        val reportTitle = "Laporan Analisis Tanah - ${farm.name}"
        val safeFarm = farm.name.replace(Regex("[^A-Za-z0-9_-]+"), "_").take(32).ifBlank { "Lahan" }
        val file = File(getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: filesDir,
            "Soil_IntelliSense_${safeFarm}_${reading.measuredAt}_${createdAt}.pdf")
        val document = android.graphics.pdf.PdfDocument()
        try {
            file.parentFile?.mkdirs()
            val regular = Typeface.createFromAsset(assets, "fonts/liberation_sans_regular.ttf")
            val bold = Typeface.createFromAsset(assets, "fonts/liberation_sans_bold.ttf")
            val pageWidth = 595; val pageHeight = 842
            val margin = 42f; val contentWidth = pageWidth - margin * 2
            var pageNumber = 0
            var page: android.graphics.pdf.PdfDocument.Page? = null
            var canvas: Canvas? = null
            var y = 0f
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF26332B.toInt(); textSize = 11f; typeface = regular }
            val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF183B28.toInt(); textSize = 11f; typeface = bold }
            val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF65736A.toInt(); textSize = 9f; typeface = regular }
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF176B3A.toInt(); textSize = 14f; typeface = bold }
            val headerBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF183B28.toInt(); textSize = 9f; typeface = bold }
            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFDCE6DE.toInt(); strokeWidth = 1f }
            val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEAF3EC.toInt() }

            fun beginPage() {
                pageNumber++
                val info = android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
                page = document.startPage(info); canvas = page!!.canvas
                canvas!!.drawRect(0f, 0f, pageWidth.toFloat(), 8f, Paint().apply { color = 0xFF176B3A.toInt() })
                canvas!!.drawText("SOIL-INTELLISENSE", margin, 30f, headerBoldPaint)
                canvas!!.drawText("LAPORAN ANALISIS TANAH", pageWidth - margin - 145f, 30f, mutedPaint)
                canvas!!.drawLine(margin, 42f, pageWidth - margin, 42f, linePaint)
                y = 66f
            }
            fun finishPage() {
                val c = canvas ?: return
                c.drawLine(margin, 805f, pageWidth - margin, 805f, linePaint)
                c.drawText("Soil-IntelliSense · Dokumen analisis untuk referensi pengelolaan lahan", margin, 821f, mutedPaint)
                val pageText = "Halaman $pageNumber"
                c.drawText(pageText, pageWidth - margin - mutedPaint.measureText(pageText), 821f, mutedPaint)
                document.finishPage(page!!); page = null; canvas = null
            }
            fun ensureSpace(height: Float) { if (y + height > 785f) { finishPage(); beginPage() } }
            fun wrapped(text: String, paint: Paint = bodyPaint, indent: Float = 0f, lineGap: Float = 5f) {
                val value = text.ifBlank { "-" }
                var offset = 0
                while (offset < value.length) {
                    val available = value.substring(offset)
                    val count = paint.breakText(available, true, contentWidth - indent, null).coerceAtLeast(1)
                    val piece = available.substring(0, count).trimEnd()
                    ensureSpace(paint.textSize + lineGap)
                    canvas!!.drawText(piece, margin + indent, y, paint)
                    y += paint.textSize + lineGap
                    offset += count
                    while (offset < value.length && value[offset].isWhitespace()) offset++
                }
            }
            fun section(title: String) {
                ensureSpace(34f)
                y += 6f
                canvas!!.drawRoundRect(margin, y - 14f, pageWidth - margin, y + 8f, 4f, 4f, accentPaint)
                wrapped(title.uppercase(Locale("id", "ID")), boldPaint)
                y += 4f
            }
            fun field(labelText: String, value: String) {
                val paint = bodyPaint
                val prefix = "$labelText: "
                ensureSpace(18f)
                canvas!!.drawText(prefix, margin, y, boldPaint)
                val words = value.ifBlank { "-" }
                val firstWidth = contentWidth - boldPaint.measureText(prefix)
                val firstCount = paint.breakText(words, true, firstWidth, null).coerceAtLeast(1)
                canvas!!.drawText(words.substring(0, firstCount), margin + boldPaint.measureText(prefix), y, paint)
                y += 16f
                var offset = firstCount
                while (offset < words.length) {
                    while (offset < words.length && words[offset].isWhitespace()) offset++
                    if (offset >= words.length) break
                    val count = paint.breakText(words.substring(offset), true, contentWidth - 12f, null).coerceAtLeast(1)
                    ensureSpace(16f)
                    canvas!!.drawText(words.substring(offset, offset + count), margin + 12f, y, paint)
                    y += 16f; offset += count
                }
            }

            beginPage()
            wrapped("LAPORAN ANALISIS TANAH", titlePaint, lineGap = 7f)
            wrapped("Soil-IntelliSense · ${formatDate(createdAt)}", mutedPaint)
            y += 8f
            section("1. Identitas lahan dan pengukuran")
            field("Nama lahan", farm.name)
            field("Komoditas", crop)
            field("Umur tanaman", "${SoilScience.ageDisplay(farm)} · fase ${farm.phase}")
            field("Luas lahan", "${SoilScience.fmt(farm.areaHa, 2)} ha")
            field("Populasi acuan", "${SoilScience.fmt(farm.population, 0)} tanaman/ha")
            field("Pola dan jarak tanam", "${if (farm.plantingPattern == "triangular") "Segitiga" else "Persegi/persegi panjang"}: ${SoilScience.fmt(farm.rowSpacingM, 2)} × ${SoilScience.fmt(farm.plantSpacingM, 2)} m")
            if (farm.areaHa > 0 && farm.rowSpacingM > 0 && farm.plantSpacingM > 0) {
                runCatching { PlantingMath.estimate(farm.areaHa, farm.rowSpacingM, farm.plantSpacingM, farm.effectiveAreaPct, farm.establishmentPct, farm.seedReservePct, farm.plantingPattern) }.getOrNull()?.let { plan ->
                    field("Luas efektif tertanami", "${SoilScience.fmt(plan.effectiveAreaM2, 0)} m² (${SoilScience.fmt(farm.effectiveAreaPct, 0)}% luas lahan)")
                    field("Estimasi titik tanam", SoilScience.fmt(plan.theoreticalPlants.toDouble(), 0))
                    field("Estimasi tanaman hidup", SoilScience.fmt(plan.expectedEstablished.toDouble(), 0))
                    field("Kebutuhan benih/bibit termasuk cadangan", SoilScience.fmt(plan.seedlingRequirement.toDouble(), 0))
                }
            }
            field("Tanggal pengukuran", formatDate(reading.measuredAt))
            field("Sumber data", if (reading.source.equals("usb", true)) "USB Soil Meter 8-in-1" else "Input manual")
            section("2. Hasil pengukuran dan interpretasi")
            val nAssessment = SoilScience.nitrogenAssessment(reading, db)
            field("Kelembapan tanah", "${SoilScience.fmt(reading.moisture, 1)} %")
            field("Suhu tanah", "${SoilScience.fmt(reading.temperature, 1)} °C")
            field("N-tersedia", "${SoilScience.fmt(nAssessment.availableMgKg)} mg/kg · ${nAssessment.classLabel}")
            field("Estimasi N-total", "${SoilScience.fmt(nAssessment.estimatedTotalPct, 4)} % · ${nAssessment.note}")
            field("Fosfor (P)", "${SoilScience.fmt(reading.phosphorus)} mg/kg · ${SoilScience.phosphorusClass(reading.phosphorus, reading.pMethod, db).label}")
            field("Kalium (K)", "${SoilScience.fmt(reading.potassium)} mg/kg · ${SoilScience.potassiumClass(reading.potassium, reading.kMethod, db).label}")
            field("pH tanah", "${SoilScience.fmt(reading.ph, 2)} · ${SoilScience.phClass(reading.ph, db).label}")
            field("EC", "${SoilScience.fmt(reading.ec)} ${if (reading.ecUnit == "ds") "dS/m" else "µS/cm"} · ${SoilScience.ecClass(reading, db).label}")
            if (reading.fertility != null) field("Indeks kesuburan meter", "${SoilScience.fmt(reading.fertility)} (indikator bawaan alat; terpisah dari klasifikasi laboratorium)")
            val suitability = CropSuitability.assess(farm, reading, db)
            section("3. Kelas kesesuaian komoditas (delapan parameter sensor)")
            field("Kelas akhir", suitability.finalLevel?.let { "${it.code} · ${it.label}" } ?: "Belum dapat ditetapkan (${suitability.assessedCount}/${suitability.totalParameters} parameter terklasifikasi)")
            field("Kelas sementara", suitability.provisionalLevel?.let { "${it.code} · ${it.label}" } ?: "Belum tersedia")
            field("Faktor pembatas terberat", suitability.limitingParameters.joinToString(", ").ifBlank { "Belum dapat ditentukan" })
            suitability.rows.forEach { row ->
                field(row.name, "${row.valueText} · ${row.level?.let { "${it.code} (${it.label})" } ?: "Belum dapat diklasifikasikan"} · ${row.detail}")
            }
            field("Acuan kesesuaian", suitability.source)
            wrapped(suitability.note)
            section("4. Rekomendasi pemupukan")
            if (rec == null) {
                wrapped("Rekomendasi SOP untuk komoditas/fase tanaman ini belum tersedia.")
            } else {
                wrapped(if (SoilScience.isSeasonalCrop(farm.cropCode)) "Dosis pupuk berikut merupakan rekomendasi per musim tanam, dihitung dari dosis kg/ha dan populasi ideal." else "Dosis pupuk berikut merupakan rekomendasi tahunan berdasarkan SOP dan penyesuaian hasil pengukuran.")
                rec.products.forEachIndexed { index, product -> field("${index + 1}. ${product.name}", "${SoilScience.fmt(product.gramsPerTreeYear)} ${SoilScience.dosePerPlantUnit(farm.cropCode)} · ${SoilScience.fmt(product.gramsPerTreeYear*farm.population/1000.0)} ${SoilScience.dosePerHaUnit(farm.cropCode)}") }
                field("Metode aplikasi", rec.method)
                field("Jadwal aplikasi", rec.schedule)
                field("Dolomit", rec.dolomiteKgPerTree?.let { "${SoilScience.fmt(it, 2)} kg/pohon (asumsi aplikasi piringan)" } ?: if (SoilScience.isSeasonalCrop(farm.cropCode)) "Tidak menggunakan kalkulator piringan; hitung kebutuhan kapur berbasis luas lahan dan uji kebutuhan kapur." else "Tidak dihitung karena data pH tidak tersedia")
                field("Acuan", rec.source)
            }
            section("5. Catatan dan batas interpretasi")
            wrapped(reading.note.ifBlank { "Tidak ada catatan lapangan." })
            wrapped("Hasil sensor N, P, K dan EC bersifat indikatif. Rekomendasi ini merupakan alat bantu pengelolaan, bukan pengganti analisis laboratorium tanah/daun dan verifikasi agronomis.")
            wrapped("Estimasi N-total menggunakan asumsi fraksi N-tersedia sebesar 6,3% dari N-total (N-total = N-tersedia / 0,063).")
            y += 12f
            wrapped("Disusun otomatis oleh Soil-IntelliSense", mutedPaint)
            finishPage()
            FileOutputStream(file).use { document.writeTo(it) }
            document.close()
            db.saveReport(SavedReport(
                title = reportTitle, farmName = farm.name, cropLabel = crop,
                measuredAt = reading.measuredAt, createdAt = createdAt,
                filePath = file.absolutePath, readingId = reading.id.takeIf { it > 0L }
            ))
            toast("Laporan otomatis tersimpan di Arsip Laporan.")
            render()
            runCatching {
                val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                val share = Intent(Intent.ACTION_SEND).apply { type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                startActivity(Intent.createChooser(share, "Bagikan laporan Soil-IntelliSense"))
            }.onFailure { toast("Laporan sudah tersimpan. PDF dapat dibuka kembali dari Arsip Laporan.") }
        } catch (e: Exception) {
            try { document.close() } catch (_: Exception) {}
            if (file.exists() && db.savedReports().none { it.filePath == file.absolutePath }) file.delete()
            toast("Gagal membuat atau menyimpan PDF: ${e.message}")
        }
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

    /** Additive S1-S3/N screening card; does not modify existing fertilizer recommendations. */
    private fun addSuitabilityCard(parent: LinearLayout, farm: FarmRecord, reading: SoilReading) {
        val assessment = CropSuitability.assess(farm, reading, db)
        addSection(parent, "Kelas Kesesuaian Komoditas", "Penilaian faktor pembatas maksimum dari parameter sensor yang memiliki kriteria spesifik komoditas")
        val box = card()
        val candidate = assessment.provisionalLevel
        val finalText = assessment.finalLevel?.let { "${it.code} · ${it.label}" }
            ?: "Belum dapat ditetapkan · ${assessment.assessedCount}/${assessment.totalParameters} parameter memiliki kelas"
        box.addView(label("Kelas akhir", 12f, MUTED, true))
        box.addView(label(finalText, 15f, TEXT, true))
        box.addView(label(
            if (candidate == null) "Kelas indikatif belum tersedia karena belum ada nilai yang dapat dipadankan."
            else "Kelas sementara: ${candidate.code} · ${candidate.label} (${assessment.assessedCount}/${assessment.totalParameters} parameter terklasifikasi)",
            13f, if (candidate == CropSuitability.Level.N) 0xFFB45309.toInt() else GREEN, true
        ))
        if (assessment.limitingParameters.isNotEmpty()) {
            box.addView(label("Faktor pembatas terberat: ${assessment.limitingParameters.joinToString(", ")}", 12f, TEXT, true))
        }
        assessment.rows.forEach { row ->
            parameterRow(box, row.name, row.valueText, row.level?.let { "${it.code} · ${it.label}" } ?: "Belum dapat diklasifikasikan")
            if (row.detail.isNotBlank()) box.addView(label(row.detail, 10f, MUTED, false).apply { setPadding(dp(8), 0, dp(8), dp(5)) })
        }
        box.addView(label("Acuan: ${assessment.source}", 10f, MUTED, false).apply { setPadding(dp(8), dp(5), dp(8), 0) })
        box.addView(label(assessment.note, 10f, MUTED, false).apply { setPadding(dp(8), dp(4), dp(8), dp(8)) })
        parent.addView(box)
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
        usbOpenExecutor.shutdownNow(); usbReadExecutor.shutdownNow()
        try { db.close() } catch (_: Exception) {}
        super.onDestroy()
    }
}

/** Normalize stored EC values to µS/cm before cross-record charting/comparison. */
private fun SoilReading.ecAsMicroSiemens(): Double? = ec?.let { value ->
    if (ecUnit.equals("ds", ignoreCase = true)) value * 1000.0 else value
}

/** Native Canvas small-multiple chart: all eight meter parameters, each with its own unit and scale. */
private class SoilEightParameterChart(context: Context, private val records: List<SoilReading>, selectedParameter: String = "Semua 8 parameter") : View(context) {
    private data class Series(val title: String, val unit: String, val color: Int, val value: (SoilReading) -> Double?, val valid: (Double) -> Boolean = { it.isFinite() })
    private val series = listOf(
        Series("Kelembapan", "%", 0xFF078B57.toInt(), { it.moisture }),
        Series("Suhu tanah", "°C", 0xFFE07832.toInt(), { it.temperature }),
        Series("EC", "µS/cm", 0xFF2878B8.toInt(), { it.ecAsMicroSiemens() }),
        Series("pH", "pH", 0xFF8756B5.toInt(), { it.ph }, { it in 0.0..14.0 }),
        Series("N-tersedia", "mg/kg", 0xFFB38B20.toInt(), { it.nitrogen }),
        Series("Fosfor (P)", "mg/kg", 0xFFCF6684.toInt(), { it.phosphorus }),
        Series("Kalium (K)", "mg/kg", 0xFF4A9290.toInt(), { it.potassium }),
        Series("Indeks kesuburan meter", "indeks", 0xFF65717C.toInt(), { it.fertility })
    )
    private val visibleSeries = if (selectedParameter == "Semua 8 parameter") series else series.filter { it.title == selectedParameter }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE4EBE5.toInt(); strokeWidth = dp(1).toFloat() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF536158.toInt(); textSize = sp(10f) }
    private val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7B867F.toInt(); textSize = sp(9f) }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat(); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(136 * visibleSeries.size + 8))
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = dp(58).toFloat(); val right = width - dp(10).toFloat()
        val rowHeight = dp(136).toFloat()
        visibleSeries.forEachIndexed { row, item ->
            val y0 = row * rowHeight
            val vals = records.map { item.value(it) }.map { v -> v?.takeIf { item.valid(it) } }
            val available = vals.filterNotNull()
            textPaint.color = item.color
            canvas.drawText(item.title, dp(4).toFloat(), y0 + dp(15), textPaint)
            textPaint.color = 0xFF7B867F.toInt()
            canvas.drawText(item.unit, dp(4).toFloat(), y0 + dp(30), datePaint)
            if (available.isEmpty()) {
                canvas.drawText("Belum ada data", left, y0 + dp(76), textPaint)
            } else {
                var minV = available.minOrNull() ?: 0.0
                var maxV = available.maxOrNull() ?: 1.0
                if (maxV - minV < 1e-9) { val pad = maxOf(kotlin.math.abs(maxV) * 0.1, 0.5); minV -= pad; maxV += pad }
                else { val pad = (maxV - minV) * 0.12; minV -= pad; maxV += pad }
                val top = y0 + dp(12); val bottom = y0 + dp(103)
                for (g in 0..2) {
                    val gy = top + (bottom - top) * g / 2f
                    canvas.drawLine(left, gy, right, gy, gridPaint)
                }
                val path = Path(); var started = false
                vals.forEachIndexed { i, value ->
                    if (value != null) {
                        val x = if (records.size <= 1) (left + right) / 2f else left + (right - left) * i / (records.size - 1)
                        val y = bottom - ((value - minV) / (maxV - minV)).toFloat() * (bottom - top)
                        if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
                        dotPaint.color = item.color; canvas.drawCircle(x, y, dp(3).toFloat(), dotPaint)
                    } else started = false
                }
                linePaint.color = item.color; canvas.drawPath(path, linePaint)
                textPaint.color = 0xFF7B867F.toInt()
                canvas.drawText(SoilScience.fmt(maxV, 1), dp(4).toFloat(), top + dp(4), textPaint)
                canvas.drawText(SoilScience.fmt(minV, 1), dp(4).toFloat(), bottom + dp(4), textPaint)
            }
            if (row == visibleSeries.lastIndex) {
                val dateIndices = if (records.size <= 5) records.indices.toList() else listOf(0, records.size / 4, records.size / 2, records.size * 3 / 4, records.lastIndex).distinct()
                dateIndices.forEach { i ->
                    val x = if (records.size <= 1) left else left + (right - left) * i / (records.size - 1)
                    val date = SimpleDateFormat("d MMM", Locale("id", "ID")).format(Date(records[i].measuredAt))
                    canvas.drawText(date, (x - dp(13)).coerceIn(left, right - dp(28)), y0 + dp(126), datePaint)
                }
            }
            canvas.drawLine(0f, y0 + rowHeight - dp(2), width.toFloat(), y0 + rowHeight - dp(2), gridPaint)
        }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun sp(v: Float) = v * resources.displayMetrics.scaledDensity
}
