package android.hardware.usb

object UsbConstants {
    const val USB_DIR_OUT = 0x00
    const val USB_DIR_IN = 0x80
    const val USB_TYPE_VENDOR = 0x40
    const val USB_ENDPOINT_XFER_BULK = 2
}

class UsbEndpoint(
    val type: Int,
    val direction: Int,
    val address: Int,
    val maxPacketSize: Int = 64
)

class UsbInterface(
    val id: Int,
    val interfaceClass: Int,
    val interfaceSubclass: Int,
    val interfaceProtocol: Int,
    private val endpoints: List<UsbEndpoint>
) {
    val endpointCount: Int get() = endpoints.size
    fun getEndpoint(index: Int): UsbEndpoint = endpoints[index]
}

class UsbDevice(
    val vendorId: Int,
    val productId: Int,
    private val interfaces: List<UsbInterface>
) {
    val interfaceCount: Int get() = interfaces.size
    fun getInterface(index: Int): UsbInterface = interfaces[index]
}

class UsbDeviceConnection(
    private val rxBytes: ByteArray = ByteArray(0),
    private val failControlRequest: Int? = null
) {
    val claimed = mutableListOf<UsbInterface>()
    val released = mutableListOf<UsbInterface>()
    val controlCalls = mutableListOf<List<Int>>()
    val bulkWrites = mutableListOf<ByteArray>()
    var closed = false
    var lastRxRead = false

    fun claimInterface(intf: UsbInterface, force: Boolean): Boolean {
        claimed += intf
        return true
    }
    fun releaseInterface(intf: UsbInterface): Boolean { released += intf; return true }
    fun close() { closed = true }

    fun controlTransfer(
        requestType: Int, request: Int, value: Int, index: Int,
        buffer: ByteArray?, length: Int, timeout: Int
    ): Int {
        controlCalls += listOf(requestType, request, value, index, length)
        if (failControlRequest == request) return -1
        if (requestType and UsbConstants.USB_DIR_IN != 0 && buffer != null) {
            val response = when (request to value) {
                0x5F to 0x0000 -> byteArrayOf(0x27, 0x00)
                0x95 to 0x2518 -> byteArrayOf(0x56, 0x00)
                0x95 to 0x0706 -> byteArrayOf(0x00, 0x00)
                else -> ByteArray(length)
            }
            response.copyInto(buffer, 0, 0, minOf(response.size, buffer.size))
        }
        return length
    }

    fun bulkTransfer(endpoint: UsbEndpoint, buffer: ByteArray, length: Int, timeout: Int): Int {
        if (endpoint.direction == UsbConstants.USB_DIR_OUT) {
            bulkWrites += buffer.copyOf(length)
            return length
        }
        lastRxRead = true
        val count = minOf(rxBytes.size, length)
        if (count > 0) rxBytes.copyInto(buffer, 0, 0, count)
        return count
    }
}

class UsbManager(private val connection: UsbDeviceConnection?) {
    fun openDevice(device: UsbDevice): UsbDeviceConnection? = connection
}
