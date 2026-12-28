package app.poolt.ir

import app.poolt.core.DeviceType
import app.poolt.core.RemoteCommand

/** Catalog-driven, not a manufacturer whitelist. An empty brand never blocks search. */
data class UniversalIrCandidate(val key: String, val label: String,
    val profile: IrProfile? = null, val entry: IrCatalogEntry? = null) {
    val brand: String get() = profile?.brand ?: entry?.brand.orEmpty()
    val scanKey: String get() = profile?.let(::family) ?: key
}

fun irDeviceType(raw: String): DeviceType {
    val s = raw.uppercase().replace('_',' ').replace('-',' ')
    return when {
        "AIR CONDITION" in s || s.trim() == "AC" || "HVAC" in s -> DeviceType.AIR_CONDITIONER
        "PURIFIER" in s -> DeviceType.AIR_PURIFIER
        "PROJECTOR" in s || "BEAMER" in s -> DeviceType.PROJECTOR
        "SOUNDBAR" in s -> DeviceType.SOUNDBAR
        "AUDIO" in s || "RECEIVER" in s || "AMPLIFIER" in s || "HI FI" in s || "SPEAKER" in s -> DeviceType.AUDIO
        "SET TOP" in s || "SAT" in s || "CABLE" in s || "DVB" in s || "STB" in s || "CONVERTER" in s -> DeviceType.SET_TOP_BOX
        "DVD" in s || "BLU" in s || "MEDIA PLAYER" in s -> DeviceType.MEDIA_PLAYER
        "TV" in s || "TELEVISION" in s || "PLASMA" in s || "LCD" in s || "OLED" in s || "MONITOR" in s -> DeviceType.TV
        "FAN" in s -> DeviceType.FAN
        "LIGHT" in s || "LED STRIP" in s -> DeviceType.LIGHTING
        "CAMERA" in s -> DeviceType.CAMERA
        "CONSOLE" in s -> DeviceType.GAME_CONSOLE
        else -> DeviceType.OTHER
    }
}

private fun canonicalBrand(text: String): String = when (text.trim().lowercase()) {
    "лджи", "элджи", "лг" -> "LG"
    "самсунг", "самс" -> "Samsung"
    "сони" -> "Sony"
    "филипс" -> "Philips"
    "панасоник" -> "Panasonic"
    "хаер", "хайер" -> "Haier"
    "ксиаоми", "сяоми" -> "Xiaomi"
    "мидеа", "мидея" -> "Midea"
    "гри", "гре" -> "Gree"
    "баллу" -> "Ballu"
    "дексп", "дэксп", "dexp" -> "DEXP"
    else -> text.trim()
}
private fun token(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
private fun family(p: IrProfile): String = p.climate?.test?.let { "ac:$it" }
    ?: p.rawCommands[RemoteCommand.POWER]?.let { "raw:${p.deviceType}:${it.frequency}:${it.timings.joinToString(",")}" }
    ?: "${p.deviceType}:${p.protocol}:${p.frequency}:${p.address}:${p.subAddress}:${p.commands[RemoteCommand.POWER]}"
private val usualAc = listOf("Midea","Gree","Ballu","Haier","Hisense","AUX","TCL","Daikin","Mitsubishi Electric","LG","Samsung","Panasonic","Royal Clima","Electrolux")
private val usualTv = listOf("LG","Samsung","Sony","Philips","Haier","TCL","Hisense","Xiaomi","Panasonic")

fun universalCandidates(profiles: List<IrProfile>, entries: List<IrCatalogEntry>, type: DeviceType?,
    brandInput: String, modelInput: String): List<UniversalIrCandidate> {
    val brand=canonicalBrand(brandInput); val model=token(modelInput)
    val local=profiles.filter { (type==null || it.deviceType==type) &&
        (brand.isBlank() || it.brand.equals(brand,true)) && RemoteCommand.POWER in it.commands }
        .sortedWith(compareByDescending<IrProfile>{model.isNotBlank()&&token(it.model).contains(model)}
            .thenByDescending { it.climate!=null }.thenByDescending{it.commands.size}.thenBy{it.id})
    // For unknown devices distribute first tries over brands, rather than trying
    // hundreds of variants from one vendor before the next manufacturer.
    val order=if(type==DeviceType.AIR_CONDITIONER) usualAc else usualTv
    val rank: (String)->Int = { n -> order.indexOfFirst{it.equals(n,true)}.let{if(it<0) order.size else it} }
    val grouped=local.groupBy{it.brand.lowercase()}.values.sortedWith(compareBy<List<IrProfile>>{rank(it.first().brand)}.thenBy{it.first().brand.lowercase()})
    val interleaved=if(brand.isNotBlank()) local else buildList {
        for(i in 0 until (grouped.maxOfOrNull{it.size}?:0)) grouped.forEach{g->g.getOrNull(i)?.let { add(it) }}
    }
    // Keep distinct full remotes for manual alternatives; omit identical scan signals only for cross-brand discovery.
    val primary=interleaved.distinctBy(::family)
    val firstIds=primary.map{it.id}.toSet()
    val chosen=if(brand.isBlank()) primary+interleaved.filter{it.id !in firstIds} else interleaved
    val bundled=chosen.map{UniversalIrCandidate("profile:"+it.id,it.model,profile=it)}
    val external=entries.asSequence().filter{(brand.isBlank()||it.brand.equals(brand,true)) &&
        (type==null||irDeviceType(it.deviceType)==type) && irDeviceType(it.deviceType)!=DeviceType.AIR_CONDITIONER}
        .sortedWith(compareByDescending<IrCatalogEntry>{model.isNotBlank()&&token(it.deviceType).contains(model)}.thenBy{rank(it.brand)}.thenBy{it.path})
        .distinctBy{it.path}.map{UniversalIrCandidate("irdb:"+it.path,it.deviceType+" · "+it.codeSet,entry=it)}.toList()
    return bundled+external
}

/** Brand/model are hints, not requirements. Keep real source identities and all
 * compatible alternatives when a brand is absent, rebranded or incomplete. */
fun discoveryCandidates(profiles: List<IrProfile>, entries: List<IrCatalogEntry>, type: DeviceType?,
    brandInput: String, modelInput: String): List<UniversalIrCandidate> {
    val brand = canonicalBrand(brandInput)
    val exact = if (brand.isBlank()) emptyList() else
        universalCandidates(profiles, entries, type, brand, modelInput)
    val rest = universalCandidates(profiles, entries, type, "", modelInput)
    // DEXP explicitly recommends NEC power-code search for certain televisions.
    // These are candidates, not a claim that an unrelated code set is DEXP.
    val ranked = if (brand.equals("DEXP", true) && type == DeviceType.TV)
        rest.sortedBy { c ->
            when (c.profile?.protocol) {
                IrProtocolType.NEC, IrProtocolType.NEC_EXT -> 0
                else -> 1
            }
        } else rest
    return (exact + ranked).distinctBy { it.key }
}

/** Search real catalog names, plus widely used rebranded devices supported by discovery. */
data class IrSearchHint(val brand: String, val model: String = "") {
    val label: String get() = listOf(brand, model).filter { it.isNotBlank() }.joinToString(" ")
}
fun irSearchHints(profiles: List<IrProfile>, entries: List<IrCatalogEntry>, type: DeviceType?): List<IrSearchHint> {
    val local = profiles.filter { type == null || it.deviceType == type }
    val remote = entries.filter { type == null || irDeviceType(it.deviceType) == type }
    val brands = (local.map { it.brand } + remote.map { it.brand } +
        if (type == null || type == DeviceType.TV) listOf("DEXP") else emptyList())
        .distinctBy { token(it) }.filter { it.isNotBlank() }.map { IrSearchHint(it) }
    val models = local.map { IrSearchHint(it.brand, it.model.removePrefix(it.brand + "_")) }
    return (brands + models).distinctBy { token(it.label) }.sortedWith(compareBy<IrSearchHint> { it.brand.lowercase() }.thenBy { it.model })
}
fun matchingIrHints(hints: List<IrSearchHint>, query: String): List<IrSearchHint> {
    val q = query.trim()
    if (q.isEmpty()) return emptyList()
    val normalized = token(canonicalBrand(q))
    return hints.filter { token(it.label).contains(normalized) || token(it.model).contains(normalized) }
        .sortedWith(compareBy<IrSearchHint> {
            when {
                token(it.label) == normalized -> 0
                token(it.label).startsWith(normalized) -> 1
                token(it.model).startsWith(normalized) -> 2
                else -> 3
            }
        }.thenBy { it.model.isNotBlank() }.thenBy { it.label.length }).take(5)
}
fun resolveIrHint(hints: List<IrSearchHint>, query: String): IrSearchHint {
    val q = query.trim()
    if (q.isBlank()) return IrSearchHint("")
    val canonical = canonicalBrand(q)
    hints.firstOrNull { token(it.label) == token(canonical) }?.let { return it }
    hints.firstOrNull { it.model.isNotBlank() && token(it.model) == token(q) }?.let { return it }
    hints.filter { it.model.isBlank() }.sortedByDescending { it.brand.length }
        .firstOrNull { q.startsWith(it.brand + " ", ignoreCase = true) }?.let {
            return IrSearchHint(it.brand, q.drop(it.brand.length).trim())
        }
    return IrSearchHint(canonicalBrand(q.substringBefore(' ')), q.substringAfter(' ', "").trim())
}
