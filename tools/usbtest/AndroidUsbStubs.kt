package android.hardware.usb

import java.nio.ByteBuffer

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

class UsbRequest {
    private var connection: UsbDeviceConnection? = null
    private var endpoint: UsbEndpoint? = null
    internal var buffer: ByteBuffer? = null
    var initialized = false
        private set
    var queueCount = 0
        private set
    var cancelled = false
        private set
    var closed = false
        private set

    fun initialize(connection: UsbDeviceConnection, endpoint: UsbEndpoint): Boolean {
        this.connection = connection
        this.endpoint = endpoint
        initialized = true
        return true
    }

    fun queue(buffer: ByteBuffer): Boolean {
        if (!initialized || cancelled || closed) return false
        this.buffer = buffer
        queueCount++
        connection!!.enqueue(this)
        return true
    }

    fun cancel(): Boolean { cancelled = true; connection?.remove(this); return true }
    fun close() { closed = true; connection?.remove(this) }
}

class UsbDeviceConnection(
    private val rxBytes: ByteArray = ByteArray(0),
    private val failControlRequest: Int? = null
) {
    val claimed = mutableListOf<UsbInterface>()
    val released = mutableListOf<UsbInterface>()
    val controlCalls = mutableListOf<List<Int>>()
    val bulkWrites = mutableListOf<ByteArray>()
    val bulkWriteCalls = mutableListOf<List<Int>>()
    val queuedRequests = mutableListOf<UsbRequest>()
    var closed = false
    var bulkReadCalled = false
    private var rxDelivered = false

    fun claimInterface(intf: UsbInterface, force: Boolean): Boolean { claimed += intf; return true }
    fun releaseInterface(intf: UsbInterface): Boolean { released += intf; return true }
    fun close() { closed = true }

    fun controlTransfer(requestType: Int, request: Int, value: Int, index: Int, buffer: ByteArray?, length: Int, timeout: Int): Int {
        controlCalls += listOf(requestType, request, value, index, length, timeout)
        if (failControlRequest == request) return -1
        if (requestType and UsbConstants.USB_DIR_IN != 0 && buffer != null) {
            val response = when (request to value) {
                0x5F to 0x0000 -> byteArrayOf(0x27, 0x00)
                0x95 to 0x2518 -> byteArrayOf(0x56, 0x00)
                else -> byteArrayOf(0x00, 0x00)
            }
            response.copyInto(buffer, 0, 0, minOf(response.size, buffer.size))
        }
        return length
    }

    fun bulkTransfer(endpoint: UsbEndpoint, buffer: ByteArray, length: Int, timeout: Int): Int {
        if (endpoint.direction == UsbConstants.USB_DIR_OUT) {
            bulkWrites += buffer.copyOf(length)
            bulkWriteCalls += listOf(timeout, length)
            return length
        }
        bulkReadCalled = true
        return -1
    }

    fun enqueue(request: UsbRequest) { queuedRequests += request }
    fun remove(request: UsbRequest) { queuedRequests.remove(request) }

    fun requestWait(): UsbRequest? {
        val request = queuedRequests.firstOrNull() ?: return null
        queuedRequests.removeAt(0)
        val buffer = request.buffer ?: return request
        buffer.clear()
        if (!rxDelivered) {
            val count = minOf(rxBytes.size, buffer.remaining())
            if (count > 0) buffer.put(rxBytes, 0, count)
            rxDelivered = true
        }
        return request
    }
}

class UsbManager(private val connection: UsbDeviceConnection?) {
    fun openDevice(device: UsbDevice): UsbDeviceConnection? = connection
}
