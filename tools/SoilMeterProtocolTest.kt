import id.ac.uns.soilintellisense.SoilMeter8In1Protocol
import id.ac.uns.soilintellisense.SoilMeter8In1FrameAccumulator

fun main() {
    check(SoilMeter8In1Protocol.POLL_COMMAND.size == 48) { "Poll command must be 48 bytes" }
    val expectedStart = listOf(0x5A,0xA5,0x2F,0x12)
    check(SoilMeter8In1Protocol.POLL_COMMAND.take(4).map { it.toInt() and 0xff } == expectedStart)
    check((SoilMeter8In1Protocol.POLL_COMMAND.last().toInt() and 0xff) == 0xC9)

    val frame = byteArrayOf(
        0x5A, 0xA5.toByte(), 0x13,
        0x02, 0xD0.toByte(), // moisture 72.0%
        0x01, 0x23,          // temperature 29.1 C
        0x01, 0xF4.toByte(), // EC 500 uS/cm
        0x00, 0x3A,          // pH 5.8
        0x00, 0x7E,          // N available 126 mg/kg
        0x00, 0x2D,          // P 45 mg/kg
        0x00, 0xD2.toByte(), // K 210 mg/kg
        0x00, 0x09           // Fertility meter 9
    )
    val parsed = SoilMeter8In1Protocol.parseResponse(frame) ?: error("Valid 19-byte frame not parsed")
    check(parsed.moisturePercent == 72.0)
    check(parsed.temperatureC == 29.1)
    check(parsed.ecMicroSiemensCm == 500.0)
    check(parsed.ph == 5.8 && parsed.phValid)
    check(parsed.nitrogenAvailableMgKg == 126.0)
    check(parsed.phosphorusMgKg == 45.0)
    check(parsed.potassiumMgKg == 210.0)
    check(parsed.fertilityValue == 9.0)

    val invalidPh = frame.copyOf().also { it[9] = 0x01; it[10] = 0x00 }
    check(SoilMeter8In1Protocol.parseResponse(invalidPh)?.phValid == false)
    check(SoilMeter8In1Protocol.parseResponse(frame.copyOf(18)) == null)

    val accumulator = SoilMeter8In1FrameAccumulator()
    check(accumulator.append(frame.copyOfRange(0, 7), 7).isEmpty())
    val rest = frame.copyOfRange(7, 19)
    val first = accumulator.append(rest, rest.size)
    check(first.size == 1 && first[0].contentEquals(frame))
    val pair = frame + frame
    val both = accumulator.append(pair, pair.size)
    check(both.size == 2 && both.all { it.size == 19 })

    // Confirm vendor parser behavior: a 19-byte payload is parsed by offsets/length, not magic bytes.
    val noMagicHeader = frame.copyOf().also { it[0] = 0x01; it[1] = 0x02 }
    check(SoilMeter8In1Protocol.parseResponse(noMagicHeader)?.ph == 5.8)

    println("PASS: request bytes, all 8 sensor fields, scale factors, pH validation, 19-byte length, fragmented and consecutive frames")
    println("POLL_HEX=" + SoilMeter8In1Protocol.POLL_COMMAND.joinToString(" ") { "%02X".format(it.toInt() and 0xff) })
}
