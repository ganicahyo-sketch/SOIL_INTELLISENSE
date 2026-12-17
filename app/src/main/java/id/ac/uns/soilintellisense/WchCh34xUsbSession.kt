package id.ac.uns.soilintellisense

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import java.io.Closeable
import java.io.IOException

/**
 * Native WCH CH34x USB bulk transport.
 * Implements the standard CH340/CH341 vendor control-transfer initialization and
 * selects the WCH vendor serial interface FF/01/02 and its bulk IN/OUT endpoints,
 * matching the interface selection in the supplied vendor Android driver.
 * The sensor's application protocol is handled separately by SoilMeter8In1Protocol.
 */
class WchCh34xUsbSession private constructor(
    val device: UsbDevice,
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val inputEndpoint: UsbEndpoint,
    private val outputEndpoint: UsbEndpoint
) : Closeable {
    @Volatile private var closed = false

    val interfaceDescription: String = buildString {
        append("interface=").append(usbInterface.id)
        append(" class=0x").append(usbInterface.interfaceClass.toString(16))
        append(" subclass=0x").append(usbInterface.interfaceSubclass.toString(16))
        append(" protocol=0x").append(usbInterface.interfaceProtocol.toString(16))
        append(" IN=0x").append(inputEndpoint.address.toString(16))
        append(" (max ").append(inputEndpoint.maxPacketSize).append(" B)")
        append(" OUT=0x").append(outputEndpoint.address.toString(16))
        append(" (max ").append(outputEndpoint.maxPacketSize).append(" B)")
    }

    fun write(bytes: ByteArray, timeoutMs: Int = 1000): Int {
        check(!closed) { "USB session sudah ditutup" }
        return connection.bulkTransfer(outputEndpoint, bytes, bytes.size, timeoutMs)
    }

    /** Returns -1 on a normal bulk-transfer timeout, as Android UsbDeviceConnection does. */
    fun read(buffer: ByteArray, timeoutMs: Int = 250): Int {
        check(!closed) { "USB session sudah ditutup" }
        return connection.bulkTransfer(inputEndpoint, buffer, buffer.size, timeoutMs)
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

    private fun checkState(label: String, request: Int, value: Int, requireSecondByteZero: Boolean = true) {
        val bytes = controlIn(request, value, 2)
        if (requireSecondByteZero && (bytes[1].toInt() and 0xFF) != 0) {
            throw IOException("Respons WCH $label tidak sesuai: ${bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }}")
        }
    }

    private fun requireControlOut(label: String, request: Int, value: Int, index: Int = 0) {
        val result = controlOut(request, value, index)
        if (result < 0) throw IOException("WCH $label gagal (controlTransfer=$result)")
    }

    /** CH34x initialization sequence used by the upstream CH34x serial driver. */
    fun initialize9600_8N1() {
        checkState("init #1", 0x5F, 0x0000)
        requireControlOut("init #2", 0xA1, 0x0000)
        setBaudRate(9600)
        checkState("init #4", 0x95, 0x2518)
        requireControlOut("format 8-N-1", 0x9A, 0x2518, 0x00C3)
        checkState("init #6", 0x95, 0x0706, requireSecondByteZero = false)
        requireControlOut("init #7", 0xA1, 0x501F, 0xD90A)
        setBaudRate(9600)
        // Keep DTR/RTS deasserted and hardware flow control disabled, matching vendor defaults.
        requireControlOut("DTR/RTS", 0xA4, 0xFFFF, 0x0000)
        checkState("init #10", 0x95, 0x0706, requireSecondByteZero = false)
        requireControlOut("flow control NONE", 0x9A, 0x2727, 0x0000)
    }

    private fun setBaudRate(baudRate: Int) {
        require(baudRate > 0) { "Baud rate tidak valid" }
        var factor = 1_532_620_800L / baudRate.toLong()
        var divisor = 3
        while (factor > 0xFFF0L && divisor > 0) {
            factor = factor shr 3
            divisor--
        }
        if (factor > 0xFFF0L) throw IOException("Baud rate $baudRate tidak didukung CH34x")
        factor = 0x10000L - factor
        divisor = divisor or 0x0080 // make CH341A transmit without waiting for a full buffer
        val value1 = ((factor and 0xFF00L) or divisor.toLong()).toInt()
        val value2 = (factor and 0xFFL).toInt()
        requireControlOut("set baud #1", 0x9A, 0x1312, value1)
        requireControlOut("set baud #2", 0x9A, 0x0F2C, value2)
    }

    override fun close() {
        if (closed) return
        closed = true
        try { connection.releaseInterface(usbInterface) } catch (_: Exception) {}
        try { connection.close() } catch (_: Exception) {}
    }

    companion object {
        private const val CONTROL_TIMEOUT_MS = 1500

        fun open(usbManager: UsbManager, device: UsbDevice): WchCh34xUsbSession {
            val connection = usbManager.openDevice(device)
                ?: throw IOException("Android tidak dapat membuka perangkat; izin USB belum diberikan atau ditolak")

            try {
                val selected = (0 until device.interfaceCount).firstNotNullOfOrNull { index ->
                    val iface = device.getInterface(index)
                    val isVendorSerialInterface = iface.interfaceClass == 0xFF &&
                        iface.interfaceSubclass == 0x01 && iface.interfaceProtocol == 0x02
                    if (!isVendorSerialInterface) return@firstNotNullOfOrNull null
                    val bulk = (0 until iface.endpointCount).map { iface.getEndpoint(it) }
                        .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
                    val input = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_IN }
                    val output = bulk.firstOrNull { it.direction == UsbConstants.USB_DIR_OUT }
                    if (input != null && output != null) Triple(iface, input, output) else null
                } ?: throw IOException(
                    "Driver vendor memerlukan interface serial WCH FF/01/02 dengan endpoint Bulk IN dan Bulk OUT. " +
                        "Interface perangkat=${device.interfaceCount}; " +
                        (0 until device.interfaceCount).joinToString { index ->
                            val iface = device.getInterface(index)
                            val endpointSummary = (0 until iface.endpointCount).joinToString { epIndex ->
                                val ep = iface.getEndpoint(epIndex)
                                "0x${ep.address.toString(16)}:type=${ep.type}:dir=${ep.direction}:max=${ep.maxPacketSize}"
                            }
                            "#${iface.id}:class=0x${iface.interfaceClass.toString(16)}/" +
                                "sub=0x${iface.interfaceSubclass.toString(16)}/" +
                                "proto=0x${iface.interfaceProtocol.toString(16)}/eps=[$endpointSummary]"
                        }
                )
                val iface = selected.first
                if (!connection.claimInterface(iface, true)) {
                    throw IOException("Gagal claim interface ${iface.id} (${iface.interfaceClass}/${iface.interfaceSubclass}/${iface.interfaceProtocol})")
                }

                val session = WchCh34xUsbSession(device, connection, iface, selected.second, selected.third)
                try {
                    session.initialize9600_8N1()
                } catch (e: Exception) {
                    session.close()
                    throw IOException("Inisialisasi WCH CH34x gagal pada ${session.interfaceDescription}: ${e.message}", e)
                }
                return session
            } catch (e: Exception) {
                try { connection.close() } catch (_: Exception) {}
                throw e
            }
        }
    }
}
