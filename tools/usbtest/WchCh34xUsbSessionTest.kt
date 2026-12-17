import android.hardware.usb.*
import id.ac.uns.soilintellisense.WchCh34xUsbSession

fun main() {
    val generic = UsbInterface(0, 0xFF, 0x00, 0x00, listOf(
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_IN, 0x81),
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_OUT, 0x02)
    ))
    val vendor = UsbInterface(1, 0xFF, 0x01, 0x02, listOf(
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_OUT, 0x04, 32),
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_IN, 0x83, 32)
    ))
    val frame = byteArrayOf(0x5A, 0xA5.toByte(), 0x13, 0x02, 0xD0.toByte(), 0x01, 0x23, 0x01, 0xF4.toByte(), 0x00, 0x3A, 0x00, 0x7E, 0x00, 0x2D, 0x00, 0xD2.toByte(), 0x00, 0x09)
    val connection = UsbDeviceConnection(frame)
    val device = UsbDevice(0x1A86, 0x7523, listOf(generic, vendor))
    val session = WchCh34xUsbSession.open(UsbManager(connection), device)

    check(connection.claimed.size == 1 && connection.claimed.single() === vendor) { "Must select WCH FF/01/02 interface, not the first bulk interface" }
    check(session.interfaceDescription.contains("interface=1"))
    check(session.interfaceDescription.contains("IN=0x83") && session.interfaceDescription.contains("OUT=0x4"))
    check(connection.controlCalls.any { it[1] == 0x5F }) { "WCH version request missing" }
    check(connection.controlCalls.any { it[1] == 0x9A && it[2] == 0x2518 && it[3] == 0x00C3 }) { "8-N-1 configuration missing" }

    val request = byteArrayOf(0x5A, 0xA5.toByte(), 0x2F, 0x12)
    check(session.write(request) == request.size)
    check(connection.bulkWrites.single().contentEquals(request))
    val rx = ByteArray(128)
    check(session.read(rx, 220) == frame.size)
    check(rx.copyOf(frame.size).contentEquals(frame))

    session.close()
    check(connection.released.single() === vendor && connection.closed)

    // Failure must be explicit when the interface has no matching bulk endpoint pair.
    val badDevice = UsbDevice(0x1A86, 0x7523, listOf(UsbInterface(0, 0xFF, 0x01, 0x02, listOf(
        UsbEndpoint(UsbConstants.USB_ENDPOINT_XFER_BULK, UsbConstants.USB_DIR_IN, 0x81)
    ))))
    var noEndpointsFailed = false
    try { WchCh34xUsbSession.open(UsbManager(UsbDeviceConnection()), badDevice) }
    catch (e: Exception) { noEndpointsFailed = e.message?.contains("FF/01/02") == true }
    check(noEndpointsFailed) { "Missing OUT endpoint must not be treated as connected" }

    // A generic bulk interface is not enough: the vendor Android driver requires WCH FF/01/02.
    val wrongInterfaceDevice = UsbDevice(0x1A86, 0x7523, listOf(generic))
    var wrongInterfaceFailed = false
    try { WchCh34xUsbSession.open(UsbManager(UsbDeviceConnection()), wrongInterfaceDevice) }
    catch (e: Exception) { wrongInterfaceFailed = e.message?.contains("FF/01/02") == true }
    check(wrongInterfaceFailed) { "A non-vendor USB interface must not be selected as a serial port" }

    println("PASS: exact WCH FF/01/02 interface selection, CH34x init/9600 8-N-1, TX/RX bulk transport, endpoint diagnostics, interface release, and invalid-interface errors")
}
