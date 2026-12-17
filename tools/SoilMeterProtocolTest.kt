import id.ac.uns.soilintellisense.SoilMeter8In1Protocol
import id.ac.uns.soilintellisense.SoilMeter8In1FrameAccumulator

fun main() {
    check(SoilMeter8In1Protocol.POLL_COMMAND.size == 48) { "Poll command must be 48 bytes" }
    val expectedPollHex = "5A A5 2F 12 00 00 00 01 00 02 00 03 00 04 00 05 00 06 00 07 00 08 00 09 00 10 00 11 00 12 00 13 00 14 09 15 09 16 09 17 09 18 09 19 09 20 D2 C9"
    val actualPollHex = SoilMeter8In1Protocol.POLL_COMMAND.joinToString(" ") { "%02X".format(it.toInt() and 0xff) }
    check(actualPollHex == expectedPollHex) { "The poll frame must exactly match the vendor APK bytes" }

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

    // Recover alignment after a single leading noise byte and a fragmented transfer.
    val noisyAccumulator = SoilMeter8In1FrameAccumulator()
    val noisy = byteArrayOf(0x7E) + frame + frame
    val noisyFirst = noisyAccumulator.append(noisy.copyOfRange(0, 11), 11)
    check(noisyFirst.isEmpty())
    val noisyRest = noisy.copyOfRange(11, noisy.size)
    val recovered = noisyAccumulator.append(noisyRest, noisyRest.size)
    check(recovered.size == 2 && recovered.all { it.contentEquals(frame) })
    check(noisyAccumulator.droppedBytes() == 1L) { "Accumulator must discard one leading noise byte to resynchronize" }

    // Confirm vendor parser behavior: a 19-byte payload is parsed by offsets/length, not magic bytes.
    val noMagicHeader = frame.copyOf().also { it[0] = 0x01; it[1] = 0x02 }
    check(SoilMeter8In1Protocol.parseResponse(noMagicHeader)?.ph == 5.8)

    println("PASS: exact vendor poll bytes, all 8 sensor fields, scale factors, pH validation, 19-byte length, fragmented/consecutive/noisy-frame resynchronization")
    println("POLL_HEX=" + SoilMeter8In1Protocol.POLL_COMMAND.joinToString(" ") { "%02X".format(it.toInt() and 0xff) })
}
