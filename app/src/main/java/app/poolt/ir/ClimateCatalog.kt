package app.poolt.ir

import android.content.Context
import app.poolt.core.DeviceType
import app.poolt.core.RemoteCommand
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

/** SmartIR Broadlink capture metadata, not a fictional AC toggle command. */
data class ClimateDescriptor(val test: String, val testMode: String, val off: String,
    val archive: String, val entry: String)

data class ClimateFrame(val mode: String, val fan: String, val swing: String,
    val temperature: Double?, val packet: String)

/** Broadlink packet layout: https://github.com/mjg59/python-broadlink/blob/master/protocol.md.
 * Each pulse uses a 32.84 us tick. Reject unsupported RF/repeat/malformed packets.
 */
object BroadlinkIrPacket {
    fun decode(encoded: String): IntArray {
        val raw = Base64.getDecoder().decode(encoded)
        fun byte(i: Int) = raw[i].toInt() and 255
        require(raw.size >= 6 && byte(0) == 0x26 && byte(1) == 0) { "Неподдерживаемый ИК-пакет" }
        val length = byte(2) + (byte(3) shl 8)
        require(length >= 2 && length + 4 <= raw.size) { "Повреждённый ИК-пакет" }
        val end = 4 + length
        val out = ArrayList<Int>()
        var cursor = 4
        var total = 0L
        while (cursor < end) {
            var ticks = byte(cursor++)
            if (ticks == 0) {
                require(cursor + 2 <= end) { "Неполный ИК-импульс" }
                ticks = (byte(cursor++) shl 8) or byte(cursor++)
            }
            require(ticks > 0) { "Недопустимый ИК-импульс" }
            val us = (ticks * 32.84).roundToInt()
            total += us
            require(total <= 1_900_000) { "ИК-пакет слишком длинный" }
            out += us
        }
        require(out.size >= 4) { "Пустой ИК-пакет" }
        // A final mark may be followed by implicit silence rather than a byte.
        if (out.size % 2 != 0) out += 1000
        return out.toIntArray()
    }
}

class ClimateCatalog(private val context: Context) {
    fun profiles(): List<IrProfile> {
        val root = context.assets.open("climate_catalog.json").bufferedReader().use { JSONObject(it.readText()) }
        val json = root.getJSONArray("profiles")
        return List(json.length()) { i ->
            val p = json.getJSONObject(i)
            IrProfile(id=p.getString("id"), brand=p.getString("brand"), model=p.getString("model"),
                deviceType=DeviceType.AIR_CONDITIONER, frequency=38000, protocol=IrProtocolType.RAW,
                commands=mapOf(RemoteCommand.POWER to 0), climate=ClimateDescriptor(
                    p.getString("test"), p.getString("testMode"), p.getString("off"),
                    p.getString("archive"), p.getString("entry")))
        }
    }

    fun frames(profile: IrProfile): List<ClimateFrame> {
        val d = profile.climate ?: error("Это не климатический пульт")
        require(Regex("climate_frames_[0-9]+\\.zip").matches(d.archive))
        require(Regex("[0-9]+\\.json").matches(d.entry))
        val bytes = ZipInputStream(context.assets.open(d.archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: error("Климатический профиль отсутствует")
                if (entry.name == d.entry) return@use zip.readBytes()
                zip.closeEntry()
            }
            @Suppress("UNREACHABLE_CODE") ByteArray(0)
        }
        val a = JSONArray(bytes.toString(Charsets.UTF_8))
        return List(a.length()) { i ->
            val f = a.getJSONObject(i)
            ClimateFrame(f.getString("mode"),f.getString("fan"),f.getString("swing"),
                if(f.isNull("temperature")) null else f.getDouble("temperature"),f.getString("packet"))
        }.also { require(it.isNotEmpty()) { "Нет совместимых температурных команд" } }
    }
}
