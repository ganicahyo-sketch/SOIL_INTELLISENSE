package id.ac.uns.soilintellisense

/**
 * Decoder derived from Soil_Detector_1.0.2-2's USB receive handler.
 * Transport: CH34x USB-serial, vendor polling request, 19-byte response.
 * This is a device-specific packet format, not Modbus RTU.
 */
object SoilMeter8In1Protocol {
    const val VENDOR_ID = 0x1A86
    val PRODUCT_IDS = setOf(0x7523, 0x5523, 0x5512, 0xE010)
    const val RESPONSE_SIZE = 19
    const val POLL_INTERVAL_MS = 1_000L
    const val HISTORY_INTERVAL_MS = 60_000L

    /** Exact 48-byte polling command found in the vendor APK's one-second TimerTask. */
    val POLL_COMMAND: ByteArray = byteArrayOf(
        0x5A, 0xA5.toByte(), 0x2F, 0x12,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x02, 0x00, 0x03,
        0x00, 0x04, 0x00, 0x05, 0x00, 0x06, 0x00, 0x07,
        0x00, 0x08, 0x00, 0x09, 0x00, 0x10, 0x00, 0x11,
        0x00, 0x12, 0x00, 0x13, 0x00, 0x14, 0x09, 0x15,
        0x09, 0x16, 0x09, 0x17, 0x09, 0x18, 0x09, 0x19,
        0x09, 0x20, 0xD2.toByte(), 0xC9.toByte()
    )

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

    private fun u8(value: Byte): Int = value.toInt() and 0xFF
    private fun u16be(frame: ByteArray, highIndex: Int): Int =
        (u8(frame[highIndex]) shl 8) or u8(frame[highIndex + 1])

    /**
     * Vendor response field layout (all two-byte values are unsigned big-endian):
     * [3..4] moisture / 10; [5..6] temperature / 10; [7..8] EC µS/cm;
     * [9..10] pH / 10; [11..12] N; [13..14] P; [15..16] K; [17..18] Fertility.
     * N is preserved as N-tersedia for Soil-IntelliSense's agronomic interpretation.
     */
    fun parseResponse(frame: ByteArray): Sample? {
        // The vendor handler accepts a response only when its USB payload is exactly 19 bytes;
        // it does not validate bytes 0..2 as a header, so neither do we.
        if (frame.size != RESPONSE_SIZE) return null

        val moisture = u16be(frame, 3) / 10.0
        val temperature = u16be(frame, 5) / 10.0
        val ec = u16be(frame, 7).toDouble()
        val phValue = u16be(frame, 9) / 10.0
        val nAvailable = u16be(frame, 11).toDouble()
        val p = u16be(frame, 13).toDouble()
        val k = u16be(frame, 15).toDouble()
        val fertility = u16be(frame, 17).toDouble()
        val hex = frame.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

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

/**
 * Accumulates fragmented USB reads and re-synchronizes after noise/partial transfers.
 * Vendor responses are fixed 19-byte payloads without a validated magic header.
 * Alignment is therefore checked using the two stable physical fields at [3..6]
 * (moisture 0..100% and soil temperature 0..85 C), not invented register addresses.
 */
class SoilMeter8In1FrameAccumulator {
    private val pending = ArrayList<Byte>(SoilMeter8In1Protocol.RESPONSE_SIZE * 4)
    private var dropped = 0L
    private var rejectedCandidates = 0L

    fun append(source: ByteArray, count: Int): List<ByteArray> {
        val frames = ArrayList<ByteArray>()
        for (i in 0 until count.coerceIn(0, source.size)) pending.add(source[i])

        while (pending.size >= SoilMeter8In1Protocol.RESPONSE_SIZE) {
            val frame = ByteArray(SoilMeter8In1Protocol.RESPONSE_SIZE) { pending[it] }
            val sample = SoilMeter8In1Protocol.parseResponse(frame)
            val aligned = sample != null && sample.moisturePercent in 0.0..100.0 && sample.temperatureC in 0.0..85.0
            if (aligned) {
                frames.add(frame)
                pending.subList(0, SoilMeter8In1Protocol.RESPONSE_SIZE).clear()
            } else {
                // The vendor protocol has no confirmed 3-byte response magic.
                // Shift one byte and retry, so a partial/extra USB packet won't desynchronize all reads.
                pending.removeAt(0)
                dropped++
                rejectedCandidates++
            }
        }
        return frames
    }

    fun reset() { pending.clear(); dropped = 0L; rejectedCandidates = 0L }
    fun bufferedBytes(): Int = pending.size
    fun droppedBytes(): Long = dropped
    fun rejectedCandidates(): Long = rejectedCandidates
}
