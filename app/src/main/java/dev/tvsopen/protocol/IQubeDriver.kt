// TVS iQube protocol driver.
//
// Inbound frames are plain 20-byte SmartXonnect packets; outbound payloads
// (bytes 2..18) are XOR-masked with 0xEB by FrameCodec.IQube in the transport.
// Layouts follow the documented iQube wire format (0x10 odometer + buttons,
// 0x11 ignition + backup SoC, 0x13 primary SoC + range, 0x4A 12-hour clock
// heartbeat, 0x43 caller, 0x53 message card, 0x63 music card, 0x4E/0x4F nav).

package dev.tvsopen.protocol

import java.util.Calendar

internal object IQubeDriver : ProtocolDriver by GenericDriver(VehicleModel.IQUBE) {

    override val capabilities = Capabilities(
        findMyScooter = false,
        navigationHud = true,
        textMessages = true,
        musicKeys = false,
        callButtons = false,
        keepalive = true,
        fuelLowNibble = false,
    )

    override fun confidence() = mapOf(
        "GATT UUIDs" to Confidence.VERIFIED_FROM_APK,
        "outbound 0xEB mask" to Confidence.INHERITED_UNVERIFIED,
        "inbound 0x10 / 0x11 / 0x13 telemetry" to Confidence.INHERITED_UNVERIFIED,
        "outbound 0x4A heartbeat" to Confidence.INHERITED_UNVERIFIED,
        "caller / message / music cards" to Confidence.INHERITED_UNVERIFIED,
        "navigation 0x4E / 0x4F" to Confidence.NEEDS_CAPTURE,
    )

    override fun acceptsStartId(startId: Int): Boolean =
        startId == StartId.A5 || startId == StartId.B5

    private val framingOnly = GenericDriver(VehicleModel.IQUBE)

    override fun decode(raw: ByteArray): DecodedFrame? {
        val valid = raw.size == Wire.FRAME_SIZE &&
            (raw[Wire.END_INDEX].toInt() and Wire.BYTE_MASK) == Wire.END &&
            acceptsStartId(raw[0].toInt() and Wire.BYTE_MASK)
        if (!valid) return null

        val startId = raw[0].toInt() and Wire.BYTE_MASK
        return when (raw[1].toInt() and Wire.BYTE_MASK) {
            ID_TELEMETRY -> decodeIqubeTelemetry(startId, raw)
            ID_STATUS -> decodeIqubeStatus(startId, raw)
            ID_BATTERY -> decodeIqubeBattery(startId, raw)
            else -> framingOnly.decode(raw)
        }
    }

    override fun buildPing(state: DashState): ByteArray {
        val cal = Calendar.getInstance().apply { timeInMillis = state.timeMillis }
        return buildIqubeHeartbeat(
            hour24 = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
            second = cal.get(Calendar.SECOND),
        )
    }

    override fun buildNavControl(nav: NavStep): ByteArray =
        PacketBuilder.navigationControl(nav)

    override fun buildNavText(nav: NavStep): ByteArray =
        PacketBuilder.navigationText(nav.streetName)

    override fun buildNavEnd(): List<ByteArray> = listOf(
        PacketBuilder.navigationControl(NavStep(0, 0, 0, 0, "", rows = 1, active = false)),
        PacketBuilder.navigationText(""),
    )

    override fun buildTextRow(row: Int, text: String): ByteArray =
        PacketBuilder.textRow(if (row <= 0) OutboundId.SMS else OutboundId.TEXT_ROW2, text)

    override fun buildCallerInfo(number: String, name: String?, state: Int): ByteArray =
        PacketBuilder.callerInfo(number, name, state)

    override fun buildMusic(music: MusicInfo?): List<ByteArray> {
        val line = music?.let {
            listOfNotNull(
                it.title.trim().takeIf(String::isNotEmpty),
                it.artist.trim().takeIf(String::isNotEmpty),
            ).joinToString(" - ")
        }.orEmpty()
        return if (line.isEmpty()) emptyList() else listOf(PacketBuilder.textRow(OutboundId.TEXT_ROW2, line))
    }
}

private const val ID_TELEMETRY = 0x10
private const val ID_STATUS = 0x11
private const val ID_BATTERY = 0x13

private const val PAYLOAD_START = 2
private const val ODO_LENGTH = 4
private const val RANGE_OFFSET = 3
private const val RANGE_LENGTH = 2
private const val IGNITION_OFFSET = 5
private const val SOC_COPY_OFFSET = 6
private const val BUTTON_OFFSET = 12
private const val BUTTON_MASK = 0x7FL
private const val MAX_SOC = 100
private const val MAX_RANGE_TENTHS = 3000

private const val MAX_HOUR_24 = 23
private const val HOURS_PER_HALF_DAY = 12
private const val MAX_MINUTE_SECOND = 59

private const val HB_AM_HEADER = 0x30
private const val HB_PM_HEADER = 0x43
private const val HB_CONST_1 = 0x78
private const val HB_CONST_3 = 0x02
private const val HB_PM_FLAG = 0x01
private const val HB_PM_BYTE_10 = 0x10
private const val HB_PM_BYTE_11 = 0x04
private const val HB_AM_BYTE_11 = 0x05

private const val HB_OFF_HEADER = 2
private const val HB_OFF_CONST_1 = 3
private const val HB_OFF_CONST_2 = 4
private const val HB_OFF_CONST_3 = 5
private const val HB_OFF_HOUR = 6
private const val HB_OFF_MIN = 7
private const val HB_OFF_SEC = 8
private const val HB_OFF_AMPM = 9
private const val HB_OFF_TAIL_1 = 10
private const val HB_OFF_TAIL_2 = 11

private val ODO_SPEC = FieldSpec(Field.ODOMETER, PAYLOAD_START, length = ODO_LENGTH)
private val RANGE_SPEC = FieldSpec(Field.DISTANCE_TO_EMPTY, RANGE_OFFSET, length = RANGE_LENGTH)

private fun decodeIqubeTelemetry(startId: Int, raw: ByteArray): DecodedFrame {
    val odoTenths = ODO_SPEC.read(raw) ?: 0L
    val buttonCode = raw[BUTTON_OFFSET].toLong() and BUTTON_MASK
    return DecodedFrame(
        startId = startId,
        dataId = ID_TELEMETRY,
        fields = mapOf(
            0 to Field.START_BYTE,
            1 to Field.DATA_ID,
            PAYLOAD_START to Field.ODOMETER,
            BUTTON_OFFSET to Field.SWITCH_STATUS,
            Wire.END_INDEX to Field.END_BYTE,
        ),
        values = mapOf(
            0 to startId.toLong(),
            1 to ID_TELEMETRY.toLong(),
            PAYLOAD_START to odoTenths,
            BUTTON_OFFSET to buttonCode,
            Wire.END_INDEX to Wire.END.toLong(),
        ),
        raw = raw,
    )
}

private fun decodeIqubeStatus(startId: Int, raw: ByteArray): DecodedFrame {
    val fields = linkedMapOf(
        0 to Field.START_BYTE,
        1 to Field.DATA_ID,
    )
    val values = linkedMapOf(
        0 to startId.toLong(),
        1 to ID_STATUS.toLong(),
    )
    val ignition = raw[IGNITION_OFFSET].toInt() and Wire.BYTE_MASK
    if (ignition == 0 || ignition == 1) {
        fields[IGNITION_OFFSET] = Field.IGNITION_ON
        values[IGNITION_OFFSET] = ignition.toLong()
    }
    val socCopy = raw[SOC_COPY_OFFSET].toInt() and Wire.BYTE_MASK
    if (socCopy in 0..MAX_SOC) {
        fields[SOC_COPY_OFFSET] = Field.BATTERY_PERCENTAGE
        values[SOC_COPY_OFFSET] = socCopy.toLong()
    }
    fields[Wire.END_INDEX] = Field.END_BYTE
    values[Wire.END_INDEX] = Wire.END.toLong()
    return DecodedFrame(startId, ID_STATUS, fields, values, raw)
}

private fun decodeIqubeBattery(startId: Int, raw: ByteArray): DecodedFrame? {
    val soc = raw[PAYLOAD_START].toInt() and Wire.BYTE_MASK
    if (soc > MAX_SOC) return null

    val fields = linkedMapOf(
        0 to Field.START_BYTE,
        1 to Field.DATA_ID,
        PAYLOAD_START to Field.BATTERY_PERCENTAGE,
    )
    val values = linkedMapOf(
        0 to startId.toLong(),
        1 to ID_BATTERY.toLong(),
        PAYLOAD_START to soc.toLong(),
    )
    val rangeTenths = RANGE_SPEC.read(raw) ?: -1L
    if (rangeTenths in 0..MAX_RANGE_TENTHS) {
        fields[RANGE_OFFSET] = Field.DISTANCE_TO_EMPTY
        values[RANGE_OFFSET] = rangeTenths
    }
    fields[Wire.END_INDEX] = Field.END_BYTE
    values[Wire.END_INDEX] = Wire.END.toLong()
    return DecodedFrame(startId, ID_BATTERY, fields, values, raw)
}

/** Plain `0x5B 0x4A` clock heartbeat before FrameCodec.IQube applies the 0xEB mask. */
internal fun buildIqubeHeartbeat(hour24: Int, minute: Int, second: Int): ByteArray {
    val h24 = hour24.coerceIn(0, MAX_HOUR_24)
    val hour12 = (h24 % HOURS_PER_HALF_DAY).let { if (it == 0) HOURS_PER_HALF_DAY else it }
    val pm = h24 >= HOURS_PER_HALF_DAY
    val b = ByteArray(Wire.FRAME_SIZE)
    b[0] = StartId.B5.toByte()
    b[1] = OutboundId.MOBILE_DATA.toByte()
    b[HB_OFF_HEADER] = (if (pm) HB_PM_HEADER else HB_AM_HEADER).toByte()
    b[HB_OFF_CONST_1] = HB_CONST_1.toByte()
    b[HB_OFF_CONST_2] = 0
    b[HB_OFF_CONST_3] = HB_CONST_3.toByte()
    b[HB_OFF_HOUR] = hour12.toByte()
    b[HB_OFF_MIN] = minute.coerceIn(0, MAX_MINUTE_SECOND).toByte()
    b[HB_OFF_SEC] = second.coerceIn(0, MAX_MINUTE_SECOND).toByte()
    if (pm) {
        b[HB_OFF_AMPM] = HB_PM_FLAG.toByte()
        b[HB_OFF_TAIL_1] = HB_PM_BYTE_10.toByte()
        b[HB_OFF_TAIL_2] = HB_PM_BYTE_11.toByte()
    } else {
        b[HB_OFF_AMPM] = 0
        b[HB_OFF_TAIL_1] = 0
        b[HB_OFF_TAIL_2] = HB_AM_BYTE_11.toByte()
    }
    b[Wire.END_INDEX] = Wire.END.toByte()
    return b
}
