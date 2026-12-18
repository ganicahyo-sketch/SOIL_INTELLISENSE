package id.ac.uns.soilintellisense

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.SystemClock
import com.hoho.android.usbserial.driver.Ch34xSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException

/**
 * CH34x serial session following SIM_SAWIT v1.5.31's working implementation:
 * usb-serial-for-android driver, 9600 8-N-1, DTR=true, RTS=true, serial read/write.
 */
class Ch34xSerialSession private constructor(
    val device: UsbDevice,
    private val connection: UsbDeviceConnection,
    private val port: UsbSerialPort
) : Closeable {
    @Volatile private var closed = false

    val interfaceDescription: String = buildString {
        append("USB-serial CH34x · 9600 8-N-1 · DTR=ON · RTS=ON")
        append(" · port 0")
    }

    private fun ensureOpen() {
        check(!closed) { "USB serial session sudah ditutup" }
    }

    /** One Modbus request/response transaction. This is called on a single serial worker. */
    private fun readRegisterBlock(
        functionCode: Int,
        startRegister: Int,
        quantity: Int,
        onTx: (ByteArray) -> Unit,
        onRx: (ByteArray) -> Unit,
        onTimeout: () -> Unit
    ): ByteArray? {
        ensureOpen()
        val request = SoilMeter8In1Protocol.buildReadRequest(functionCode, startRegister, quantity)
        val collected = ByteArrayOutputStream(SoilMeter8In1Protocol.MAX_RESPONSE_BYTES)

        // CH34x does not implement UsbSerialPort.purgeHwBuffers(); the library
        // deliberately throws UnsupportedOperationException for this method.
        // Do not call it: start a fresh software collector for this transaction
        // and let the serial driver's read() deliver incoming bytes.
        port.write(request, SoilMeter8In1Protocol.WRITE_TIMEOUT_MS)
        onTx(request.copyOf())

        val deadline = SystemClock.elapsedRealtime() + SoilMeter8In1Protocol.RESPONSE_TIMEOUT_MS
        val readBuffer = ByteArray(SoilMeter8In1Protocol.MAX_RESPONSE_BYTES)
        while (!closed && SystemClock.elapsedRealtime() < deadline && collected.size() < readBuffer.size) {
            val remaining = readBuffer.size - collected.size()
            val incoming = ByteArray(remaining)
            val len = port.read(incoming, SoilMeter8In1Protocol.READ_CHUNK_TIMEOUT_MS)
            if (len <= 0) continue
            val chunk = incoming.copyOf(len.coerceAtMost(incoming.size))
            collected.write(chunk, 0, chunk.size)
            onRx(chunk)
            val stream = collected.toByteArray()
            val frame = SoilMeter8In1Protocol.findResponseFrame(stream, functionCode, quantity)
            if (frame != null) return frame
        }
        onTimeout()
        return null
    }

    /**
     * Reads registers using the same fallback order as SIM_SAWIT:
     * FC04 full block, FC04 split 4+4, FC03 full block, FC03 split 4+4.
     */
    fun readMeasurement(
        onTx: (ByteArray) -> Unit,
        onRx: (ByteArray) -> Unit,
        onTimeout: () -> Unit
    ): SoilMeter8In1Protocol.RegisterRead? {
        ensureOpen()

        fun readBlock(function: Int, start: Int, count: Int): Pair<IntArray, ByteArray>? {
            val frame = readRegisterBlock(function, start, count, onTx, onRx, onTimeout) ?: return null
            val values = SoilMeter8In1Protocol.parseResponseFrame(frame, function, count) ?: return null
            return values to frame
        }

        fun readFull(function: Int): SoilMeter8In1Protocol.RegisterRead? {
            val result = readBlock(function, 0, 8) ?: return null
            return SoilMeter8In1Protocol.RegisterRead(result.first, listOf(result.second), function)
        }

        fun readSplit(function: Int): SoilMeter8In1Protocol.RegisterRead? {
            val first = readBlock(function, 0, 4) ?: return null
            val second = readBlock(function, 4, 4) ?: return null
            return SoilMeter8In1Protocol.RegisterRead(
                registers = first.first + second.first,
                rawFrames = listOf(first.second, second.second),
                functionCode = function
            )
        }

        return readFull(SoilMeter8In1Protocol.PRIMARY_FUNCTION)
            ?: readSplit(SoilMeter8In1Protocol.PRIMARY_FUNCTION)
            ?: readFull(SoilMeter8In1Protocol.FALLBACK_FUNCTION)
            ?: readSplit(SoilMeter8In1Protocol.FALLBACK_FUNCTION)
    }

    override fun close() {
        if (closed) return
        closed = true
        try { port.close() } catch (_: Exception) {}
        try { connection.close() } catch (_: Exception) {}
    }

    companion object {
        fun open(usbManager: UsbManager, device: UsbDevice): Ch34xSerialSession {
            if (device.vendorId != SoilMeter8In1Protocol.VENDOR_ID || device.productId !in SoilMeter8In1Protocol.PRODUCT_IDS) {
                throw IOException("VID/PID bukan adaptor CH34x yang dikenali")
            }

            // The sample APK uses UsbSerialProber.getDefaultProber().findAllDrivers().
            // Keep that driver-selection path for the standard CH340/CH341A products.
            // Its compatibility list also names E010/5512; instantiate the same CH34x
            // driver explicitly for those two PIDs if the default table does not expose them.
            val driver: UsbSerialDriver = UsbSerialProber.getDefaultProber().probeDevice(device)
                ?: if (device.productId == 0x5512 || device.productId == 0xE010) {
                    Ch34xSerialDriver(device)
                } else {
                    throw IOException("UsbSerialProber tidak menemukan driver CH34x untuk PID %04X".format(device.productId))
                }

            val connection = usbManager.openDevice(driver.device)
                ?: throw IOException("Android tidak dapat membuka perangkat; periksa izin USB dan kabel OTG")
            var port: UsbSerialPort? = null
            try {
                port = driver.ports.firstOrNull() ?: throw IOException("Driver CH34x tidak menyediakan serial port")
                port.open(connection)
                // Same line coding and modem controls as SIM_SAWIT's UsbSoilMeter.openDriver().
                port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
                port.setDTR(true)
                port.setRTS(true)
                return Ch34xSerialSession(device, connection, port)
            } catch (e: Exception) {
                try { port?.close() } catch (_: Exception) {}
                try { connection.close() } catch (_: Exception) {}
                throw IOException("Inisialisasi CH34x serial 9600 8-N-1 gagal: ${e.message ?: e.javaClass.simpleName}", e)
            }
        }
    }
}
