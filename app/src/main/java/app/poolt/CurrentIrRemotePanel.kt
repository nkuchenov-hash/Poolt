package app.poolt

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poolt.core.RemoteCommand
import app.poolt.ir.IrProfile

internal val irButtonLabels = listOf(
    RemoteCommand.POWER to "Питание", RemoteCommand.VOLUME_UP to "VOL+", RemoteCommand.VOLUME_DOWN to "VOL−",
    RemoteCommand.UP to "↑", RemoteCommand.OK to "OK", RemoteCommand.DOWN to "↓",
    RemoteCommand.LEFT to "←", RemoteCommand.RIGHT to "→", RemoteCommand.BACK to "Назад",
    RemoteCommand.HOME to "Домой", RemoteCommand.MENU to "Меню", RemoteCommand.SOURCE to "Вход",
    RemoteCommand.MUTE to "Mute", RemoteCommand.CHANNEL_UP to "CH+", RemoteCommand.CHANNEL_DOWN to "CH−",
    RemoteCommand.NUMBER_0 to "0", RemoteCommand.NUMBER_1 to "1", RemoteCommand.NUMBER_2 to "2",
    RemoteCommand.NUMBER_3 to "3", RemoteCommand.NUMBER_4 to "4", RemoteCommand.NUMBER_5 to "5",
    RemoteCommand.NUMBER_6 to "6", RemoteCommand.NUMBER_7 to "7", RemoteCommand.NUMBER_8 to "8",
    RemoteCommand.NUMBER_9 to "9", RemoteCommand.PLAY_PAUSE to "▶/Ⅱ", RemoteCommand.REWIND to "◀◀",
    RemoteCommand.FAST_FORWARD to "▶▶", RemoteCommand.GUIDE to "Гид", RemoteCommand.INFO to "Инфо"
)

@Composable
internal fun IrCheckControls(profile: IrProfile, checks: Map<RemoteCommand, Boolean>,
    lastTest: RemoteCommand?, onSend: (RemoteCommand) -> Unit, onAnswer: (RemoteCommand, Boolean) -> Unit) {
    Text("Проверка кнопок", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Text("Нажмите кнопку и подтвердите реакцию устройства. Серые кнопки отсутствуют в код-наборе.",
        fontSize = 12.sp, color = Color(0xFFB7B5BE))
    Spacer(Modifier.height(8.dp))
    val tests = if(profile.deviceType == app.poolt.core.DeviceType.TV) irButtonLabels else irButtonLabels.filter{it.first in profile.commands} + profile.commands.keys.filter { cmd -> irButtonLabels.none{it.first==cmd} }.map{it to it.name}
    tests.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row.forEach { (cmd, label) ->
                val mark = when (checks[cmd]) { true -> " ✓"; false -> " ×"; null -> "" }
                OutlinedButton(onClick = { onSend(cmd) }, enabled = cmd in profile.commands,
                    modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = when (checks[cmd]) {
                        true -> Color(0xFF66CF95); false -> Color(0xFFFFA0A0); null -> Color.White
                    })) { Text(label + mark, fontSize = 13.sp) }
            }
        }
    }
    if (lastTest != null) {
        Text("Устройство отреагировало на " + (tests.firstOrNull { it.first == lastTest }?.second ?: lastTest.name) + "?",
            fontSize = 14.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onAnswer(lastTest, true) }, modifier = Modifier.weight(1f)) { Text("Да") }
            OutlinedButton(onClick = { onAnswer(lastTest, false) }, modifier = Modifier.weight(1f)) { Text("Нет") }
        }
    }
}

@Composable
internal fun CurrentIrRemotePanel(state: MainUiState, vm: MainViewModel, onClose: () -> Unit) {
    val profile = state.selectedIrProfile ?: return
    var model by remember(profile.id) { mutableStateOf(state.irUserModels[profile.id].orEmpty()) }
    var lastTest by remember(profile.id) { mutableStateOf<RemoteCommand?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val checks = state.irChecks[profile.id].orEmpty()
    val nav = listOf(RemoteCommand.UP, RemoteCommand.DOWN, RemoteCommand.LEFT, RemoteCommand.RIGHT, RemoteCommand.OK)
    Column(Modifier.fillMaxWidth().heightIn(max = 650.dp).verticalScroll(rememberScrollState())
        .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text("Текущий пульт", fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(state.irUserBrands[profile.id] ?: profile.brand, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("Код-набор: " + profile.brand + " · " + profile.model, fontSize = 13.sp, color = Color(0xFFB7B5BE))
        Text("ИК · " + profile.protocol.name + " · " + profile.commands.size + " команд", fontSize = 13.sp)
        if(profile.deviceType==app.poolt.core.DeviceType.TV) Text("Джойстик: " + nav.count { checks[it] == true } + "/5 подтверждено · " +
            nav.count { it in profile.commands } + "/5 кодов", fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(value = model, onValueChange = { model = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), label = { Text("Модель устройства (если известна)") })
        TextButton(onClick = { vm.setIrUserModel(profile.id, model) }) { Text("Сохранить модель") }
        if(profile.climate!=null) ClimateRemoteControls(profile,vm) else IrCheckControls(profile, checks, lastTest, onSend = { cmd -> lastTest = cmd; vm.send(cmd) },
            onAnswer = { cmd, works -> vm.recordIrCheck(profile.id, cmd, works); lastTest = null })
        if (state.irCommandError.isNotBlank()) Text(state.irCommandError, color = Color(0xFFFFA0A0), fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Button(onClick = { onClose(); vm.openIrReconfigure() }, modifier = Modifier.fillMaxWidth()) {
            Text("Подобрать другой код-набор")
        }
        OutlinedButton(onClick = { onClose(); vm.openPicker() }, modifier = Modifier.fillMaxWidth()) { Text("Добавить устройство") }
        val saved = state.irProfiles.filter { it.id in state.savedIrProfileIds && it.id != profile.id }
        if (saved.isNotEmpty()) {
            Text("Другие сохранённые пульты", fontWeight = FontWeight.SemiBold)
            saved.forEach { p ->
                TextButton(onClick = { vm.selectSavedIrProfile(p); onClose() }, modifier = Modifier.fillMaxWidth()) {
                    Text((state.irUserBrands[p.id] ?: p.brand) + " · " + (state.irUserModels[p.id]?.takeIf { it.isNotBlank() } ?: p.model))
                }
            }
        }
        TextButton(onClick = { confirmDelete = true }) { Text("Удалить пульт", color = Color(0xFFFF9DA9)) }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Удалить этот пульт?") }, text = { Text("Код-набор останется в каталоге, но пульт будет удалён из сохранённых.") },
        confirmButton = { TextButton(onClick = { vm.forgetIrProfile(profile); confirmDelete = false; onClose() }) { Text("Удалить") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } })
}
