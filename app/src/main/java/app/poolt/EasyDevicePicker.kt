package app.poolt

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poolt.core.Device
import app.poolt.core.DeviceType
import app.poolt.core.RemoteCommand
import app.poolt.ir.IrCatalogEntry
import app.poolt.ir.IrProfile
import app.poolt.ir.UniversalIrCandidate
import app.poolt.ir.discoveryCandidates
import app.poolt.ir.irSearchHints
import app.poolt.ir.matchingIrHints
import app.poolt.ir.resolveIrHint
import app.poolt.ir.IrSearchHint
import kotlinx.coroutines.delay

private val red = Color(0xFFE6263E)
private val muted = Color(0xFFB8B6C0)
private val tile = Color(0xFF24232B)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicePickerContent(state: MainUiState, vm: MainViewModel) {
    var wifi by rememberSaveable { mutableStateOf(!state.irPickerPrefill && (!state.irAvailable || state.mode != ControlMode.IR)) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val height = LocalConfiguration.current.screenHeightDp.dp
    if (advanced) {
        Column(Modifier.fillMaxWidth().height(height * .88f)) {
            TextButton(onClick = { advanced = false }) {
                Icon(Icons.Default.ArrowBack, null)
                Spacer(Modifier.width(8.dp))
                Text("Назад к подключению", fontSize = 15.sp)
            }
            LegacyDevicePickerContent(state, vm)
        }
        return
    }
    Column(
        Modifier.fillMaxWidth().height(height * .87f)
            .padding(horizontal = 20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Tv, null, Modifier.size(26.dp), tint = red)
            Spacer(Modifier.width(10.dp))
            Text("Добавить устройство", fontSize = 24.sp,
                fontWeight = FontWeight.Bold, color = Color.White)
        }
        Spacer(Modifier.height(22.dp))
        Row(
            Modifier.fillMaxWidth()
                .background(Color(0xFF29262E), RoundedCornerShape(18.dp))
                .padding(4.dp)
        ) {
            listOf(true to "Wi-Fi", false to "ИК-пульт").forEach { (mode, label) ->
                Box(
                    Modifier.weight(1f)
                        .background(
                            if (wifi == mode) Brush.verticalGradient(
                                listOf(Color(0xFFBA253B), Color(0xFF81182A))
                            ) else Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Transparent)
                            ), RoundedCornerShape(15.dp)
                        )
                        .clickable { wifi = mode; vm.clearIrTrial() }
                        .padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
        ) {
            if (wifi) EasyWifiPicker(state, vm) else EasyIrPicker(state, vm)
            Spacer(Modifier.height(30.dp))
            TextButton(
                onClick = { vm.clearIrTrial(); advanced = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Другие устройства",
                    color = muted, fontSize = 14.sp)
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}

@Composable
private fun PickerPrimary(
    title: String,
    icon: ImageVector,
    enabled: Boolean = true,
    loading: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 65.dp)
            .shadow(
                elevation = if (enabled) 7.dp else 0.dp,
                shape = shape,
                ambientColor = Color(0x1ECA2037),
                spotColor = Color(0x2CDC304A)
            )
            .background(
                if (enabled) Brush.verticalGradient(
                    listOf(Color(0xFFF03D55), Color(0xFFC51631), Color(0xFF941127))
                ) else Brush.verticalGradient(
                    listOf(Color(0xFF38353C), Color(0xFF27242B))
                ), shape
            )
            .border(1.dp, if (enabled) Color(0xFFEA6B78)
                else Color(0xFF47414B), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 17.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) CircularProgressIndicator(
            Modifier.size(25.dp), strokeWidth = 2.dp, color = Color.White
        ) else Icon(icon, null, Modifier.size(26.dp), tint = Color.White)
        Spacer(Modifier.width(11.dp))
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            color = if (enabled) Color.White else muted)
    }
}

@Composable
private fun EasyWifiPicker(state: MainUiState, vm: MainViewModel) {
    var manualOpen by rememberSaveable { mutableStateOf(false) }
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    var manualBrand by rememberSaveable { mutableStateOf("LG") }

    LaunchedEffect(Unit) {
        if (!state.hasScannedWifi && !state.isScanning) vm.scan()
    }

    PickerPrimary(
        title = if (state.isScanning) "Поиск устройств…" else "Найти устройство",
        icon = Icons.Default.Wifi,
        enabled = !state.isScanning && !state.isPairing,
        loading = state.isScanning
    ) { vm.scan() }
    Spacer(Modifier.height(17.dp))

    if (state.savedWifiDevices.isNotEmpty()) {
        Text("Ваши телевизоры", fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold, color = Color.White)
        Spacer(Modifier.height(10.dp))
        state.savedWifiDevices.forEach { device ->
            EasyDeviceRow(device, state, vm)
        }
        Spacer(Modifier.height(12.dp))
    }

    val newDevices = state.devices.filterNot { found ->
        state.savedWifiDevices.any {
            it.address == found.address && it.driverId == found.driverId
        }
    }
    if (newDevices.isNotEmpty()) {
        Text("Найдено рядом", fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold, color = Color.White)
        Spacer(Modifier.height(10.dp))
        newDevices.forEach { device ->
            EasyDeviceRow(device, state, vm)
        }
    }

    if (state.isPairing) {
        Spacer(Modifier.height(14.dp))
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = red)
        Spacer(Modifier.height(10.dp))
        if (state.pairingPinRequired) {
            var pin by rememberSaveable { mutableStateOf("") }
            Text("Введите PIN, показанный на телевизоре", fontSize = 15.sp, color = Color.White)
            OutlinedTextField(value = pin, onValueChange = { pin = it.filter(Char::isDigit).take(12) },
                label = { Text("PIN с экрана ТВ") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            TextButton(onClick = { vm.submitPairingPin(pin) }, enabled = pin.isNotBlank()) { Text("Подключить") }
        } else {
            Text(if (state.selected?.driverId == "lg.webos" && !state.pairingPromptRequired)
                "Ожидаем PIN или запрос авторизации телевизора…"
                else "Телевизор требует подтверждения доступа.", fontSize = 15.sp, color = Color.White)
        }
        if (state.irAvailable && state.selectedIrProfile?.brand.equals(state.selected?.brand, true) && state.selectedIrProfile != null) {
            Text("Подтверждение через сохранённый ИК-пульт", color = muted, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("↑" to RemoteCommand.UP, "↓" to RemoteCommand.DOWN, "←" to RemoteCommand.LEFT,
                    "→" to RemoteCommand.RIGHT, "OK" to RemoteCommand.OK).forEach { (label, cmd) ->
                    TextButton(onClick = { vm.sendPairingIr(cmd) }) { Text(label, fontSize = 17.sp) }
                }
            }
        }
        Row {
            if (state.selected?.driverId == "lg.webos") TextButton(onClick = vm::pairWithTvPrompt) { Text("Подтверждение на ТВ") }
            TextButton(onClick = vm::cancelPairing) { Text("Отмена") }
        }
    } else if (!state.isScanning && state.hasScannedWifi &&
        state.devices.isEmpty() && state.savedWifiDevices.isEmpty()) {
        Spacer(Modifier.height(5.dp))
        Row(
            Modifier.fillMaxWidth()
                .background(tile, RoundedCornerShape(16.dp))
                .padding(15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Info, null, tint = muted)
            Spacer(Modifier.width(12.dp))
            Text("Телевизор пока не найден.",
                fontSize = 15.sp, color = muted)
        }
    }

    if (!state.isPairing && state.wifiScanMessage.startsWith("Не удалось подключиться")) {
        Spacer(Modifier.height(9.dp))
        Text(state.wifiScanMessage, fontSize = 14.sp, color = Color(0xFFFFB8A7))
        if (state.selected?.driverId == "lg.webos") {
            TextButton(onClick = vm::pairSelected) { Text("Повторить подключение по PIN") }
            TextButton(onClick = vm::pairWithTvPrompt) { Text("Подтверждение на ТВ (резерв)") }
        }
    }

    if (!state.isScanning && state.hasScannedWifi &&
        state.devices.isEmpty() && state.wifiSearchDetails.isNotBlank()) {
        TextButton(onClick = { detailsOpen = !detailsOpen }) {
            Text(
                if (detailsOpen) "Скрыть диагностику" else "Почему ТВ не найден?",
                fontSize = 14.sp, color = muted
            )
        }
        if (detailsOpen) {
            Text(
                state.wifiSearchDetails, fontSize = 13.sp,
                color = muted, lineHeight = 19.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tile, RoundedCornerShape(13.dp))
                    .padding(13.dp)
            )
        }
    }

    Spacer(Modifier.height(24.dp))
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { manualOpen = !manualOpen }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.HelpOutline, null, tint = red)
        Spacer(Modifier.width(10.dp))
        Text("Подключить по IP",
            fontSize = 16.sp, color = Color.White, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f))
        Icon(
            if (manualOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            null, tint = muted
        )
    }
    if (manualOpen) {
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.manualIp,
            onValueChange = vm::setManualIp,
            label = { Text("IP-адрес телевизора") },
            placeholder = { Text("192.168.1.100") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            listOf("LG", "Samsung", "Roku").forEach { name ->
                FilterChip(
                    selected = manualBrand == name,
                    onClick = { manualBrand = name },
                    label = { Text(name, fontSize = 15.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Color(0xFF913348)
                    )
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        PickerPrimary(
            title = "Подключить по IP",
            icon = Icons.Default.Link,
            enabled = state.manualIp.count { it == '.' } == 3 && !state.isPairing
        ) { state.presets.firstOrNull { it.brand == manualBrand }?.let(vm::addManual) }
    }
}

@Composable
private fun EasyDeviceRow(device: Device, state: MainUiState, vm: MainViewModel) {
    val selected = state.selected?.address == device.address &&
        state.selected?.driverId == device.driverId
    Row(
        Modifier.fillMaxWidth()
            .padding(bottom = 10.dp)
            .background(
                Brush.verticalGradient(listOf(Color(0xFF33303A), Color(0xFF1D1B22))),
                RoundedCornerShape(17.dp)
            )
            .border(
                1.dp, if (selected) Color(0xFF96455A)
                else Color(0xFF55505D), RoundedCornerShape(17.dp)
            )
            .clickable(enabled = !state.isPairing) { vm.selectDevice(device) }
            .padding(horizontal = 15.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Tv, null, Modifier.size(26.dp), tint = Color.White)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(
                device.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (selected && state.selected?.isOnline == true) "Подключено"
                else if (selected && state.isPairing) "Подключаем…"
                else "Нажмите для подключения",
                fontSize = 13.sp, color = muted
            )
        }
        Icon(Icons.Default.ChevronRight, null, tint = muted)
    }
}

@Composable
private fun EasyIrPicker(state: MainUiState, vm: MainViewModel) {
    var kind by rememberSaveable { mutableStateOf(if (state.irPickerPrefill) state.selectedIrProfile?.deviceType?.name.orEmpty() else "") }
    val type = DeviceType.entries.firstOrNull { it.name == kind }
    val initialHint = state.selectedIrProfile?.takeIf { state.irPickerPrefill }?.let {
        IrSearchHint(state.irUserBrands[it.id] ?: it.brand, state.irUserModels[it.id].orEmpty())
    } ?: IrSearchHint("")
    var query by rememberSaveable { mutableStateOf(initialHint.label) }
    var selectedHint by remember { mutableStateOf<IrSearchHint?>(initialHint.takeIf { it.brand.isNotBlank() }) }
    val hints = remember(state.irCatalog, state.irProfiles, kind) { irSearchHints(state.irProfiles, state.irCatalog, type) }
    val hint = selectedHint ?: remember(hints, query) { resolveIrHint(hints, query) }
    val brand = hint.brand
    val model = hint.model
    var trialOptions by remember { mutableStateOf<List<UniversalIrCandidate>>(emptyList()) }
    var current by remember { mutableIntStateOf(0) }
    var started by remember { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    var exhausted by remember { mutableStateOf(false) }
    var lastTest by remember { mutableStateOf<RemoteCommand?>(null) }
    var typeMenu by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val options = remember(state.irCatalog, state.irProfiles, kind, brand, model) {
        discoveryCandidates(state.irProfiles,state.irCatalog,type,brand,model)
    }
    val candidate = trialOptions.getOrNull(current)
    val matched = candidate != null && state.irTrialProfile?.id ==
        (candidate.profile?.id ?: "irdb:" + candidate.entry?.path)
    fun runTest(option: UniversalIrCandidate?) {
        if (option == null) return
        confirmed = false; lastTest = null; exhausted = false
        vm.clearIrTrial()
        if (option.profile != null) {
            vm.testIrProfile(option.profile); vm.sendIrTestCommand(RemoteCommand.POWER)
        } else if (option.entry != null) vm.testIrEntry(option.entry, sendPowerAfterLoad = true)
    }
    fun start(automatic: Boolean) {
        focusManager.clearFocus()
        trialOptions = if (automatic) options.distinctBy{it.scanKey} else options
        if(trialOptions.isEmpty())return
        started=true; current=0; auto=automatic; runTest(trialOptions.first())
    }
    fun next() {
        if(current+1>=trialOptions.size){auto=false;exhausted=true;return}
        current += 1
        runTest(trialOptions[current])
    }
    fun reset() {
        auto=false;started=false;confirmed=false;current=0;exhausted=false
        trialOptions=emptyList();vm.clearIrTrial()
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && auto) {
                auto = false
                vm.clearIrTrial()
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(auto,current,started,state.isTestingIr,state.irPowerTestSent,state.irTestMessage) {
        // Wait for an online profile to finish loading/transmitting before
        // counting its reaction window. Never cancel it just because it is slow.
        if (auto && started && !state.isTestingIr) {
            delay(if (state.irPowerTestSent) 2500L else 750L)
            if (auto && started) next()
        }
    }
    if (!state.irAvailable) {
        Text("На этом телефоне ИК-передатчик недоступен. Wi-Fi работает только с совместимыми сетевыми устройствами.",
            fontSize=16.sp,color=Color(0xFFFFC0AD));return
    }
    if (!started) {
        val kinds = listOf("" to "Все устройства", "TV" to "Телевизор", "AIR_CONDITIONER" to "Кондиционер", "AUDIO" to "Аудио",
            "SOUNDBAR" to "Саундбар", "SET_TOP_BOX" to "Приставка", "MEDIA_PLAYER" to "Плеер", "PROJECTOR" to "Проектор",
            "FAN" to "Вентилятор", "AIR_PURIFIER" to "Очиститель", "LIGHTING" to "Свет", "CAMERA" to "Камера", "GAME_CONSOLE" to "Консоль", "OTHER" to "Другое")
        Box(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(16.dp)).background(tile)
                    .clickable { typeMenu = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Devices, null, tint = muted)
                Spacer(Modifier.width(12.dp))
                Text(kinds.firstOrNull { it.first == kind }?.second ?: "Все устройства",
                    modifier = Modifier.weight(1f), fontSize = 17.sp, color = Color.White)
                Icon(Icons.Default.KeyboardArrowDown, "Тип устройства", tint = muted)
            }
            DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false },
                modifier = Modifier.heightIn(max = 350.dp)) {
                kinds.forEach { (value, label) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = {
                        kind = value; typeMenu = false; selectedHint = null; reset()
                    })
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it; selectedHint = null; reset() },
            modifier = Modifier.fillMaxWidth().testTag("ir-search"),
            placeholder = { Text("Марка или модель") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (query.isNotBlank()) IconButton(onClick = {
                query = ""; selectedHint = null; reset()
            }) { Icon(Icons.Default.Clear, "Очистить поиск") } },
            singleLine = true, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
        )
        val suggestions = remember(hints, query, selectedHint) {
            if (selectedHint != null) emptyList() else matchingIrHints(hints, query)
        }
        if (suggestions.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tile)) {
                suggestions.forEach { option ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                        selectedHint = option; query = option.label; reset(); focusManager.clearFocus()
                    }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(option.label, Modifier.weight(1f), fontSize = 15.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(Icons.Default.ChevronRight, null, tint = muted)
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        PickerPrimary("Автопоиск пульта", Icons.Default.Search, enabled = options.isNotEmpty()) { start(true) }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = { start(false) }, enabled = options.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Проверять по одному") }
        if (options.isEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("Нет доступных кодов", color = muted, fontSize = 14.sp)
            if (type != null) TextButton(onClick = { kind = ""; reset() }) { Text("Все устройства") }
            TextButton(onClick = vm::loadWorldwideIrCatalog, enabled = !state.isLoadingIrCatalog) { Text("Обновить каталог") }
        }
    } else {
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(candidate?.brand.orEmpty(),fontWeight=FontWeight.SemiBold,fontSize=20.sp)
                Text(candidate?.label.orEmpty(),fontSize=13.sp,color=muted,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            TextButton(onClick={reset()}){Text("Назад",color=muted)}
        }
        Spacer(Modifier.height(16.dp))
        if(auto){
            Text("Направьте телефон на устройство",color=muted,fontSize=14.sp)
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(20.dp))
            PickerPrimary("Устройство отреагировало",Icons.Default.Check,enabled=matched&&state.irPowerTestSent){auto=false;confirmed=true}
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick={auto=false;if(state.isTestingIr)vm.clearIrTrial()},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){Text("Пауза")}
        }else{
            Text(if(confirmed)"Устройство реагирует!" else if(exhausted)"Варианты закончились" else "Устройство отреагировало?",fontSize=22.sp,fontWeight=FontWeight.Bold)
            if(!confirmed){
                Spacer(Modifier.height(16.dp))
                PickerPrimary(if(state.isTestingIr)"Подготавливаем сигнал…" else "Повторить питание",Icons.Default.PowerSettingsNew,enabled=!state.isTestingIr&&candidate!=null,loading=state.isTestingIr){runTest(candidate)}
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    Button(onClick={confirmed=true},enabled=matched&&state.irPowerTestSent&&!state.isTestingIr,modifier=Modifier.weight(1f)){Text("Да, работает")}
                    OutlinedButton(onClick={next()},enabled=!state.isTestingIr&&!exhausted,modifier=Modifier.weight(1f)){Text("Нет, дальше")}
                }
                if(current>0)TextButton(onClick={current-=1;runTest(trialOptions[current])},enabled=!state.isTestingIr){Text("Предыдущий вариант")}
                if(!exhausted&&!state.isTestingIr)TextButton(onClick={if(!state.irPowerTestSent)runTest(candidate);auto=true}){Text("Продолжить автопоиск")}
                if(exhausted)TextButton(onClick={reset()}){Text("Изменить параметры или обновить каталог")}
            }else{
                state.irTrialProfile?.takeIf{matched}?.let { profile ->
                    if(profile.climate!=null){
                        ClimateRemoteControls(profile,vm,trial=true)
                    }else IrCheckControls(profile,state.irChecks[profile.id].orEmpty(),lastTest,
                        onSend={cmd->lastTest=cmd;vm.sendIrTestCommand(cmd)},onAnswer={cmd,works->vm.recordIrCheck(profile.id,cmd,works);lastTest=null})
                    val nav=listOf(RemoteCommand.UP,RemoteCommand.DOWN,RemoteCommand.LEFT,RemoteCommand.RIGHT,RemoteCommand.OK)
                    val fullNav=nav.all{state.irChecks[profile.id]?.get(it)==true}
                    if(profile.deviceType==DeviceType.TV&&!fullNav)Text("Джойстик не проверен полностью",color=muted,fontSize=13.sp)
                    PickerPrimary(if(profile.deviceType==DeviceType.TV&&!fullNav)"Сохранить частично" else "Сохранить пульт",Icons.Default.Check){auto=false;vm.confirmIrTrial(model,brand)}
                    val alternatives=options.filter{it.scanKey==candidate?.scanKey&&it.key!=candidate?.key}
                    if(alternatives.isNotEmpty())TextButton(onClick={auto=false;trialOptions=alternatives;current=0;runTest(trialOptions.first())}){Text("Другие пульты с тем же сигналом")}
                    TextButton(onClick={confirmed=false;next()},enabled=!exhausted){Text("Другой код-набор")}
                }
            }
        }
        if(!state.isTestingIr&&!state.irPowerTestSent&&state.irTestMessage.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(state.irTestMessage,fontSize=13.sp,color=muted)
        }
    }
}
