package app.poolt.ir

import android.content.Context
import app.poolt.core.DeviceType
import app.poolt.core.RemoteCommand
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.zip.GZIPInputStream

class IrProfileRepository(private val context: Context) {
    companion object {
        const val DEFAULT_URL =
            "https://raw.githubusercontent.com/nkuchenov-hash/Poolt/main/ir/catalog.json"
        const val IRDB_INDEX =
            "https://cdn.jsdelivr.net/gh/probonopd/irdb@master/codes/index"
        const val IRDB_CODES =
            "https://cdn.jsdelivr.net/gh/probonopd/irdb@master/codes/"
        const val IRDB_RAW =
            "https://raw.githubusercontent.com/probonopd/irdb/master/codes/"
        private const val PREFS = "ir_catalog"
        private const val KEY_JSON = "json"
        private const val KEY_IRDB_INDEX = "irdb_index"
        private const val KEY_DOWNLOADED = "downloaded_profiles"
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val climate = ClimateCatalog(context)
    private val climateProfiles by lazy { runCatching { climate.profiles() }.getOrDefault(emptyList()) }

    fun climateFrames(profile: IrProfile): List<ClimateFrame> = climate.frames(profile)

    private val bundled by lazy {
        parse(context.assets.open("ir_catalog.json").bufferedReader().use { it.readText() })
    }
    private val community by lazy {
        // AAPT transparently expands .gz assets and removes the suffix.
        // Prefer the actual packaged JSON; retain support for unexpanded assets.
        runCatching { context.assets.open("community_ir_catalog.json")
            .bufferedReader().use { parse(it.readText()) } }
            .recoverCatching { GZIPInputStream(context.assets.open("community_ir_catalog.json.gz"))
                .bufferedReader().use { parse(it.readText()) } }.getOrDefault(emptyList())
    }

    fun cached(): List<IrProfile> {
        val base = prefs.getString(KEY_JSON, null)?.let { runCatching { parse(it) }.getOrDefault(emptyList()) }.orEmpty()
        val extra = prefs.getString(KEY_DOWNLOADED, null)?.let { saved ->
            runCatching { parse(saved) }.getOrDefault(emptyList())
        }.orEmpty()
        return (base + bundled + community + extra + climateProfiles).distinctBy { it.id }
    }

    fun refresh(url: String = DEFAULT_URL): Result<List<IrProfile>> = runCatching {
        val json = fetchText(url)
        val profiles = parse(json)
        prefs.edit().putString(KEY_JSON, json).apply()
        cached()
    }

    fun cachedIrdbIndex(): List<IrCatalogEntry> {
        val index = prefs.getString(KEY_IRDB_INDEX, null)
            ?: context.assets.open("ir_codes_index.txt")
                .bufferedReader().use { it.readText() }
        return parseIrdbIndex(index)
    }

    fun fetchIrdbIndex(): Result<List<IrCatalogEntry>> = runCatching {
        val text = runCatching { fetchText(IRDB_INDEX, 9000) }
            .getOrElse { fetchText(IRDB_RAW + "index", 9000) }
        prefs.edit().putString(KEY_IRDB_INDEX, text).apply()
        parseIrdbIndex(text)
    }

    fun fetchIrdbProfile(entry: IrCatalogEntry): Result<IrProfile> = runCatching {
        // Reuse already downloaded code sets without network calls.
        val cached = prefs.getString(KEY_DOWNLOADED, null)
            ?.let { runCatching { parse(it) }.getOrDefault(emptyList()) }
            ?.firstOrNull { it.id == "irdb:" + entry.path }
        if (cached != null) return@runCatching cached

        val encodedPath = entry.path.split("/").joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
        val csv = runCatching { fetchText(IRDB_CODES + encodedPath, 8000) }
            .getOrElse { fetchText(IRDB_RAW + encodedPath, 8000) }
        val profile = parseIrdbCsv(entry, csv)
        saveDownloadedProfile(profile)
        profile
    }

    private fun saveDownloadedProfile(profile: IrProfile) {
        val existing = prefs.getString(KEY_DOWNLOADED, null)
            ?.let { runCatching { parse(it) }.getOrDefault(emptyList()) }.orEmpty()
        val merged = (existing.filterNot { it.id == profile.id } + profile)
        val root = JSONObject()
        root.put("schema", 1)
        val profiles = org.json.JSONArray()
        for (item in merged) {
            val codes = JSONObject()
            item.commands.forEach { (cmd, num) -> codes.put(cmd.name, num) }
            profiles.put(
                JSONObject().put("id", item.id)
                    .put("brand", item.brand)
                    .put("model", item.model)
                    .put("deviceType", item.deviceType.name)
                    .put("frequency", item.frequency)
                    .put("protocol", item.protocol.name)
                    .put("address", item.address)
                    .put("subAddress", item.subAddress)
                    .put("commands", codes)
            )
        }
        root.put("profiles", profiles)
        prefs.edit().putString(KEY_DOWNLOADED, root.toString()).apply()
    }

    private fun fetchText(url: String, timeout: Int = 5000): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeout
            readTimeout = timeout
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Poolt-Android")
        }
        try {
            if (connection.responseCode !in 200..299) error("HTTP " + connection.responseCode)
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    fun parseIrdbIndex(text: String): List<IrCatalogEntry> =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.endsWith(".csv", true) }
            .mapNotNull { path ->
                val parts = path.split("/")
                if (parts.size < 3) return@mapNotNull null
                IrCatalogEntry(
                    path = path,
                    brand = parts.first(),
                    deviceType = parts.subList(1, parts.size - 1).joinToString(" / "),
                    codeSet = parts.last().removeSuffix(".csv")
                )
            }
            .distinctBy { it.path }
            .sortedWith(compareBy<IrCatalogEntry> { it.brand.lowercase() }.thenBy { it.deviceType.lowercase() })
            .toList()

    private fun parseIrdbCsv(entry: IrCatalogEntry, csv: String): IrProfile {
        val rows = csv.lineSequence().drop(1).map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (rows.isEmpty()) error("Пустой IR-код-сет")

        var protocol: IrProtocolType? = null
        var device = 0
        var subDevice = -1
        val commands = linkedMapOf<RemoteCommand, Int>()

        for (line in rows) {
            val p = line.split(",")
            if (p.size < 5) continue
            val command = mapFunction(p[0]) ?: continue
            val proto = mapProtocol(p[1]) ?: continue
            val dev = p[2].trim().toIntOrNull() ?: continue
            val sub = p[3].trim().toIntOrNull() ?: -1
            val function = p[4].trim().toIntOrNull() ?: continue

            if (protocol == null) {
                protocol = proto
                device = dev
                subDevice = sub
            }
            if (proto == protocol && dev == device && sub == subDevice) commands.putIfAbsent(command, function)
        }

        val resolved = protocol ?: error("Протокол этого код-сета пока не поддерживается")
        if (commands.isEmpty()) error("В код-сете нет совместимых кнопок")

        return IrProfile(
            id = "irdb:" + entry.path,
            brand = entry.brand,
            model = entry.deviceType + " · " + entry.codeSet,
            deviceType = irDeviceType(entry.deviceType),
            frequency = 38000,
            protocol = resolved,
            address = device,
            subAddress = subDevice,
            commands = commands
        )
    }

    private fun mapProtocol(name: String): IrProtocolType? = when (name.trim().uppercase()) {
        "NEC1", "NEC2", "NEC" -> IrProtocolType.NEC
        "NECX1", "NECX2" -> IrProtocolType.NEC_EXT
        "SAMSUNG20", "SAMSUNG32", "SAMSUNG" -> IrProtocolType.SAMSUNG32
        "SONY12" -> IrProtocolType.SONY12
        "SONY15" -> IrProtocolType.SONY15
        "SONY20" -> IrProtocolType.SONY20
        else -> null
    }

    private fun mapFunction(raw: String): RemoteCommand? {
        val n = raw.trim().uppercase()
            .replace("_", " ")
            .replace("-", " ")
            .replace(Regex("\\s+"), " ")
            .removePrefix("KEY ")
            .trim()
        return when (n) {
            "POWER", "POWER TOGGLE", "POWER ON", "POWER OFF", "ON/OFF", "ON OFF" -> RemoteCommand.POWER
            "INPUT", "INPUT SOURCE", "SOURCE", "TV/VIDEO" -> RemoteCommand.SOURCE
            "SETTINGS", "SETUP" -> RemoteCommand.SETTINGS
            "HOME", "SMART HUB" -> RemoteCommand.HOME
            "BACK", "RETURN", "EXIT" -> RemoteCommand.BACK
            "MENU", "TOOLS" -> RemoteCommand.MENU
            "GUIDE", "EPG" -> RemoteCommand.GUIDE
            "INFO", "DISPLAY" -> RemoteCommand.INFO
            "UP", "CURSOR UP", "ARROW UP" -> RemoteCommand.UP
            "DOWN", "CURSOR DOWN", "ARROW DOWN" -> RemoteCommand.DOWN
            "LEFT", "CURSOR LEFT", "ARROW LEFT" -> RemoteCommand.LEFT
            "RIGHT", "CURSOR RIGHT", "ARROW RIGHT" -> RemoteCommand.RIGHT
            "OK", "ENTER", "SELECT" -> RemoteCommand.OK
            "VOLUME +", "VOL +", "VOL+", "VOLUME UP", "VOLUMEUP" -> RemoteCommand.VOLUME_UP
            "VOLUME -", "VOL -", "VOL-", "VOLUME DOWN", "VOLUMEDOWN" -> RemoteCommand.VOLUME_DOWN
            "MUTE" -> RemoteCommand.MUTE
            "CHANNEL +", "CH +", "CH+", "CHANNEL UP", "CHANNELUP", "CH NEXT" -> RemoteCommand.CHANNEL_UP
            "CHANNEL -", "CH -", "CH-", "CHANNEL DOWN", "CHANNELDOWN", "CH PREV" -> RemoteCommand.CHANNEL_DOWN
            "PLAY", "PAUSE", "PLAY PAUSE" -> RemoteCommand.PLAY_PAUSE
            "REW", "REWIND" -> RemoteCommand.REWIND
            "FF", "FAST FORWARD", "FORWARD" -> RemoteCommand.FAST_FORWARD
            "0" -> RemoteCommand.NUMBER_0
            "1" -> RemoteCommand.NUMBER_1
            "2" -> RemoteCommand.NUMBER_2
            "3" -> RemoteCommand.NUMBER_3
            "4" -> RemoteCommand.NUMBER_4
            "5" -> RemoteCommand.NUMBER_5
            "6" -> RemoteCommand.NUMBER_6
            "7" -> RemoteCommand.NUMBER_7
            "8" -> RemoteCommand.NUMBER_8
            "9" -> RemoteCommand.NUMBER_9
            else -> null
        }
    }

    private fun mapDeviceType(raw: String): DeviceType {
        val s = raw.uppercase()
        return when {
            "TV" in s -> DeviceType.TV
            "PROJECTOR" in s -> DeviceType.PROJECTOR
            ("AIR" in s && "CONDITION" in s) || s.trim() == "AC" || "HVAC" in s -> DeviceType.AIR_CONDITIONER
            "FAN" in s -> DeviceType.FAN
            "SOUNDBAR" in s -> DeviceType.SOUNDBAR
            "RECEIVER" in s || "AMPLIFIER" in s || "AUDIO" in s -> DeviceType.AUDIO
            "DVD" in s || "BLU" in s -> DeviceType.MEDIA_PLAYER
            "SAT" in s || "CABLE" in s || "SET TOP" in s || "CONVERTER" in s -> DeviceType.SET_TOP_BOX
            else -> DeviceType.OTHER
        }
    }

    fun parse(json: String): List<IrProfile> {
        val root = JSONObject(json)
        val profiles = root.getJSONArray("profiles")
        return buildList {
            for (i in 0 until profiles.length()) {
                val item = profiles.getJSONObject(i)
                val commandsObj = item.getJSONObject("commands")
                val commands = buildMap {
                    val keys = commandsObj.keys()
                    while (keys.hasNext()) {
                        val name = keys.next()
                        val command = runCatching { RemoteCommand.valueOf(name) }.getOrNull() ?: continue
                        val raw = commandsObj.get(name)
                        val value = when (raw) {
                            is Number -> raw.toInt()
                            is String -> if (raw.startsWith("0x", true)) raw.substring(2).toInt(16) else raw.toInt()
                            else -> continue
                        }
                        put(command, value)
                    }
                }
                add(
                    IrProfile(
                        id = item.getString("id"),
                        brand = item.getString("brand"),
                        model = item.getString("model"),
                        deviceType = runCatching { DeviceType.valueOf(item.optString("deviceType", "TV")) }.getOrDefault(DeviceType.OTHER),
                        frequency = item.optInt("frequency", 38000),
                        protocol = IrProtocolType.valueOf(item.getString("protocol")),
                        address = parseInt(item.opt("address")),
                        subAddress = parseInt(item.opt("subAddress")),
                        commands = commands,
                        rawCommands = buildMap {
                            val raw = item.optJSONObject("rawCommands")
                            if (raw != null) {
                                for (key in raw.keys()) {
                                    val cmd = runCatching { RemoteCommand.valueOf(key) }.getOrNull() ?: continue
                                    val data = raw.getJSONObject(key)
                                    val frequency = data.getInt("frequency")
                                    val values = data.getJSONArray("timings")
                                    val timings = List(values.length()) { values.getInt(it) }
                                    require(frequency in 20000..60000 && timings.size in 4..1200 &&
                                        timings.all { it > 0 } && timings.sumOf { it.toLong() } <= 1900000)
                                    put(cmd, IrRawSignal(frequency, timings))
                                }
                            }
                        }
                    )
                )
            }
        }
    }

    private fun parseInt(value: Any?): Int = when (value) {
        is Number -> value.toInt()
        is String -> if (value.startsWith("0x", true)) value.substring(2).toInt(16) else value.toInt()
        else -> -1
    }
}
