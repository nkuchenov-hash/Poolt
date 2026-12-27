package app.poolt

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.poolt.core.*
import app.poolt.drivers.LgWebOsDriver
import app.poolt.drivers.RokuDriver
import app.poolt.drivers.SamsungDriver
import app.poolt.ir.IrProfile
import app.poolt.ir.IrCatalogEntry
import app.poolt.ir.IrProfileRepository
import app.poolt.ir.IrTransmitter
import app.poolt.ir.ClimateFrame
import app.poolt.network.SsdpDiscovery
import app.poolt.network.LanProbeDiscovery
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ControlMode { IR, WIFI }

data class DevicePreset(val brand: String, val model: String, val driverId: String, val type: DeviceType = DeviceType.TV)

data class MainUiState(
    val mode: ControlMode = ControlMode.IR,
    val irAvailable: Boolean = false,
    val irProfiles: List<IrProfile> = emptyList(),
    val selectedIrProfile: IrProfile? = null,
    val irVerified: Boolean = false,
    val irUserModels: Map<String, String> = emptyMap(),
    val irUserBrands: Map<String, String> = emptyMap(),
    val irChecks: Map<String, Map<RemoteCommand, Boolean>> = emptyMap(),
    val irCommandError: String = "",
    val irPickerPrefill: Boolean = false,
    val irCatalog: List<IrCatalogEntry> = emptyList(),
    val irQuery: String = "",
    val isLoadingIrCatalog: Boolean = false,
    val irTrialProfile: IrProfile? = null,
    val irPowerTestSent: Boolean = false,
    val isTestingIr: Boolean = false,
    val irTestMessage: String = "",
    val devices: List<Device> = emptyList(),
    val savedWifiDevices: List<Device> = emptyList(),
    val savedIrProfileIds: Set<String> = emptySet(),
    val selected: Device? = null,
    val presets: List<DevicePreset> = listOf(
        DevicePreset("Samsung", "Smart TV 2016+", "samsung.smarttv"),
        DevicePreset("LG", "webOS TV", "lg.webos"),
        DevicePreset("Roku", "Roku TV / Player", "roku.ecp", DeviceType.MEDIA_PLAYER)
    ),
    val isScanning: Boolean = false,
    val wifiScanMessage: String = "",
    val wifiSearchDetails: String = "",
    val hasScannedWifi: Boolean = false,
    val isPairing: Boolean = false,
    val pairingPinRequired: Boolean = false,
    val pairingPromptRequired: Boolean = false,
    val pointerChecking: Boolean = false,
    val pointerReady: Boolean = false,
    val pointerConfirmed: Boolean = false,
    val pointerStatus: String = "",
    val hapticEnabled: Boolean = true,
    val keyboardSession: Int = 0,
    val tvKeyboardFocused: Boolean = false,
    val keyboardSending: Boolean = false,
    val keyboardMessage: String = "",
    val showDevicePicker: Boolean = false,
    val manualIp: String = "",
    val connectionMessage: String = "",
    val lastCommand: RemoteCommand? = null
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val irTransmitter = IrTransmitter(app)
    private val irRepository = IrProfileRepository(app)

    private val lgDriver = LgWebOsDriver(app)
    private val samsungDriver = SamsungDriver(app)
    private val registry = DriverRegistry(listOf(
        RokuDriver(),
        samsungDriver,
        lgDriver
    ))
    private var lastPointerMoveAt = 0L


    private val initialProfiles = runCatching { irRepository.cached() }.getOrDefault(emptyList())
    private val selectionPrefs =
        app.getSharedPreferences("poolt_selection", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        MainUiState(
            hapticEnabled = selectionPrefs.getBoolean("haptic_enabled", true),
            savedWifiDevices = readSavedWifiDevices(),
            savedIrProfileIds = selectionPrefs.getStringSet("saved_ir_profiles", emptySet())?.toSet() ?: emptySet(),
            irAvailable = irTransmitter.hasEmitter,
            irProfiles = initialProfiles,
            irUserBrands = selectionPrefs.all.filterKeys { it.startsWith("ir_brand:") }
                .mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix("ir_brand:") to it } }.toMap(),
            irUserModels = selectionPrefs.all.filterKeys { it.startsWith("ir_model:") }
                .mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix("ir_model:") to it } }.toMap(),
            irChecks = selectionPrefs.all.filterKeys { it.startsWith("ir_checks:") }
                .mapNotNull { (k, v) -> (v as? Set<*>)?.let { values ->
                    k.removePrefix("ir_checks:") to values.mapNotNull { raw ->
                        val parts = (raw as? String)?.split("=") ?: return@mapNotNull null
                        val cmd = runCatching { RemoteCommand.valueOf(parts[0]) }.getOrNull()
                        if (cmd != null && parts.size == 2) cmd to (parts[1] == "true") else null
                    }.toMap()
                } }.toMap(),
            selectedIrProfile = null,
            mode = if (selectionPrefs.getString("mode", "IR") == "WIFI") ControlMode.WIFI else ControlMode.IR,
            irCatalog = runCatching { irRepository.cachedIrdbIndex() }.getOrDefault(emptyList()),
            connectionMessage = if (irTransmitter.hasEmitter) "ИК-порт готов" else "На телефоне не найден ИК-передатчик"
        )
    )
    val state: StateFlow<MainUiState> = _state.asStateFlow()

    init {
        refreshIrCatalog()
        val last = selectionPrefs.getString("selected_ir", null)
        if (last != null) {
            initialProfiles.firstOrNull { it.id == last }?.let {
                _state.value = _state.value.copy(
                    selectedIrProfile = it,
                    irVerified = selectionPrefs.getString("verified_ir", "") == it.id
                )
            }
        }
        val ip = selectionPrefs.getString("wifi_ip", null)
        val driverId = selectionPrefs.getString("wifi_driver", null)
        if (ip != null && driverId != null) {
            val brand = when (driverId) {
                "lg.webos" -> "LG"
                "samsung.smarttv" -> "Samsung"
                "roku.ecp" -> "Roku"
                else -> "TV"
            }
            _state.value = _state.value.copy(
                selected = _state.value.savedWifiDevices.firstOrNull { it.address == ip && it.driverId == driverId }
                    ?: Device("$driverId@$ip", "$brand Smart TV",
                        type = DeviceType.TV, driverId = driverId, brand = brand,
                        model = "Сохранённое устройство", address = ip, isOnline = false)
            )
        }
        if (_state.value.mode == ControlMode.WIFI && _state.value.selected != null) pairSelected()
    }

    private fun readSavedWifiDevices(): List<Device> = runCatching {
        val array = JSONArray(selectionPrefs.getString("paired_wifi_devices", "[]"))
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val address = item.optString("address").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val driver = item.optString("driver").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Device(
                id = item.optString("id").ifBlank { "$driver@$address" },
                name = item.optString("name").ifBlank { "TV · $address" },
                type = runCatching { DeviceType.valueOf(item.optString("type", "TV")) }.getOrDefault(DeviceType.TV),
                driverId = driver, brand = item.optString("brand").takeIf { it.isNotBlank() },
                model = item.optString("model").takeIf { it.isNotBlank() }, address = address,
                isOnline = false
            )
        }
    }.getOrDefault(emptyList())

    private fun persistSavedWifiDevices(devices: List<Device>) {
        val array = JSONArray()
        devices.forEach { device ->
            array.put(JSONObject().put("id", device.id).put("name", device.name)
                .put("type", device.type.name).put("driver", device.driverId)
                .put("brand", device.brand ?: "").put("model", device.model ?: "")
                .put("address", device.address ?: ""))
        }
        selectionPrefs.edit().putString("paired_wifi_devices", array.toString()).apply()
    }

    fun forgetSavedDevice(device: Device) {
        val saved = _state.value.savedWifiDevices.filterNot {
            it.driverId == device.driverId && it.address == device.address
        }
        persistSavedWifiDevices(saved)
        val current = _state.value.selected
        _state.value = _state.value.copy(
            savedWifiDevices = saved,
            selected = if (current?.driverId == device.driverId && current?.address == device.address) null else current
        )
        if (_state.value.selected == null) {
            selectionPrefs.edit().remove("wifi_ip").remove("wifi_driver").apply()
        }
    }

    fun selectSavedIrProfile(profile: IrProfile) {
        if (profile.id !in _state.value.savedIrProfileIds) return
        selectionPrefs.edit().putString("selected_ir", profile.id)
            .putString("verified_ir", profile.id).putString("mode", "IR").apply()
        _state.value = _state.value.copy(mode = ControlMode.IR, selectedIrProfile = profile,
            irVerified = true, showDevicePicker = false,
            connectionMessage = "Сохранённый ИК-пульт · ${profile.brand}")
    }

    fun setHapticEnabled(enabled: Boolean) {
        selectionPrefs.edit().putBoolean("haptic_enabled", enabled).apply()
        _state.value = _state.value.copy(hapticEnabled = enabled)
    }

    fun setMode(mode: ControlMode) {
        selectionPrefs.edit().putString("mode", mode.name).apply()
        _state.value = _state.value.copy(
            mode = mode,
            connectionMessage = when (mode) {
                ControlMode.IR -> if (_state.value.irAvailable) "ИК-порт готов" else "ИК-передатчик недоступен"
                ControlMode.WIFI -> if (_state.value.devices.isEmpty()) "Wi‑Fi: устройства не найдены" else "Wi‑Fi: найдено " + _state.value.devices.size
            }
        )
    }

    fun selectIrProfile(profile: IrProfile) {
        selectionPrefs.edit().putString("selected_ir", profile.id)
            .remove("verified_ir").putString("mode", "IR").apply()
        _state.value = _state.value.copy(
            mode = ControlMode.IR,
            selectedIrProfile = profile,
            irVerified = false,
            showDevicePicker = false,
            connectionMessage = if (_state.value.irAvailable) "ИК-профиль выбран" else "На телефоне нет ИК-порта"
        )
    }

    fun refreshIrCatalog() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { irRepository.refresh() }
            if (result.isSuccess) {
                val profiles = result.getOrThrow()
                val currentId = _state.value.selectedIrProfile?.id ?: selectionPrefs.getString("selected_ir", null)
                _state.value = _state.value.copy(
                    irProfiles = profiles,
                    selectedIrProfile = profiles.firstOrNull { it.id == currentId } ?: _state.value.selectedIrProfile,
                    irVerified = currentId != null && selectionPrefs.getString("verified_ir", "") == currentId
                )
            }
        }
    }

    fun scan() {
        if (_state.value.isScanning) return
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _state.value = _state.value.copy(
                isScanning = true,
                hasScannedWifi = false,
                devices = emptyList(),
                wifiScanMessage = "Ищем телевизоры LG и другие Smart TV…",
                wifiSearchDetails = ""
            )

            val wifi = LanProbeDiscovery.wifiLan(ctx)
            val found = linkedMapOf<Pair<String, String?>, Device>()
            var ssdpCount = 0
            var directCount = 0
            var ssdpFailure: String? = null
            var directFailure: String? = null

            fun accept(devices: List<Device>) {
                synchronized(found) {
                    for (device in devices) {
                        found[device.driverId to device.address] = device
                    }
                    val current = found.values
                        .sortedWith(compareBy<Device> { it.brand != "LG" }.thenBy { it.name })
                    _state.value = _state.value.copy(
                        devices = current,
                        wifiScanMessage = if (current.isNotEmpty()) {
                            "Найдено ${current.size}. Можно выбрать телевизор."
                        } else "Ищем телевизоры в сети…"
                    )
                }
            }

            // Run the original working, unbound SSDP scan independently from
            // TCP probing. A VPN or inaccessible Wi-Fi link must never prevent
            // the SSDP results from being displayed.
            kotlinx.coroutines.supervisorScope {
                val ssdp = async(Dispatchers.IO) {
                    val result = runCatching { SsdpDiscovery.discover(ctx, 5300) }
                    val devices = result.getOrDefault(emptyList())
                    ssdpCount = devices.size
                    ssdpFailure = result.exceptionOrNull()?.javaClass?.simpleName
                    accept(devices)
                }
                val direct = async(Dispatchers.IO) {
                    val result = runCatching {
                        kotlinx.coroutines.withTimeout(16000L) {
                            LanProbeDiscovery.discover(ctx) { device ->
                                // Preserve individual hits even if the sweep
                                // times out or another probe fails.
                                accept(listOf(device))
                            }
                        }
                    }
                    directCount = result.getOrDefault(emptyList()).size
                    directFailure = result.exceptionOrNull()?.javaClass?.simpleName
                    accept(result.getOrDefault(emptyList()))
                }
                ssdp.await()
                direct.await()
            }

            val all = synchronized(found) { found.values.toList() }
            val diagnostic = buildString {
                append("Поиск Wi-Fi: SSDP=")
                append(ssdpCount)
                append(", прямое подключение=")
                append(directCount)
                append(", итого=")
                append(all.size)
                append(". ")
                append(if (wifi != null) "Интерфейс: ${wifi.ip.hostAddress}/${wifi.prefix}."
                    else "Android не предоставил адрес Wi-Fi.")
                ssdpFailure?.let { append(" SSDP: $it.") }
                directFailure?.let { append(" Сканирование портов: $it.") }
            }
            val message = if (all.isNotEmpty()) {
                "Найдено ${all.size}. Выберите телевизор."
            } else {
                "Телевизор не обнаружен. Проверьте Wi-Fi или откройте диагностику ниже."
            }
            _state.value = _state.value.copy(
                devices = all,
                isScanning = false,
                hasScannedWifi = true,
                wifiScanMessage = message,
                wifiSearchDetails = diagnostic,
                connectionMessage = message
            )
        }
    }

    fun openPicker() {
        _state.value = _state.value.copy(showDevicePicker = true, irPickerPrefill = false)
        if (_state.value.irCatalog.isEmpty()) loadWorldwideIrCatalog()
    }

    fun openIrReconfigure() {
        clearIrTrial()
        _state.value = _state.value.copy(showDevicePicker = true, irPickerPrefill = true)
    }

    fun setIrUserModel(profileId: String, model: String) {
        val value = model.trim()
        selectionPrefs.edit().putString("ir_model:" + profileId, value).apply()
        _state.value = _state.value.copy(irUserModels = _state.value.irUserModels + (profileId to value))
    }

    fun recordIrCheck(profileId: String, command: RemoteCommand, works: Boolean) {
        val checks = _state.value.irChecks[profileId].orEmpty() + (command to works)
        selectionPrefs.edit().putStringSet("ir_checks:" + profileId,
            checks.map { (cmd, ok) -> cmd.name + "=" + ok }.toSet()).apply()
        _state.value = _state.value.copy(irChecks = _state.value.irChecks + (profileId to checks))
    }

    fun forgetIrProfile(profile: IrProfile) {
        val remaining = _state.value.savedIrProfileIds - profile.id
        val editor = selectionPrefs.edit().putStringSet("saved_ir_profiles", remaining)
        val active = _state.value.selectedIrProfile?.id == profile.id
        if (active) editor.remove("selected_ir").remove("verified_ir")
        editor.apply()
        _state.value = _state.value.copy(savedIrProfileIds = remaining,
            selectedIrProfile = if (active) null else _state.value.selectedIrProfile,
            irVerified = if (active) false else _state.value.irVerified, irCommandError = "")
    }

    fun setIrQuery(value: String) {
        _state.value = _state.value.copy(irQuery = value)
    }

    fun loadWorldwideIrCatalog() {
        if (_state.value.isLoadingIrCatalog) return
        viewModelScope.launch {
            _state.value = _state.value.copy(isLoadingIrCatalog = true)
            val (profiles, result) = withContext(Dispatchers.IO) {
                val profiles = irRepository.refresh()
                profiles to irRepository.fetchIrdbIndex()
            }
            val updated = profiles.getOrElse { _state.value.irProfiles }
            _state.value = _state.value.copy(
                isLoadingIrCatalog = false,
                irProfiles = updated,
                irCatalog = result.getOrElse { _state.value.irCatalog },
                connectionMessage = if (profiles.isSuccess || result.isSuccess)
                    "ИК-каталог обновлён: " + updated.size + " локальных профилей"
                else "Не удалось обновить каталог. Сохранённые профили доступны."
            )
        }
    }

    fun selectWorldwideIrEntry(entry: IrCatalogEntry) {
        viewModelScope.launch {
            _state.value = _state.value.copy(connectionMessage = "Загрузка ИК-кода " + entry.brand + "…")
            val result = withContext(Dispatchers.IO) { irRepository.fetchIrdbProfile(entry) }
            if (result.isSuccess) {
                val profile = result.getOrThrow()
                val merged = (_state.value.irProfiles.filterNot { it.id == profile.id } + profile)
                _state.value = _state.value.copy(
                    mode = ControlMode.IR,
                    irProfiles = merged,
                    selectedIrProfile = profile,
                    showDevicePicker = false,
                    connectionMessage = "ИК-профиль загружен · " + profile.brand
                )
            } else {
                _state.value = _state.value.copy(
                    connectionMessage = result.exceptionOrNull()?.message ?: "Этот ИК-профиль пока не поддерживается"
                )
            }
        }
    }

    private var irTrialGeneration = 0L

    fun clearIrTrial() {
        irTrialGeneration += 1
        _state.value = _state.value.copy(
            irTrialProfile = null, irPowerTestSent = false,
            irTestMessage = "", isTestingIr = false
        )
    }

    // Power must be tested first: a switched-off TV cannot respond to volume keys.
    fun testIrProfile(profile: IrProfile) {
        _state.value = _state.value.copy(
            irTrialProfile = profile,
            irPowerTestSent = false,
            irTestMessage = if (profile.commands.containsKey(RemoteCommand.POWER))
                "Наведите телефон на устройство и проверьте питание."
            else "В этом профиле нет кнопки питания. Попробуйте другой код.",
            isTestingIr = false
        )
    }

    fun testIrEntry(entry: IrCatalogEntry, sendPowerAfterLoad: Boolean = false) {
        if (_state.value.isTestingIr) return
        val generation = ++irTrialGeneration
        viewModelScope.launch {
            _state.value = _state.value.copy(
                irTrialProfile = null, irPowerTestSent = false, isTestingIr = true,
                irTestMessage = "Загружаем код-набор…"
            )
            val result = withContext(Dispatchers.IO) { irRepository.fetchIrdbProfile(entry) }
            if (generation != irTrialGeneration) return@launch
            if (result.isFailure) {
                _state.value = _state.value.copy(
                    isTestingIr = false,
                    irTestMessage = "Код не поддерживается: " +
                        (result.exceptionOrNull()?.message ?: "ошибка")
                )
                return@launch
            }
            val profile = result.getOrThrow()
            testIrProfile(profile)
            if (sendPowerAfterLoad) sendIrTestCommand(RemoteCommand.POWER)
        }
    }

    fun sendIrTestCommand(command: RemoteCommand) {
        val profile = _state.value.irTrialProfile ?: return
        val result = withContextSafeIrSend(profile, command)
        _state.value = _state.value.copy(
            irPowerTestSent = if (command == RemoteCommand.POWER) result.isSuccess
                else _state.value.irPowerTestSent,
            irTestMessage = if (result.isSuccess)
                "Команда отправлена. Если устройство отреагировало, подтвердите это ниже."
            else "Не удалось отправить: " + (result.exceptionOrNull()?.message ?: "нет кода")
        )
    }

    suspend fun climateFrames(profile: IrProfile): Result<List<ClimateFrame>> =
        withContext(Dispatchers.IO) { runCatching { irRepository.climateFrames(profile) } }

    fun sendClimate(profile: IrProfile, packet: String, trial: Boolean = false) {
        val active = if (trial) _state.value.irTrialProfile else _state.value.selectedIrProfile
        if (active == null || active.id != profile.id || active.climate == null) return
        val result = irTransmitter.sendClimate(profile, packet)
        val message = if (result.isSuccess) "Команда отправлена" else result.exceptionOrNull()?.message ?: "Ошибка ИК"
        _state.value = if (trial) _state.value.copy(irTestMessage = message)
            else _state.value.copy(irCommandError = if (result.isSuccess) "" else message)
    }

    private fun withContextSafeIrSend(profile: IrProfile, command: RemoteCommand): Result<Unit> =
        irTransmitter.send(profile, command)

    fun confirmIrTrial(model: String = "", brand: String = "") {
        val profile = _state.value.irTrialProfile ?: return
        if (!_state.value.irPowerTestSent) return
        if (model.isNotBlank()) setIrUserModel(profile.id, model)
        if (brand.isNotBlank()) {
            val label = brand.trim().take(80)
            selectionPrefs.edit().putString("ir_brand:" + profile.id, label).apply()
            _state.value = _state.value.copy(irUserBrands = _state.value.irUserBrands + (profile.id to label))
        }
        recordIrCheck(profile.id, RemoteCommand.POWER, true)
        selectionPrefs.edit().putString("selected_ir", profile.id)
            .putString("verified_ir", profile.id).putString("mode", "IR").apply()
        val merged = _state.value.irProfiles.filterNot { it.id == profile.id } + profile
        val savedIds = _state.value.savedIrProfileIds + profile.id
        selectionPrefs.edit().putStringSet("saved_ir_profiles", savedIds).apply()
        _state.value = _state.value.copy(
            savedIrProfileIds = savedIds,
            irProfiles = merged, selectedIrProfile = profile, irVerified = true,
            irTrialProfile = null, irTestMessage = "", mode = ControlMode.IR,
            showDevicePicker = false, connectionMessage = "ИК-профиль выбран · " + profile.brand
        )
    }

    fun closePicker() { clearIrTrial(); _state.value = _state.value.copy(showDevicePicker = false) }
    fun setManualIp(value: String) { _state.value = _state.value.copy(manualIp = value.filter { it.isDigit() || it == '.' }) }

    fun selectDevice(device: Device) {
        lgDriver.stopKeyboardMonitor()
        samsungDriver.stopKeyboardMonitor()
        selectionPrefs.edit().putString("wifi_ip", device.address)
            .putString("wifi_driver", device.driverId).putString("mode", "WIFI").apply()
        _state.value = _state.value.copy(
            mode = ControlMode.WIFI,
            selected = device,
            pointerReady = false,
            pointerConfirmed = false,
            pointerStatus = "",
            tvKeyboardFocused = false,
            keyboardMessage = "",
            showDevicePicker = true
        )
        pairSelected()
    }

    fun addManual(preset: DevicePreset) {
        val ip = _state.value.manualIp.trim()
        if (ip.isBlank()) {
            _state.value = _state.value.copy(connectionMessage = "Введите IP устройства")
            return
        }
        val device = Device(
            id = "manual-" + preset.driverId + "@" + ip,
            name = preset.brand + " · " + ip,
            type = preset.type,
            driverId = preset.driverId,
            brand = preset.brand,
            model = preset.model,
            address = ip,
            isOnline = false
        )
        selectDevice(device)
    }

    private var pairingJob: kotlinx.coroutines.Job? = null
    fun pairSelected() = startPairing(true)
    fun pairWithTvPrompt() = startPairing(false)
    fun cancelPairing() {
        pairingJob?.cancel()
        pairingJob = null
        _state.value = _state.value.copy(isPairing = false, pairingPinRequired = false, pairingPromptRequired = false)
    }
    fun submitPairingPin(pin: String) {
        if (pin.isNotBlank() && lgDriver.submitPairingPin(pin)) {
            _state.value = _state.value.copy(pairingPinRequired = false, connectionMessage = "Проверка PIN…")
        }
    }
    fun sendPairingIr(command: RemoteCommand) {
        val s = _state.value
        val profile = s.selectedIrProfile ?: return
        if (!s.irAvailable || !profile.brand.equals(s.selected?.brand ?: "", true)) return
        val result = irTransmitter.send(profile, command)
        if (result.isFailure) _state.value = _state.value.copy(connectionMessage = result.exceptionOrNull()?.message ?: "Ошибка ИК")
    }

    private fun startPairing(preferPin: Boolean) {
        val device = _state.value.selected ?: return
        val driver = registry.driverFor(device) ?: return
        pairingJob?.cancel()
        pairingJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                isPairing = true, pairingPinRequired = false, pairingPromptRequired = false, pointerChecking = false,
                pointerReady = false, pointerConfirmed = false,
                pointerStatus = "", connectionMessage = "Подключение к " + device.name + "…"
            )
            val result = kotlinx.coroutines.withTimeoutOrNull(90000L) {
                if (device.driverId == "lg.webos") lgDriver.pairWithChoice(device, preferPin,
                    onPinRequired = { viewModelScope.launch {
                        if (_state.value.selected?.id == device.id && _state.value.isPairing)
                            _state.value = _state.value.copy(pairingPinRequired = true, pairingPromptRequired = false)
                    } },
                    onPromptRequired = { viewModelScope.launch {
                        if (_state.value.selected?.id == device.id && _state.value.isPairing)
                            _state.value = _state.value.copy(pairingPinRequired = false, pairingPromptRequired = true)
                    } })
                else driver.pair(device)
            } ?: Result.failure(IllegalStateException(
                "Телевизор не ответил на запрос подключения. Проверьте сеть и разрешение управления на ТВ."
            ))
            if (_state.value.selected?.id != device.id) return@launch
            _state.value = _state.value.copy(
                isPairing = false, pairingPinRequired = false, pairingPromptRequired = false,
                selected = device.copy(isOnline = result.isSuccess),
                savedWifiDevices = if (result.isSuccess) {
                    val updated = (_state.value.savedWifiDevices.filterNot {
                        it.driverId == device.driverId && it.address == device.address
                    } + device.copy(isOnline = true))
                    persistSavedWifiDevices(updated)
                    updated
                } else _state.value.savedWifiDevices,
                showDevicePicker = !result.isSuccess,
                wifiScanMessage = if (result.isSuccess)
                    "Подключено к ${device.name}"
                else "Не удалось подключиться к ${device.name}: " +
                    (result.exceptionOrNull()?.localizedMessage ?: "нет ответа от телевизора"),
                connectionMessage = if (result.isSuccess) "Wi-Fi подключено"
                    else (result.exceptionOrNull()?.message ?: "Ошибка подключения")
            )
            if (result.isSuccess) {
                if (device.driverId == "lg.webos") {
                    lgDriver.watchKeyboard(device) { focus ->
                        updateTvKeyboardFocus(device, focus)
                    }
                    checkLgPointer()
                } else if (device.driverId == "samsung.smarttv") {
                    samsungDriver.watchKeyboard(device) { focus ->
                        updateTvKeyboardFocus(device, focus)
                    }
                }
            }
        }
    }

    private fun updateTvKeyboardFocus(device: Device, focused: Boolean) {
        val current = _state.value
        if (current.mode != ControlMode.WIFI || current.selected?.driverId != device.driverId ||
            current.selected?.address != device.address) return
        _state.value = current.copy(
            tvKeyboardFocused = focused,
            keyboardSession = if (focused && !current.tvKeyboardFocused)
                current.keyboardSession + 1 else current.keyboardSession
        )
    }

    fun sendTvText(text: String) {
        if (text.isBlank()) {
            _state.value = _state.value.copy(keyboardMessage = "Введите текст")
            return
        }
        if (text.length > 1000) {
            _state.value = _state.value.copy(keyboardMessage = "Не более 1000 символов")
            return
        }
        val device = _state.value.selected
        if (_state.value.mode != ControlMode.WIFI || device == null || !device.isOnline) {
            _state.value = _state.value.copy(keyboardMessage = "Подключите Smart TV по Wi-Fi для отправки текста")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(keyboardSending = true, keyboardMessage = "")
            val result = when (device.driverId) {
                "lg.webos" -> lgDriver.insertText(device, text)
                "samsung.smarttv" -> samsungDriver.insertText(device, text)
                else -> Result.failure(IllegalArgumentException("Текстовый ввод для этой модели не поддерживается"))
            }
            _state.value = _state.value.copy(
                keyboardSending = false,
                keyboardMessage = if (result.isSuccess) "Текст передан телевизору"
                    else "Не удалось ввести текст: " + (result.exceptionOrNull()?.localizedMessage ?: "ошибка")
            )
        }
    }

    fun tvKeyboardAction(action: String) {
        val device = _state.value.selected ?: return
        if (_state.value.mode != ControlMode.WIFI || !device.isOnline) return
        viewModelScope.launch {
            val result = when (device.driverId) {
                "lg.webos" -> if (action == "enter") lgDriver.submitText(device) else lgDriver.deleteText(device)
                "samsung.smarttv" -> if (action == "enter") samsungDriver.submitText(device) else samsungDriver.deleteText(device)
                else -> Result.failure(IllegalArgumentException("Не поддерживается"))
            }
            if (result.isFailure) _state.value = _state.value.copy(
                keyboardMessage = result.exceptionOrNull()?.localizedMessage ?: "Ошибка ввода"
            )
        }
    }

    override fun onCleared() {
        lgDriver.stopKeyboardMonitor()
        samsungDriver.stopKeyboardMonitor()
        super.onCleared()
    }

    fun checkLgPointer() {
        val device = _state.value.selected ?: return
        if (device.driverId != "lg.webos" || !device.isOnline) return
        if (_state.value.pointerChecking) return
        viewModelScope.launch {
            _state.value = _state.value.copy(
                pointerChecking = true, pointerReady = false, pointerConfirmed = false,
                pointerStatus = "Проверяем поддержку курсора webOS…"
            )
            val result = runCatching {
                kotlinx.coroutines.withTimeout(10000L) { lgDriver.probePointer(device) }
            }.getOrElse { Result.failure(it) }
            if (_state.value.selected?.id != device.id) return@launch
            val previousConfirmation = selectionPrefs.getString("confirmed_pointer_ip", null) == device.address
            _state.value = _state.value.copy(
                pointerChecking = false,
                pointerReady = result.isSuccess,
                pointerConfirmed = result.isSuccess && previousConfirmation,
                pointerStatus = if (result.isSuccess) "Управление курсором доступно. Проверьте движение на ТВ."
                    else "Управление курсором недоступно: " +
                        (result.exceptionOrNull()?.localizedMessage ?: "LG не разрешил подключение")
            )
        }
    }

    fun confirmLgPointerWorks() {
        val device = _state.value.selected ?: return
        if (device.driverId != "lg.webos" || !_state.value.pointerReady || !device.isOnline) return
        selectionPrefs.edit().putString("confirmed_pointer_ip", device.address).apply()
        _state.value = _state.value.copy(
            pointerConfirmed = true, pointerStatus = "Управление курсором проверено на телевизоре"
        )
    }

    fun reportLgPointerProblem() {
        selectionPrefs.edit().remove("confirmed_pointer_ip").apply()
        _state.value = _state.value.copy(
            pointerConfirmed = false, pointerStatus = "Курсор не подтверждён. Попробуйте повторить подключение."
        )
    }

    fun movePointer(dx: Float, dy: Float) {
        val device = _state.value.selected ?: return
        if (_state.value.mode != ControlMode.WIFI ||
            device.driverId != "lg.webos" || !device.isOnline) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastPointerMoveAt < 30L) return
        lastPointerMoveAt = now
        val moveX = (dx * 1.7f).toInt()
        val moveY = (dy * 1.7f).toInt()
        if (moveX == 0 && moveY == 0) return
        viewModelScope.launch {
            val result = lgDriver.movePointer(device, moveX, moveY)
            if (result.isFailure) {
                _state.value = _state.value.copy(
                    connectionMessage = "Тачпад: " +
                        (result.exceptionOrNull()?.localizedMessage ?: "нет соединения")
                )
            }
        }
    }

    fun clickPointer() {
        val device = _state.value.selected ?: return
        if (device.driverId != "lg.webos" || !device.isOnline) return
        viewModelScope.launch { lgDriver.clickPointer(device) }
    }

    fun scrollPointer(amount: Float) {
        val device = _state.value.selected ?: return
        if (device.driverId != "lg.webos" || !device.isOnline) return
        viewModelScope.launch { lgDriver.scrollPointer(device, 0, amount.toInt()) }
    }

    fun send(command: RemoteCommand) {
        when (_state.value.mode) {
            ControlMode.IR -> sendIr(command)
            ControlMode.WIFI -> sendWifi(command)
        }
    }

    private fun sendIr(command: RemoteCommand) {
        val profile = _state.value.selectedIrProfile ?: run {
            _state.value = _state.value.copy(connectionMessage = "Выберите ИК-профиль", irCommandError = "Выберите ИК-профиль")
            return
        }
        val result = irTransmitter.send(profile, command)
        _state.value = _state.value.copy(
            lastCommand = if (result.isSuccess) command else _state.value.lastCommand,
            irCommandError = if (result.isSuccess) "" else (result.exceptionOrNull()?.message ?: "Ошибка ИК"),
            connectionMessage = if (result.isSuccess) "ИК-команда отправлена" else (result.exceptionOrNull()?.message ?: "Ошибка ИК")
        )
    }

    private fun sendWifi(command: RemoteCommand) {
        val device = _state.value.selected ?: run {
            _state.value = _state.value.copy(connectionMessage = "Сначала выберите Wi‑Fi устройство")
            return
        }
        val driver = registry.driverFor(device) ?: return
        viewModelScope.launch {
            val result = driver.send(device, command)
            _state.value = _state.value.copy(
                lastCommand = if (result.isSuccess) command else _state.value.lastCommand,
                connectionMessage = if (result.isSuccess) "Wi‑Fi команда отправлена" else (result.exceptionOrNull()?.message ?: "Ошибка команды")
            )
        }
    }
}
