package id.ac.uns.soilintellisense

/**
 * Modbus RTU protocol read from the working SIM_SAWIT v1.5.31 APK.
 * Unit=1; primary FC04, fallback FC03; register block 0x0000..0x0007.
 */
object SoilMeter8In1Protocol {
    const val VENDOR_ID = 0x1A86
    val PRODUCT_IDS = setOf(0x7523, 0x5523, 0x5512, 0xE010)
    const val UNIT_ID = 1
    const val PRIMARY_FUNCTION = 0x04 // Read Input Registers
    const val FALLBACK_FUNCTION = 0x03 // Read Holding Registers
    const val START_REGISTER = 0
    const val REGISTER_COUNT = 8
    const val POLL_INTERVAL_MS = 1_000L
    const val HISTORY_INTERVAL_MS = 60_000L
    const val RESPONSE_TIMEOUT_MS = 1_300L
    const val READ_CHUNK_TIMEOUT_MS = 180
    const val WRITE_TIMEOUT_MS = 700
    const val MAX_RESPONSE_BYTES = 96

    data class Sample(
        val temperatureC: Double,
        val moisturePercent: Double,
        val ecMicroSiemensCm: Double,
        val ph: Double,
        val nitrogenAvailableMgKg: Double,
        val phosphorusMgKg: Double,
        val potassiumMgKg: Double,
        val fertilityValue: Double,
        val rawFrameHex: String,
        val phValid: Boolean
    )

    data class RegisterRead(
        val registers: IntArray,
        val rawFrames: List<ByteArray>,
        val functionCode: Int
    )

    /** Standard Modbus RTU request: address, function, start, count, CRC low, CRC high. */
    fun buildReadRequest(functionCode: Int, startRegister: Int, quantity: Int): ByteArray {
        require(functionCode == 0x03 || functionCode == 0x04) { "Function Modbus harus 0x03 atau 0x04" }
        require(startRegister in 0..0xFFFF) { "Alamat register di luar rentang 16-bit" }
        require(quantity in 1..125) { "Jumlah register di luar rentang Modbus" }
        val request = byteArrayOf(
            UNIT_ID.toByte(), functionCode.toByte(),
            (startRegister ushr 8).toByte(), startRegister.toByte(),
            (quantity ushr 8).toByte(), quantity.toByte(),
            0, 0
        )
        val crc = crc16(request, 0, 6)
        request[6] = (crc and 0xFF).toByte()
        request[7] = ((crc ushr 8) and 0xFF).toByte()
        return request
    }

    /** Modbus CRC-16 (poly 0xA001, init 0xFFFF), returned as unsigned 16-bit value. */
    fun crc16(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): Int {
        require(offset >= 0 && length >= 0 && offset + length <= bytes.size)
        var crc = 0xFFFF
        for (i in offset until offset + length) {
            crc = crc xor (bytes[i].toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    /**
     * Parse exactly one response frame for a requested block. Function/address/byte count
     * and CRC are all checked; exception frames, truncated frames and noise are rejected.
     */
    fun parseResponseFrame(frame: ByteArray, functionCode: Int, quantity: Int): IntArray? {
        val expectedLength = 5 + quantity * 2
        if (frame.size != expectedLength) return null
        if ((frame[0].toInt() and 0xFF) != UNIT_ID) return null
        if ((frame[1].toInt() and 0xFF) != functionCode) return null
        if ((frame[2].toInt() and 0xFF) != quantity * 2) return null
        val receivedCrc = (frame[frame.lastIndex - 1].toInt() and 0xFF) or
            ((frame[frame.lastIndex].toInt() and 0xFF) shl 8)
        if (crc16(frame, 0, frame.size - 2) != receivedCrc) return null
        return IntArray(quantity) { index ->
            val hi = frame[3 + index * 2].toInt() and 0xFF
            val lo = frame[4 + index * 2].toInt() and 0xFF
            (hi shl 8) or lo
        }
    }

    /** Scan a possibly fragmented/noisy byte stream for a valid response frame. */
    fun findResponseFrame(stream: ByteArray, functionCode: Int, quantity: Int): ByteArray? {
        val length = 5 + quantity * 2
        if (stream.size < length) return null
        for (offset in 0..(stream.size - length)) {
            if ((stream[offset].toInt() and 0xFF) != UNIT_ID) continue
            if ((stream[offset + 1].toInt() and 0xFF) != functionCode) continue
            if ((stream[offset + 2].toInt() and 0xFF) != quantity * 2) continue
            val candidate = stream.copyOfRange(offset, offset + length)
            if (parseResponseFrame(candidate, functionCode, quantity) != null) return candidate
        }
        return null
    }

    /** Map eight registers exactly as the sample app: moisture, temp, EC, pH, N, P, K, fertility. */
    fun sampleFromRegisters(registers: IntArray, rawFrames: List<ByteArray>): Sample? {
        if (registers.size != REGISTER_COUNT || rawFrames.isEmpty()) return null
        val moisture = registers[0] / 10.0
        val temperature = registers[1] / 10.0
        val ec = registers[2].toDouble()
        val phValue = registers[3] / 10.0
        val nAvailable = registers[4].toDouble()
        val p = registers[5].toDouble()
        val k = registers[6].toDouble()
        val fertility = registers[7].toDouble()
        val hex = rawFrames.joinToString(" | ") { frame ->
            frame.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
        }
        return Sample(
            temperatureC = temperature,
            moisturePercent = moisture,
            ecMicroSiemensCm = ec,
            ph = phValue,
            nitrogenAvailableMgKg = nAvailable,
            phosphorusMgKg = p,
            potassiumMgKg = k,
            fertilityValue = fertility,
            rawFrameHex = hex,
            phValid = phValue in 0.0..14.0
        )
    }
}
