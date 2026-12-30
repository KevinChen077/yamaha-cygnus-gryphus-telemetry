package com.cygnus.telemetry

import java.util.UUID

/**
 * Strictly read-only BLE telemetry decoder for Yamaha Cygnus Gryphus 6.5 (Taiwan, SCCU).
 * Decodes incoming 0x6B (47-byte) and 0x6C (138-byte) notification frames only.
 */
object SccuProtocol {
    val NUS_SERVICE_UUID: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
    val NUS_TX_UUID: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    /**
     * 0x6B (47-byte) telemetry notification frame.
     * Includes verified telemetry fields and uncalibrated raw ECU bytes observed from live captures.
     */
    data class Telemetry6B(
        // Verified telemetry fields
        val rpm: Int,               // off[5..6] uint16_be
        val speedKmh: Int,          // off[7] uint8
        val batteryV: Float,        // off[11] * 18.75 / 256
        val throttlePct: Float,     // off[13] * 125.0 / 256
        val coolantTempC: Int,      // off[19] - 30
        val odoTenthsKm: Int,       // off[41..44] uint32_be (0.1 km)
        // Additional raw ECU fields (uncalibrated)
        val ecuLoadB8: Int,         // off[8]
        val ignAdvanceRaw: Int,     // off[9]
        val mapRaw: Int,            // off[10]
        val tpsAdcRaw: Int,         // off[12]
        val iscCorrB16: Int,        // off[16]
        val intakeAirTempC: Int,    // off[20] - 30
        val injPulseRaw: Int,       // off[21]
        val o2FeedbackRaw: Int,     // off[27]
        val o2FlowU16: Int,         // off[31..32] uint16_be
        val stftRaw: Int,           // off[34]
        val ltftRaw: Int,           // off[35]
        val raw: ByteArray,
    ) {
        val stftPct: Float get() = (stftRaw - 128) * 100f / 128f
        val ltftPct: Float get() = (ltftRaw - 128) * 100f / 128f
        val mapEstKpa: Float get() = mapRaw * 1.2f
    }

    /**
     * 0x6C (138-byte) telemetry notification frame.
     */
    data class Can6C(
        val cranking: Boolean,      // off[44] == 0x80 (starter motor active)
        val fuelRawU16: Int,        // off[64..65] uint16_be
        val fuelMlPerSec: Float,    // fuelRawU16 * 0.01 mL/s
        val raw: ByteArray,
    ) {
        val fuelLPerHour: Float get() = fuelMlPerSec * 3.6f
    }

    fun verifyChecksum(frame: ByteArray): Boolean {
        if (frame.size < 2) return false
        var sum = 0
        for (b in frame) sum += b.toInt() and 0xFF
        return (sum and 0xFF) == 0
    }

    fun parse6B(frame: ByteArray): Telemetry6B? {
        if (frame.size < 45 || frame[0] != 0x6B.toByte()) return null
        fun u8(i: Int) = frame[i].toInt() and 0xFF
        val rpm = (u8(5) shl 8) or u8(6)
        val speed = u8(7)
        val batteryV = u8(11) * 18.75f / 256.0f
        val throttlePct = u8(13) * 125.0f / 256.0f
        val tempC = u8(19) - 30
        val odoTenths = (u8(41) shl 24) or (u8(42) shl 16) or (u8(43) shl 8) or u8(44)
        return Telemetry6B(
            rpm = rpm,
            speedKmh = speed,
            batteryV = batteryV,
            throttlePct = throttlePct,
            coolantTempC = tempC,
            odoTenthsKm = odoTenths,
            ecuLoadB8 = u8(8),
            ignAdvanceRaw = u8(9),
            mapRaw = u8(10),
            tpsAdcRaw = u8(12),
            iscCorrB16 = u8(16),
            intakeAirTempC = u8(20) - 30,
            injPulseRaw = u8(21),
            o2FeedbackRaw = u8(27),
            o2FlowU16 = (u8(31) shl 8) or u8(32),
            stftRaw = u8(34),
            ltftRaw = u8(35),
            raw = frame,
        )
    }

    fun parse6C(frame: ByteArray): Can6C? {
        if (frame.size < 66 || frame[0] != 0x6C.toByte()) return null
        val cranking = (frame[44].toInt() and 0x80) != 0
        val rawU16 = ((frame[64].toInt() and 0xFF) shl 8) or (frame[65].toInt() and 0xFF)
        return Can6C(
            cranking = cranking,
            fuelRawU16 = rawU16,
            fuelMlPerSec = rawU16 * 0.01f,
            raw = frame,
        )
    }

    fun ByteArray.toHexString(): String = joinToString(" ") { "%02X".format(it) }
}
