import id.ac.uns.soilintellisense.SoilMeter8In1Protocol as P

private fun hex(bytes: ByteArray) = bytes.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

private fun response(function: Int, regs: IntArray): ByteArray {
    val frame = ByteArray(5 + regs.size * 2)
    frame[0] = 1
    frame[1] = function.toByte()
    frame[2] = (regs.size * 2).toByte()
    regs.forEachIndexed { index, value ->
        frame[3 + index * 2] = (value ushr 8).toByte()
        frame[4 + index * 2] = value.toByte()
    }
    val crc = P.crc16(frame, 0, frame.size - 2)
    frame[frame.lastIndex - 1] = (crc and 0xFF).toByte()
    frame[frame.lastIndex] = ((crc ushr 8) and 0xFF).toByte()
    return frame
}

fun main() {
    val fc04 = P.buildReadRequest(0x04, 0, 8)
    check(hex(fc04) == "01 04 00 00 00 08 F1 CC") { "Wrong primary query: ${hex(fc04)}" }
    val fc03 = P.buildReadRequest(0x03, 0, 8)
    check(hex(fc03) == "01 03 00 00 00 08 44 0C") { "Wrong fallback query: ${hex(fc03)}" }
    check(P.buildReadRequest(0x04, 4, 4).contentEquals(byteArrayOf(1,4,0,4,0,4,0xB0.toByte(),0x08.toByte())))

    val regs = intArrayOf(720, 291, 500, 58, 126, 45, 210, 9)
    val frame = response(0x04, regs)
    check(frame.size == 21)
    check(P.parseResponseFrame(frame, 0x04, 8)?.contentEquals(regs) == true)
    val sample = P.sampleFromRegisters(regs, listOf(frame)) ?: error("Could not map eight register values")
    check(sample.moisturePercent == 72.0)
    check(sample.temperatureC == 29.1)
    check(sample.ecMicroSiemensCm == 500.0)
    check(sample.ph == 5.8 && sample.phValid)
    check(sample.nitrogenAvailableMgKg == 126.0)
    check(sample.phosphorusMgKg == 45.0)
    check(sample.potassiumMgKg == 210.0)
    check(sample.fertilityValue == 9.0)

    // RX may be fragmented or preceded by noise. The complete valid RTU frame must still be found.
    val noisyStream = byteArrayOf(0x55, 0x7E) + frame
    check(P.findResponseFrame(noisyStream.copyOfRange(0, 9), 0x04, 8) == null)
    check(P.findResponseFrame(noisyStream, 0x04, 8)?.contentEquals(frame) == true)
    check(P.parseResponseFrame(frame.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 0x01).toByte() }, 0x04, 8) == null)
    check(P.parseResponseFrame(frame.copyOf(20), 0x04, 8) == null)
    check(P.parseResponseFrame(response(0x03, regs), 0x04, 8) == null)
    check(P.parseResponseFrame(response(0x04, regs.copyOf(7)), 0x04, 8) == null)

    // The split-register fallback produces the same ordered eight-value array.
    val first = response(0x04, regs.copyOfRange(0, 4))
    val second = response(0x04, regs.copyOfRange(4, 8))
    val merged = P.parseResponseFrame(first, 0x04, 4)!! + P.parseResponseFrame(second, 0x04, 4)!!
    check(merged.contentEquals(regs))

    val invalidPh = regs.copyOf().also { it[3] = 150 }
    check(P.sampleFromRegisters(invalidPh, listOf(response(0x04, invalidPh)))?.phValid == false)

    println("PASS: SIM_SAWIT Modbus RTU requests, CRC16, 21-byte FC04/FC03 responses, 8-register mapping, fragmented/noisy RX, split fallback and pH validation")
    println("FC04=" + hex(fc04))
    println("FC03=" + hex(fc03))
}
