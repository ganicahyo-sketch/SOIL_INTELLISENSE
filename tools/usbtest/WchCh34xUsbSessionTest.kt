import android.hardware.usb.*
import id.ac.uns.soilintellisense.WchCh34xUsbSession

fun main() {
    val generic = UsbInterface(0, 0xFF, 0x00, 0x00, listOf(
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_IN, 0x81, 32),
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_OUT, 0x02, 32)
    ))
    val vendor = UsbInterface(1, 0xFF, 0x01, 0x02, listOf(
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_OUT, 0x04, 32),
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_IN, 0x83, 32)
    ))
    val frame = byteArrayOf(0x5A, 0xA5.toByte(), 0x13, 0x02, 0xD0.toByte(), 0x01, 0x23, 0x01, 0xF4.toByte(), 0x00, 0x3A, 0x00, 0x7E, 0x00, 0x2D, 0x00, 0xD2.toByte(), 0x00, 0x09)
    val connection = UsbDeviceConnection(frame)
    val device = UsbDevice(0x1A86, 0x7523, listOf(generic, vendor))
    val session = WchCh34xUsbSession.open(UsbManager(connection), device)

    check(connection.claimed.size == 1 && connection.claimed.single() === vendor) { "Must select WCH FF/01/02 interface" }
    check(session.interfaceDescription.contains("interface=1"))
    check(session.interfaceDescription.contains("IN=0x83") && session.interfaceDescription.contains("OUT=0x4"))
    check(session.interfaceDescription.contains("20 UsbRequest"))

    // The vendor uses fixed control values for 9600 baud, no generic divisor formula.
    check(connection.controlCalls.any { it[1] == 0x9A && it[2] == 0x1312 && it[3] == 0xD982 && it[5] == 500 }) { "Vendor 9600 high divisor missing" }
    check(connection.controlCalls.any { it[1] == 0x9A && it[2] == 0x0F2C && it[3] == 0x0004 && it[5] == 500 }) { "Vendor 9600 low divisor missing" }
    check(connection.controlCalls.any { it[1] == 0xA4 && it[2] == 0x00FF && it[3] == 0 }) { "Vendor DTR/RTS idle value missing" }
    check(connection.controlCalls.any { it[1] == 0x9A && it[2] == 0x2518 && it[3] == 0x00C3 }) { "Vendor 8-N-1 line control missing" }
    check(connection.controlCalls.any { it[1] == 0x9A && it[2] == 0x2727 && it[3] == 0 }) { "Vendor no-flow-control value missing" }
    check(connection.controlCalls.all { it[5] == 500 }) { "Vendor control-transfer timeout must be 500 ms" }

    // The vendor primes exactly twenty direct 32-byte UsbRequest buffers before waiting.
    check(connection.queuedRequests.size == 20) { "Expected 20 queued USB requests, got ${connection.queuedRequests.size}" }
    check(connection.queuedRequests.all { it.buffer?.capacity() == 32 }) { "Each vendor IN request must have a 32-byte buffer" }

    val poll = byteArrayOf(
        0x5A, 0xA5.toByte(), 0x2F, 0x12,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x02, 0x00, 0x03,
        0x00, 0x04, 0x00, 0x05, 0x00, 0x06, 0x00, 0x07,
        0x00, 0x08, 0x00, 0x09, 0x00, 0x10, 0x00, 0x11,
        0x00, 0x12, 0x00, 0x13, 0x00, 0x14, 0x09, 0x15,
        0x09, 0x16, 0x09, 0x17, 0x09, 0x18, 0x09, 0x19,
        0x09, 0x20, 0xD2.toByte(), 0xC9.toByte()
    )
    check(poll.size == 48)
    check(session.write(poll) == 48)
    check(connection.bulkWrites.single().contentEquals(poll))
    check(connection.bulkWriteCalls.single() == listOf(10_000, 48)) { "Vendor Bulk OUT timeout must be 10 seconds" }

    val received = session.readAsyncChunk()
    check(received != null && received.contentEquals(frame)) { "UsbRequest/requestWait must return the 19-byte vendor response" }
    check(connection.queuedRequests.size == 20) { "Completed UsbRequest must be re-queued; queue must stay at 20" }
    check(!connection.bulkReadCalled) { "RX must use UsbRequest/requestWait, not bulkTransfer polling" }

    session.close()
    check(connection.released.single() === vendor && connection.closed)
    check(connection.queuedRequests.isEmpty()) { "All queued reads must be cancelled during close" }

    val badInPacket = UsbDevice(0x1A86, 0x7523, listOf(UsbInterface(0, 0xFF, 0x01, 0x02, listOf(
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_IN, 0x81, 64),
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_OUT, 0x02, 32)
    ))))
    var packetSizeFailed = false
    try { WchCh34xUsbSession.open(UsbManager(UsbDeviceConnection()), badInPacket) }
    catch (e: Exception) { packetSizeFailed = e.message?.contains("Bulk IN maxPacket=32") == true }
    check(packetSizeFailed) { "IN endpoint not matching vendor's 32-byte packet must fail explicitly" }

    println("PASS: vendor WCH FF/01/02 interface, exact 9600 baud control values, 500ms control timeout, 8-N-1, 20x32-byte UsbRequest queue, 10s Bulk OUT, 48-byte poll, 19-byte RX via requestWait, and re-queue")
}
