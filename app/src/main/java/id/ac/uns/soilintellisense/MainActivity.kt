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
import com.hoho.android.usbserial.driver.Ch34xSerialDriver
import com.hoho.android.usbserial.driver.ProbeTable
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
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
    private val usbReadExecutor = Executors.newSingleThreadExecutor()
    private val usbWriteExecutor = Executors.newSingleThreadExecutor()
    private val reading = AtomicBoolean(false)
    @Volatile private var usbPort: UsbSerialPort? = null
    @Volatile private var usbConnection: android.hardware.usb.UsbDeviceConnection? = null
    @Volatile private var activeUsbDeviceId: Int? = null
    @Volatile private var pendingUsbDevice: UsbDevice? = null
    @Volatile private var usbConnected = false
    private var usbBaud = 9600 // Vendor APK default: 9600 baud; native serial line uses 8-N-1.
    private var rawHex = "Belum ada frame dari USB Soil Meter 8-in-1."
    @Volatile private var lastSensorSample: SoilMeter8In1Protocol.Sample? = null
    @Volatile private var lastSensorStoredElapsed = 0L
    private var sensorLiveLabel: TextView? = null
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

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != ACTION_USB_PERMISSION) return
            val device = usbDeviceFromIntent(intent) ?: pendingUsbDevice
            val expected = pendingUsbDevice
            if (device == null || expected == null || device.deviceId != expected.deviceId) {
                pendingUsbDevice = null
                toast("Respons izin USB tidak cocok. Sambungkan ulang sensor.")
                return
            }
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                usbOpenExecutor.execute { openUsbDevice(device) }
            } else {
                pendingUsbDevice = null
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
                        toast("Soil Meter 8-in-1 terdeteksi. Meminta izin USB Android…")
                        mainHandler.postDelayed({ if (!destroyed && !usbConnected) requestUsbConnection(device) }, 350)
                    } else toast("Perangkat USB terpasang, tetapi bukan CH34x Soil Meter yang didukung.")
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (device != null && activeUsbDeviceId == device.deviceId) {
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
                mainHandler.postDelayed({ if (!destroyed && !usbConnected) requestUsbConnection(attached) }, 700)
            }
        }
    }

    private var drawerOpen = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val device = usbDeviceFromIntent(intent)
            if (device != null && isSupportedSoilMeter(device) && !usbConnected) requestUsbConnection(device)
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
        splash.addView(label("v1.4.4 · Native Android", 12f, 0xFFDCECE2.toInt(), false).apply {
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
        if (screen !in listOf(Screen.DETAIL, Screen.ABOUT, Screen.HELP, Screen.REPORT, Screen.SETTINGS, Screen.COMPARE, Screen.SENSOR, Screen.ANALYSIS)) {
            page.addView(buildBottomNav())
        } else if (screen == Screen.HISTORY || screen == Screen.SENSOR || screen == Screen.COMPARE) {
            page.addView(buildBottomNav())
        }
        rootFrame.addView(page, FrameLayout.LayoutParams(-1, -1))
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
        val farm = db.activeFarm()
        val reading = farm?.let { db.latestReading(it.id) }
        val history = farm?.let { db.readings(it.id) } ?: emptyList()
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
        val tint = View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF20A683E.toInt(), 0x55307350.toInt(), 0x22307350.toInt())) }
        hero.addView(tint, FrameLayout.LayoutParams(-1, -1))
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

        addSection(body, "Ringkasan Kondisi Tanah", "Lihat hasil pengukuran terakhir")
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tiles = listOf(
            Triple("🌱", "N", reading?.nitrogen?.let { "${SoilScience.fmt(it, 1)} mg/kg" } ?: "Belum diukur"),
            Triple("🟠", "P", reading?.phosphorus?.let { "${SoilScience.fmt(it, 1)} mg/kg" } ?: "Belum diukur"),
            Triple("🔵", "K", reading?.potassium?.let { "${SoilScience.fmt(it, 1)} mg/kg" } ?: "Belum diukur"),
            Triple("🧪", "pH", reading?.ph?.let { SoilScience.fmt(it, 2) } ?: "Belum diukur")
        )
        tiles.chunked(2).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { (icon, key, value) ->
                val status = when (key) {
                    "N" -> SoilScience.nitrogenClass(reading?.nitrogen, db).label
                    "P" -> SoilScience.phosphorusClass(reading?.phosphorus, reading?.pMethod ?: "sensor", db).label
                    "K" -> SoilScience.potassiumClass(reading?.potassium, reading?.kMethod ?: "sensor", db).label
                    else -> SoilScience.phClass(reading?.ph).label
                }
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(13), dp(10), dp(10), dp(10))
                    background = rounded(intArrayOf(when (key) { "N" -> 0xFFE7F6E9.toInt(); "P" -> 0xFFFFF1DC.toInt(); "K" -> 0xFFE6F0FF.toInt(); else -> 0xFFF0E9FF.toInt() }, 0xFFFFFFFF.toInt()), 16)
                }
                val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                top.addView(label(icon, 21f, GREEN, true)); top.addView(label("  $key", 17f, TEXT, true))
                tile.addView(top); tile.addView(label(status, 13f, TEXT, true)); tile.addView(label(value, 11f, MUTED, false))
                val lp = LinearLayout.LayoutParams(0, dp(103), 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                row.addView(tile, lp)
                tile.setOnClickListener { navigate(Screen.ANALYSIS) }
            }
            grid.addView(row)
        }
        body.addView(grid)

        val ec = reading?.ec?.let { "${SoilScience.fmt(it, if (reading.ecUnit == "ds") 2 else 0)} ${if (reading.ecUnit == "ds") "dS/m" else "µS/cm"}" } ?: "Belum diukur"
        val ecCard = card()
        ecCard.addView(label("≋  EC · Total Ion Terlarut", 15f, 0xFF1876B7.toInt(), true))
        ecCard.addView(label(ec, 17f, TEXT, true))
        ecCard.addView(label(SoilScience.ecClass(reading ?: SoilReading(farmId = farm?.id ?: 0), db).label, 12f, MUTED, false))
        body.addView(ecCard)

        val recommendation = card()
        recommendation.addView(label("✓  Rekomendasi Utama", 15f, GREEN, true))
        val lowN = reading?.nitrogen?.let { SoilScience.nitrogenClass(it, db).label in listOf("Sangat rendah", "Rendah") } ?: false
        val lowP = reading?.phosphorus?.let { SoilScience.phosphorusClass(it, reading?.pMethod ?: "sensor", db).label in listOf("Sangat rendah", "Rendah") } ?: false
        recommendation.addView(label(when {
            reading == null -> "Belum ada pengukuran. Masukkan hasil tanah untuk memperoleh rekomendasi pupuk dan dolomit."
            lowN && lowP -> "Periksa kecukupan N dan P berdasarkan hasil analisis. Lihat rekomendasi setelah memastikan metode dan kalibrasi."
            else -> "Hasil analisis siap ditinjau. Periksa rekomendasi berdasarkan komoditas dan umur tanaman."
        }, 12f, TEXT, false))
        recommendation.addView(actionButton("Lihat Analisis & Pupuk") { navigate(Screen.ANALYSIS) })
        body.addView(recommendation)
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow.addView(actionButton("＋ Ukur Tanah") { navigate(Screen.MEASURE) }, LinearLayout.LayoutParams(0, -2, 1f))
        actionRow.addView(actionButton("Grafik") { navigate(Screen.COMPARE) }, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(actionRow)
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
        val farm = db.activeFarm()
        addPageIntro(body, "Pengukuran Tanah", "Masukkan hasil sensor yang telah dikalibrasi atau hasil uji laboratorium.")
        val status = card()
        status.addView(label("Sensor USB 8-in-1", 16f, TEXT, true))
        status.addView(label(if (usbConnected) "● Terhubung" else "● Belum terhubung", 13f, if (usbConnected) GREEN else 0xFFB36A17.toInt(), true))
        status.addView(label(if (farm == null) "Tambahkan dan pilih lahan terlebih dahulu." else "Lahan aktif: ${farm.name}", 12f, MUTED, false))
        status.addView(actionButton("Pengaturan Sensor & Konektivitas") { navigate(Screen.SENSOR) })
        body.addView(status)
        val form = card()
        form.addView(label("Input Pengukuran", 17f, TEXT, true))
        form.addView(label("Nilai N dari sensor diperlakukan sebagai N-tersedia. pH di luar 0–14 ditolak sebagai data tidak valid.", 12f, MUTED, false))
        form.addView(actionButton("＋ Masukkan Data Pengukuran") { if (farm == null) toast("Tambahkan lahan terlebih dahulu.") else showMeasurementDialog() })
        body.addView(form)
        val latest = farm?.let { db.latestReading(it.id) }
        if (latest != null) {
            val c = card(); c.addView(label("Pengukuran terakhir", 15f, GREEN, true)); c.addView(label(formatDate(latest.measuredAt), 12f, MUTED, false))
            c.addView(label("N ${SoilScience.fmt(latest.nitrogen)} · P ${SoilScience.fmt(latest.phosphorus)} · K ${SoilScience.fmt(latest.potassium)}", 14f, TEXT, true))
            c.addView(label("pH ${SoilScience.fmt(latest.ph, 2)} · EC ${SoilScience.fmt(latest.ec)}", 13f, TEXT, false))
            body.addView(c)
        }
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
        sensor.addView(label(if (usbConnected) "● Terhubung · polling aktif" else "● ${if (supportedSoilMeterDevices().isEmpty()) "Belum terdeteksi" else "Perangkat terdeteksi"}", 13f, if (usbConnected) GREEN else 0xFFB36A17.toInt(), true))
        sensor.addView(label("Driver CH340/CH341 · VID 0x1A86 · 9600 baud · 8 data bit · tanpa parity · 1 stop bit", 11f, MUTED, false))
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
        sensor.addView(actionButton(if (usbConnected) "Putuskan Sensor USB" else "Hubungkan / Register Sensor USB") {
            if (usbConnected) disconnectUsb() else requestUsbConnection()
        })
        sensor.addView(actionButton("Pindai Ulang Perangkat USB") { render() })
        body.addView(sensor)

        val live = card()
        live.addView(label("Pembacaan Sensor Langsung", 15f, TEXT, true))
        sensorLiveLabel = label(sensorSampleSummary(lastSensorSample), 13f, TEXT, false)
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

    private data class CalibratedSensorSample(
        val temperature: Double, val moisture: Double, val ecUs: Double, val ph: Double,
        val n: Double, val p: Double, val k: Double, val fertility: Double,
        val calibrated: Boolean, val valid: Boolean, val calibrationNote: String
    )

    private fun applySensorCalibration(parameter: String, raw: Double): Pair<Double?, Boolean> {
        val cal = db.calibration(parameter) ?: return raw to false
        val inRange = raw >= cal.minX && raw <= cal.maxX
        val value = SoilScience.applyCalibration(cal, raw, parameter)
        return value to (inRange && cal.enabled)
    }

    private fun calibratedSample(sample: SoilMeter8In1Protocol.Sample): CalibratedSensorSample {
        val values = listOf(
            "Suhu" to sample.temperatureC,
            "Kelembapan" to sample.moisturePercent,
            "EC_µS/cm" to sample.ecMicroSiemensCm,
            "pH" to sample.ph,
            "N" to sample.nitrogenAvailableMgKg,
            "P" to sample.phosphorusMgKg,
            "K" to sample.potassiumMgKg,
            "Fertility" to sample.fertilityValue
        ).map { (key, raw) -> key to applySensorCalibration(key, raw) }
        val map = values.associate { it.first to it.second.first }
        val wasCalibrated = values.any { it.second.second }
        val temp = map["Suhu"] ?: Double.NaN
        val moisture = map["Kelembapan"] ?: Double.NaN
        val ec = map["EC_µS/cm"] ?: Double.NaN
        val ph = map["pH"] ?: Double.NaN
        val n = map["N"] ?: Double.NaN
        val p = map["P"] ?: Double.NaN
        val k = map["K"] ?: Double.NaN
        val fertility = map["Fertility"] ?: Double.NaN
        val valid = sample.phValid && ph in 0.0..14.0 && listOf(temp, moisture, ec, n, p, k, fertility).all { it.isFinite() && it >= 0.0 }
        val note = when {
            !valid && wasCalibrated -> "Data ditolak: hasil kalibrasi tidak valid atau pH di luar 0–14."
            !valid -> "Data ditolak: pH tidak berada dalam rentang 0–14."
            wasCalibrated -> "Koreksi dua titik dari database kalibrasi lokal diterapkan."
            else -> "Tidak ada koreksi kalibrasi; nilai mengikuti respons meter."
        }
        return CalibratedSensorSample(temp, moisture, ec, ph, n, p, k, fertility, wasCalibrated, valid, note)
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
            if (value.calibrated) "Koreksi kalibrasi: aktif" else "Koreksi kalibrasi: tidak aktif"
        ).joinToString("\n")
    }

    private fun rawSensorValue(sample: SoilMeter8In1Protocol.Sample, key: String): Double = when(key) {
        "Suhu" -> sample.temperatureC; "Kelembapan" -> sample.moisturePercent; "EC_µS/cm" -> sample.ecMicroSiemensCm; "pH" -> sample.ph; "N" -> sample.nitrogenAvailableMgKg; "P" -> sample.phosphorusMgKg; "K" -> sample.potassiumMgKg; "Fertility" -> sample.fertilityValue; else -> Double.NaN
    }

    private fun onSoilMeterSample(sample: SoilMeter8In1Protocol.Sample) {
        lastSensorSample = sample
        val calibrated = calibratedSample(sample)
        val validMessage = if (calibrated.valid) "Frame valid · 8 field terbaca" else "Frame diterima tetapi hasil tidak valid · ${calibrated.calibrationNote}"
        rawHex = "$validMessage\n${sample.rawFrameHex}"
        if (calibrated.valid) {
            val now = SystemClock.elapsedRealtime()
            val farm = db.activeFarm()
            if (farm != null && (lastSensorStoredElapsed == 0L || now - lastSensorStoredElapsed >= SoilMeter8In1Protocol.HISTORY_INTERVAL_MS)) {
                try {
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
                        calibrationApplied = listOf("Suhu","Kelembapan","EC_µS/cm","pH","N","P","K","Fertility").filter { db.calibration(it)?.let { c -> c.enabled && rawSensorValue(sample,it) in c.minX..c.maxX } == true }.joinToString(","),
                        pMethod = "sensor", kMethod = "sensor", ecMethod = "sensor"
                    ))
                    lastSensorStoredElapsed = now
                } catch (error: Exception) {
                    android.util.Log.e("SoilIntelliSense", "Unable to persist USB sample", error)
                }
            }
        }
        mainHandler.post {
            if (destroyed) return@post
            sensorLiveLabel?.text = sensorSampleSummary(sample)
            if (screen == Screen.SENSOR && ::rawDataLabel.isInitialized) rawDataLabel.text = rawHex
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
        addPageIntro(body, "Pengaturan", "Kalibrasi parameter, batas validitas, dan pengelolaan data lokal.")
        val calibration = card(); calibration.addView(label("Kalibrasi Parameter", 15f, TEXT, true)); calibration.addView(label("Kalibrasi dua titik diterapkan otomatis ke input manual berikutnya. Untuk pH, nilai mentah dan hasil koreksi harus 0–14.", 12f, MUTED, false))
        val calibrationKeys = listOf("N", "P", "K", "pH", "EC_µS/cm", "EC_dS/m", "Suhu", "Kelembapan", "Fertility")
        val savedCalibration = calibrationKeys.mapNotNull { key -> db.calibration(key)?.let { key to it } }
        if (savedCalibration.isEmpty()) calibration.addView(label("Belum ada titik kalibrasi yang disimpan.", 11f, MUTED, false))
        else savedCalibration.forEach { (key, c) ->
            calibration.addView(label("$key · ${c.modelType}: ${SoilScience.fmt(c.rawLow)} → ${SoilScience.fmt(c.valueLow)}; ${SoilScience.fmt(c.rawHigh)} → ${SoilScience.fmt(c.valueHigh)}${c.rmse?.let { " · RMSE ${SoilScience.fmt(it,4)} · MAE ${SoilScience.fmt(c.mae,4)} · Bias ${SoilScience.fmt(c.bias,4)}" } ?: ""}", 11f, GREEN, false))
        }
        calibration.addView(actionButton("Atur Kalibrasi") { showCalibrationDialog() }); body.addView(calibration)
        val data = card(); data.addView(label("Database & Privasi", 15f, TEXT, true)); data.addView(label("Data lahan, pengukuran, dan kalibrasi tersimpan pada SQLite lokal di perangkat ini. Tidak ada sinkronisasi atau database cloud.", 12f, MUTED, false)); data.addView(actionButton("Ekspor Riwayat CSV") { exportCsv() }); body.addView(data)
        val validation = card(); validation.addView(label("Validasi Data pH", 15f, TEXT, true)); validation.addView(label("Rentang input: 0,00–14,00. Nilai kosong boleh disimpan untuk pengukuran parsial; nilai di bawah 0 atau di atas 14 ditolak.", 12f, MUTED, false)); body.addView(validation)
        val refs=db.referenceStats(); val refCard=card();refCard.addView(label("Database Referensi Agronomi",15f,TEXT,true));refs.forEach{(k,v)->parameterRow(refCard,k,v.toString(),"Tersimpan di SQLite lokal")};refCard.addView(label("Model: N-tersedia → N-total (fraksi 0,063); klasifikasi metode P/K; EC absolut; koreksi sensor maksimum 30%; substitusi NPK; kalkulator dolomit piringan; AWC PWP–FC.",11f,MUTED,false));body.addView(refCard)
        body.addView(actionButton("Tentang Aplikasi") { navigate(Screen.ABOUT) })
    }

    private fun renderAbout(body: LinearLayout) {
        addPageIntro(body, "Tentang Soil-IntelliSense", "Soil Intelligence")
        val c = card(); c.addView(label("Soil-IntelliSense Native Android v1.4.4", 18f, GREEN, true)); c.addView(label("Aplikasi pemantauan kondisi tanah, interpretasi kesuburan, rekomendasi pemupukan, dan pencatatan pengukuran.", 13f, TEXT, false)); c.addView(label("Dibangun untuk mendukung pengamatan lapangan dan penyimpanan data lokal.", 12f, MUTED, false)); body.addView(c)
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
        top.addView(label("❧  Soil-IntelliSense", 21f, 0xFFFFFFFF.toInt(), true)); top.addView(label("Native Android · v1.4.4", 11f, 0xFFDDF2E5.toInt(), false)); panel.addView(top)
        val items = listOf(
            "⌂" to ("Beranda" to Screen.HOME), "❧" to ("Analisis & Pupuk" to Screen.ANALYSIS),
            "▥" to ("Perbandingan" to Screen.COMPARE), "▤" to ("Laporan" to Screen.REPORT),
            "♧" to ("Sensor" to Screen.SENSOR), "⚙" to ("Pengaturan" to Screen.SETTINGS),
            "ⓘ" to ("Tentang Aplikasi" to Screen.ABOUT), "?" to ("Bantuan" to Screen.HELP)
        )
        items.forEach { (icon, pair) ->
            val (title, destination) = pair
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(13), dp(8), dp(13))
                setOnClickListener { navigate(destination) }
            }
            row.addView(label(icon, 20f, GREEN, true)); row.addView(label("  $title", 14f, TEXT, true))
            panel.addView(row)
        }
        panel.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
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
                val applied=rawMap.filter{(key,x)->x!=null && db.calibration(key)!=null && x>= (db.calibration(key)?.minX ?: Double.NEGATIVE_INFINITY) && x<= (db.calibration(key)?.maxX ?: Double.POSITIVE_INFINITY)}.keys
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
        val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(18),dp(4),dp(18),0)}
        fun field(title:String,multiline:Boolean=false):EditText { content.addView(label(title,12f,MUTED,true)); return EditText(this).apply { inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED; textSize=13f; if(multiline){minLines=4;gravity=Gravity.TOP} else setSingleLine(true); content.addView(this) } }
        val parameters=listOf("N","P","K","pH","EC_µS/cm","EC_dS/m","Suhu","Kelembapan","Fertility")
        val parameter=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,parameters)}
        content.addView(label("Parameter",12f,MUTED,true));content.addView(parameter)
        val modes=listOf("Linear dua titik","Buffer pH 4,00 dan 6,86/7,00","PWP–FC → AWC 0–100%","Regresi linear + validasi independen")
        val mode=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,modes)}
        content.addView(label("Model kalibrasi",12f,MUTED,true));content.addView(mode)
        val raw1=field("Nilai sensor mentah titik pertama / PWP / buffer pH 4")
        val ref1=field("Nilai referensi titik pertama (diabaikan untuk PWP–FC)")
        val raw2=field("Nilai sensor mentah titik kedua / FC / buffer pH tinggi")
        val ref2=field("Nilai referensi titik kedua / 6,86 atau 7,00")
        val train=field("Data latih regresi — minimal 5 baris: sensor,referensi",true)
        val validation=field("Validasi independen — minimal 3 baris: sensor,referensi",true)
        val note=field("Catatan kalibrasi (opsional)")
        val oldNote=TextView(this).apply{ textSize=11f; setTextColor(MUTED); text="Regresi menghitung slope/intercept dari data latih dan melaporkan RMSE, MAE, bias dari data validasi. Koreksi hanya aktif di rentang sensor data latih. Jangan menggunakan data validasi sebagai data pelatihan."; setPadding(0,dp(8),0,dp(8)); content.addView(this) }
        val scroll=ScrollView(this).apply{addView(content)}
        val dialog=androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Kalibrasi & Validasi Sensor").setView(scroll).setNegativeButton("Batal",null).setPositiveButton("Simpan Model",null).create()
        dialog.setOnShowListener{
            dialog.getButton(-1).setOnClickListener{
                fun d(e:EditText):Double?=e.text.toString().trim().replace(',','.').toDoubleOrNull()
                val key=parameter.selectedItem.toString(); val m=mode.selectedItemPosition
                try {
                    when(m){
                        0->{val a=d(raw1);val b=d(ref1);val c=d(raw2);val e=d(ref2);if(a==null||b==null||c==null||e==null||a==c)throw IllegalArgumentException("Isi dua pasangan nilai yang berbeda."); if(key=="pH" && (b !in 0.0..14.0 || e !in 0.0..14.0))throw IllegalArgumentException("Nilai referensi pH wajib 0–14."); db.saveCalibration(key,a,b,c,e,"linear-two-point",note.text.toString())}
                        1->{if(key!="pH")throw IllegalArgumentException("Model buffer khusus parameter pH.");val a=d(raw1)?:throw IllegalArgumentException("Isi pembacaan sensor buffer pH 4.");val c=d(raw2)?:throw IllegalArgumentException("Isi pembacaan sensor buffer kedua.");val high=d(ref2)?:7.0;db.savePhBufferCalibration(a,c,high)}
                        2->{if(key!="Kelembapan")throw IllegalArgumentException("Model PWP–FC khusus parameter kelembapan.");val a=d(raw1)?:throw IllegalArgumentException("Isi pembacaan sensor pada PWP.");val c=d(raw2)?:throw IllegalArgumentException("Isi pembacaan sensor pada FC.");db.savePwpFcCalibration(a,c)}
                        else->{val tr=parseCalibrationPairs(train.text.toString());val va=parseCalibrationPairs(validation.text.toString());db.saveRegressionCalibration(key,tr,va)}
                    }
                    toast("Model kalibrasi $key tersimpan di SQLite. Data pengukuran lama tidak diubah.");dialog.dismiss();render()
                }catch(ex:Exception){toast(ex.message?:"Kalibrasi gagal disimpan.")}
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

    private fun usbDrivers() = findSerialDevices()

    private fun requestUsbConnection(preferredDevice: UsbDevice? = null) {
        if (usbConnected) {
            toast("Soil Meter sudah terhubung. Putuskan koneksi aktif sebelum memilih perangkat lain.")
            return
        }
        val pending = pendingUsbDevice
        if (pending != null && (preferredDevice == null || pending.deviceId == preferredDevice.deviceId)) {
            toast("Izin USB untuk perangkat ini sedang diproses.")
            return
        }
        val drivers = findSerialDevices()
        val driver = if (preferredDevice == null) drivers.firstOrNull()
            else drivers.firstOrNull { it.device.deviceId == preferredDevice.deviceId }
        if (driver == null) {
            val detected = supportedSoilMeterDevices()
            toast(if (detected.isEmpty()) "Soil Meter CH34x belum terdeteksi. Sambungkan OTG dan aktifkan USB Host." else "Perangkat terdeteksi, tetapi driver CH34x belum dapat membuka interface USB.")
            return
        }
        val device = driver.device
        if (!usbManager.hasPermission(device)) {
            pendingUsbDevice = device
            val pending = PendingIntent.getBroadcast(this, device.deviceId, Intent(ACTION_USB_PERMISSION).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
            usbManager.requestPermission(device, pending)
        } else usbOpenExecutor.execute { openUsbDevice(device) }
    }

    private fun customUsbProber(): UsbSerialProber {
        val table = ProbeTable().apply {
            SoilMeter8In1Protocol.PRODUCT_IDS.forEach { pid ->
                addProduct(SoilMeter8In1Protocol.VENDOR_ID, pid, Ch34xSerialDriver::class.java)
            }
        }
        return UsbSerialProber(table)
    }

    private fun findSerialDevices() = (
        UsbSerialProber.getDefaultProber().findAllDrivers(usbManager) +
            customUsbProber().findAllDrivers(usbManager)
        ).distinctBy { it.device.deviceId }.filter { isSupportedSoilMeter(it.device) }

    private fun openUsbDevice(device: UsbDevice) {
        try {
            if (!isSupportedSoilMeter(device)) throw IllegalStateException("VID/PID bukan Soil Meter CH34x yang didukung.")
            val driver = findSerialDevices().firstOrNull { it.device.deviceId == device.deviceId }
                ?: throw IllegalStateException("Driver CH34x tidak dapat mengenali interface perangkat.")
            val connection = usbManager.openDevice(device)
                ?: throw IllegalStateException("Android gagal membuka perangkat. Pastikan izin USB diberikan.")
            val port = driver.ports.firstOrNull() ?: run { connection.close(); throw IllegalStateException("Endpoint USB serial tidak tersedia.") }
            try {
                port.open(connection)
                // Source vendor defaults to 9600 baud; the line setup used here is 8-N-1.
                port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            } catch (e: Exception) {
                try { port.close() } catch (_: Exception) {}
                connection.close()
                throw e
            }
            usbConnection = connection; usbPort = port; activeUsbDeviceId = device.deviceId
            pendingUsbDevice = null; usbConnected = true; usbBaud = 9600
            mainHandler.post {
                if (!destroyed) {
                    toast("Soil Meter CH34x terhubung · 9600 8-N-1. Pembacaan vendor dimulai.")
                    if (screen == Screen.SENSOR || screen == Screen.MEASURE) render()
                }
            }
            startUsbReading(port)
        } catch (e: Exception) {
            mainHandler.post { if (!destroyed) toast("Register/koneksi Soil Meter gagal: ${e.message ?: "I/O error"}") }
            disconnectUsb()
        }
    }

    private fun startUsbReading(sessionPort: UsbSerialPort) {
        if (!reading.compareAndSet(false, true)) return
        usbReadExecutor.execute {
            val accumulator = SoilMeter8In1FrameAccumulator()
            val buffer = ByteArray(256)
            var nextPollAt = 0L
            try {
                while (reading.get() && usbConnected && usbPort === sessionPort && !destroyed) {
                    val now = SystemClock.elapsedRealtime()
                    if (now >= nextPollAt) {
                        // The exact 48-byte request is the vendor APK's recurring one-second poll.
                        sessionPort.write(SoilMeter8In1Protocol.POLL_COMMAND, 1000)
                        nextPollAt = SystemClock.elapsedRealtime() + SoilMeter8In1Protocol.POLL_INTERVAL_MS
                    }
                    val remaining = (nextPollAt - SystemClock.elapsedRealtime()).coerceIn(80L, 250L).toInt()
                    val count = sessionPort.read(buffer, remaining)
                    if (count > 0) {
                        val frames = accumulator.append(buffer, count)
                        frames.forEach { frame ->
                            val sample = SoilMeter8In1Protocol.parseResponse(frame)
                            if (sample != null) onSoilMeterSample(sample)
                        }
                    }
                }
            } catch (e: Exception) {
                if (usbConnected && !destroyed) mainHandler.post { toast("Pembacaan USB Soil Meter terhenti: ${e.message ?: "I/O error"}") }
                disconnectUsb()
            }
        }
    }

    private fun disconnectUsb() {
        reading.set(false)
        usbConnected = false
        val p = usbPort; val c = usbConnection
        usbPort = null; usbConnection = null; activeUsbDeviceId = null; pendingUsbDevice = null
        try { p?.close() } catch (_: Exception) {}
        try { c?.close() } catch (_: Exception) {}
        if (!destroyed) mainHandler.post { if (screen == Screen.SENSOR || screen == Screen.MEASURE) render() }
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
        destroyed = true; disconnectUsb()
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
