package id.ac.uns.soilintellisense

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.hardware.usb.UsbRequest
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.util.IdentityHashMap

/**
 * USB session matched to the transport used by Soil_Detector_1.0.2-2(1).apk.
 * CH34x serial interface FF/01/02; 9600 8-N-1; WCH control-transfer values;
 * Bulk OUT for the 48-byte vendor poll; 20 queued UsbRequests x 32-byte direct
 * buffers for asynchronous Bulk IN, consumed through UsbDeviceConnection.requestWait().
 * This meter protocol is proprietary and is not Modbus RTU.
 */
class WchCh34xUsbSession private constructor(
    val device: UsbDevice,
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val inputEndpoint: UsbEndpoint,
    private val outputEndpoint: UsbEndpoint
) : Closeable {
    @Volatile private var closed = false
    private val requestLock = Any()
    private val requests = ArrayList<UsbRequest>(VENDOR_REQUEST_POOL_SIZE)
    private val requestBuffers = IdentityHashMap<UsbRequest, ByteBuffer>()
    @Volatile private var requestsStarted = false

    val interfaceDescription: String = buildString {
        append("interface=").append(usbInterface.id)
        append(" class=0x").append(usbInterface.interfaceClass.toString(16))
        append(" subclass=0x").append(usbInterface.interfaceSubclass.toString(16))
        append(" protocol=0x").append(usbInterface.interfaceProtocol.toString(16))
        append(" IN=0x").append(inputEndpoint.address.toString(16))
        append(" (max ").append(inputEndpoint.maxPacketSize).append(" B)")
        append(" OUT=0x").append(outputEndpoint.address.toString(16))
        append(" (max ").append(outputEndpoint.maxPacketSize).append(" B)")
        append(" · RX=20 UsbRequest×32 B")
    }

    /** Vendor driver writes each complete request with a 10-second bulk-transfer timeout. */
    fun write(bytes: ByteArray, timeoutMs: Int = VENDOR_WRITE_TIMEOUT_MS): Int {
        check(!closed) { "USB session sudah ditutup" }
        return connection.bulkTransfer(outputEndpoint, bytes, bytes.size, timeoutMs)
    }

    /** Queue the same 20 asynchronous IN requests used by the vendor WCH driver. */
    fun startAsyncReads() {
        synchronized(requestLock) {
            check(!closed) { "USB session sudah ditutup" }
            if (requestsStarted) return
            repeat(VENDOR_REQUEST_POOL_SIZE) { index ->
                val request = UsbRequest()
                if (!request.initialize(connection, inputEndpoint)) {
                    try { request.close() } catch (_: Exception) {}
                    throw IOException("UsbRequest #$index gagal diinisialisasi pada endpoint IN 0x${inputEndpoint.address.toString(16)}")
                }
                val buffer = ByteBuffer.allocateDirect(VENDOR_READ_BUFFER_SIZE)
                if (!request.queue(buffer)) {
                    try { request.close() } catch (_: Exception) {}
                    throw IOException("UsbRequest #$index gagal masuk antrean IN")
                }
                requests += request
                requestBuffers[request] = buffer
            }
            requestsStarted = true
        }
    }

    /**
     * Wait for one completed request, copy the received bytes, clear its direct
     * buffer, and immediately re-queue it. Null means the USB request stream ended.
     */
    fun readAsyncChunk(): ByteArray? {
        check(!closed) { "USB session sudah ditutup" }
        if (!requestsStarted) throw IllegalStateException("Antrean UsbRequest belum dimulai")
        val completed = connection.requestWait() ?: return null
        synchronized(requestLock) {
            val buffer = requestBuffers[completed] ?: return null
            val received = buffer.position().coerceIn(0, buffer.capacity())
            val bytes = ByteArray(received)
            buffer.flip()
            if (received > 0) buffer.get(bytes, 0, received)
            buffer.clear()
            if (!closed && !completed.queue(buffer)) {
                throw IOException("UsbRequest gagal dimasukkan ulang setelah menerima $received byte")
            }
            return bytes
        }
    }

    private fun controlOut(request: Int, value: Int, index: Int = 0): Int =
        connection.controlTransfer(
            UsbConstants.USB_TYPE_VENDOR or UsbConstants.USB_DIR_OUT,
            request, value, index, null, 0, CONTROL_TIMEOUT_MS
        )

    private fun controlIn(request: Int, value: Int, expectedLength: Int = 2): ByteArray {
        val buffer = ByteArray(expectedLength)
        val count = connection.controlTransfer(
            UsbConstants.USB_TYPE_VENDOR or UsbConstants.USB_DIR_IN,
            request, value, 0, buffer, buffer.size, CONTROL_TIMEOUT_MS
        )
        if (count != expectedLength) {
            throw IOException("WCH control-IN 0x${request.toString(16)} gagal: diterima $count/$expectedLength byte")
        }
        return buffer
    }

    private fun requireControlOut(label: String, request: Int, value: Int, index: Int = 0) {
        val result = controlOut(request, value, index)
        // Android returns zero for a successful zero-length vendor control transfer.
        if (result < 0) throw IOException("Inisialisasi vendor $label gagal (controlTransfer=$result)")
    }

    /** Exact WCH control values found in the vendor driver for 9600 baud and 8-N-1. */
    fun initializeLikeVendor() {
        // Reset/enable UART and read the CH34x chip-version bytes.
        requireControlOut("UART init 0xA1", 0xA1, 0x0000, 0x0000)
        controlIn(0x5F, 0x0000, 2)

        // Vendor 9600-baud divisor values (do not recalculate with a generic CH340 formula).
        requireControlOut("baud 9600 high", 0x9A, 0x1312, 0xD982)
        requireControlOut("baud 9600 low", 0x9A, 0x0F2C, 0x0004)

        // Read UART line state, disable flow control, and deassert DTR/RTS.
        controlIn(0x95, 0x2518, 2)
        requireControlOut("flow control NONE", 0x9A, 0x2727, 0x0000)
        requireControlOut("DTR/RTS idle", 0xA4, 0x00FF, 0x0000)

        // 0xC3 = RX enable (0x80) | TX enable (0x40) | 8 data bits (0x03), no parity, one stop bit.
        requireControlOut("serial format 8-N-1", 0x9A, 0x2518, 0x00C3)
    }

    override fun close() {
        synchronized(requestLock) {
            if (closed) return
            closed = true
            requests.forEach { request ->
                try { request.cancel() } catch (_: Exception) {}
                try { request.close() } catch (_: Exception) {}
            }
            requests.clear()
            requestBuffers.clear()
            requestsStarted = false
        }
        try { connection.releaseInterface(usbInterface) } catch (_: Exception) {}
        try { connection.close() } catch (_: Exception) {}
    }

    companion object {
        const val VENDOR_REQUEST_POOL_SIZE = 20
        const val VENDOR_READ_BUFFER_SIZE = 32
        const val VENDOR_APP_READ_BUFFER_SIZE = 128
        const val VENDOR_WRITE_TIMEOUT_MS = 10_000
        const val CONTROL_TIMEOUT_MS = 500

        fun open(usbManager: UsbManager, device: UsbDevice): WchCh34xUsbSession {
            val connection = usbManager.openDevice(device)
                ?: throw IOException("Android tidak dapat membuka perangkat; izin USB belum diberikan atau ditolak")
            var claimed: UsbInterface? = null
            var session: WchCh34xUsbSession? = null
            try {
                val selected = (0 until device.interfaceCount).firstNotNullOfOrNull { index ->
                    val iface = device.getInterface(index)
                    val vendorSerial = iface.interfaceClass == 0xFF && iface.interfaceSubclass == 0x01 && iface.interfaceProtocol == 0x02
                    if (!vendorSerial) return@firstNotNullOfOrNull null
                    val bulk = (0 until iface.endpointCount).map { iface.getEndpoint(it) }
                        .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
                    // Vendor's read driver selects a Bulk-IN endpoint with a 32-byte max packet.
                    val input = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_IN && it.maxPacketSize == VENDOR_READ_BUFFER_SIZE }
                    val output = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
                    if (input != null && output != null) Triple(iface, input, output) else null
                } ?: throw IOException(
                    "Interface serial vendor tidak cocok. APK vendor memerlukan WCH FF/01/02, Bulk IN maxPacket=32 byte, dan Bulk OUT. " +
                        "Descriptor aktual: " + (0 until device.interfaceCount).joinToString { index ->
                            val iface = device.getInterface(index)
                            val eps = (0 until iface.endpointCount).joinToString { epIndex ->
                                val ep = iface.getEndpoint(epIndex)
                                "0x${ep.address.toString(16)}:type=${ep.type}:dir=${ep.direction}:max=${ep.maxPacketSize}"
                            }
                            "#${iface.id}=class:${iface.interfaceClass.toString(16)}/sub:${iface.interfaceSubclass.toString(16)}/proto:${iface.interfaceProtocol.toString(16)}/[$eps]"
                        }
                )
                val iface = selected.first
                if (!connection.claimInterface(iface, true)) throw IOException("Gagal claim interface WCH ${iface.id}")
                claimed = iface
                session = WchCh34xUsbSession(device, connection, iface, selected.second, selected.third)
                session.initializeLikeVendor()
                session.startAsyncReads()
                return session
            } catch (e: Exception) {
                if (session != null) {
                    try { session.close() } catch (_: Exception) {}
                } else {
                    claimed?.let { try { connection.releaseInterface(it) } catch (_: Exception) {} }
                    try { connection.close() } catch (_: Exception) {}
                }
                throw IOException("Pembukaan/inisialisasi USB seperti APK vendor gagal: ${e.message}", e)
            }
        }
    }
}
