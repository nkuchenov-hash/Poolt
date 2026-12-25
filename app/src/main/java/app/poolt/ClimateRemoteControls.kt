package app.poolt

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poolt.ir.ClimateFrame
import app.poolt.ir.IrProfile
import kotlin.math.abs

private fun modeTitle(s:String)=when(s){"cool"->"Холод";"heat"->"Тепло";"dry"->"Осушение";"fan","fan_only"->"Вентилятор";"auto","feal"->"Авто";else->s}
private fun fanTitle(s:String)=when(s){"auto"->"Авто";"low"->"Низкая";"medium","med"->"Средняя";"high"->"Высокая";"quiet"->"Тихая";else->s}
private fun swingTitle(s:String)=when(s){"auto"->"Авто";"off"->"Выкл.";"swing"->"Качание";"top"->"Вверх";"bottom"->"Вниз";"mid"->"Центр";else->s}
private fun temperatureText(t:Double)=if(t==t.toInt().toDouble())t.toInt().toString() else t.toString()

/** Only offer actual captured states. No fictional temperature increment IR command. */
@Composable
internal fun ClimateRemoteControls(profile: IrProfile, vm: MainViewModel, trial:Boolean=false) {
    val descriptor=profile.climate ?: return
    var frames by remember(profile.id){mutableStateOf<List<ClimateFrame>>(emptyList())}
    var selected by remember(profile.id){mutableStateOf<ClimateFrame?>(null)}
    var error by remember(profile.id){mutableStateOf<String?>(null)}
    var loading by remember(profile.id){mutableStateOf(true)}
    LaunchedEffect(profile.id){
        vm.climateFrames(profile).fold(onSuccess={ values ->
            frames=values;selected=values.firstOrNull{it.packet==descriptor.test}?:values.firstOrNull()
        },onFailure={error=it.message ?: "Ошибка каталога"})
        loading=false
    }
    fun choose(candidates:List<ClimateFrame>){
        val old=selected
        selected=candidates.minByOrNull{f->
            (if(f.fan==old?.fan)0 else 10)+(if(f.swing==old?.swing)0 else 5)+abs((f.temperature?:24.0)-(old?.temperature?:24.0))
        } ?: old
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Button(onClick={vm.sendClimate(profile,selected?.packet?:descriptor.test,trial)},modifier=Modifier.weight(1f)){Text("Включить")}
        OutlinedButton(onClick={vm.sendClimate(profile,descriptor.off,trial)},modifier=Modifier.weight(1f)){Text("Выключить")}
    }
    if(loading){LinearProgressIndicator(Modifier.fillMaxWidth());return}
    if(error!=null){Text("Не удалось открыть режимы: $error",color=Color(0xFFFFB9B6));return}
    val frame=selected?:return
    Spacer(Modifier.height(18.dp))
    Text(frame.temperature?.let{temperatureText(it)+"°C"}?:modeTitle(frame.mode),fontSize=38.sp,fontWeight=FontWeight.Bold)
    Text("Выбранное состояние · отправляется целиком",fontSize=12.sp,color=Color(0xFFB8B6C0))
    Spacer(Modifier.height(12.dp))
    Text("Режим",fontWeight=FontWeight.SemiBold)
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        frames.map{it.mode}.distinct().forEach{m->FilterChip(selected=m==frame.mode,onClick={choose(frames.filter{it.mode==m})},label={Text(modeTitle(m))})}
    }
    val modeFrames=frames.filter{it.mode==frame.mode}
    val fans=modeFrames.map{it.fan}.distinct().filter{it.isNotBlank()}
    if(fans.isNotEmpty()){
        Text("Вентилятор",fontWeight=FontWeight.SemiBold)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            fans.forEach{f->FilterChip(selected=f==frame.fan,onClick={choose(modeFrames.filter{it.fan==f})},label={Text(fanTitle(f))})}
        }
    }
    val fanFrames=modeFrames.filter{it.fan==frame.fan}
    val swings=fanFrames.map{it.swing}.distinct().filter{it.isNotBlank()}
    if(swings.isNotEmpty()){
        Text("Жалюзи",fontWeight=FontWeight.SemiBold)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            swings.forEach{s->FilterChip(selected=s==frame.swing,onClick={choose(fanFrames.filter{it.swing==s})},label={Text(swingTitle(s))})}
        }
    }
    val matching=fanFrames.filter{it.swing==frame.swing}.filter{it.temperature!=null}.sortedBy{it.temperature}
    if(matching.isNotEmpty()){
        val temps=matching.mapNotNull{it.temperature}.distinct()
        Text("Температура",fontWeight=FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(onClick={matching.lastOrNull{it.temperature!!<(frame.temperature?:24.0)}?.let{selected=it}},enabled=temps.any{it<(frame.temperature?:24.0)},modifier=Modifier.weight(1f)){Text("−")}
            OutlinedButton(onClick={matching.firstOrNull{it.temperature!!>(frame.temperature?:24.0)}?.let{selected=it}},enabled=temps.any{it>(frame.temperature?:24.0)},modifier=Modifier.weight(1f)){Text("+")}
        }
    }
    Button(onClick={vm.sendClimate(profile,frame.packet,trial)},modifier=Modifier.fillMaxWidth()){Text("Применить режим и температуру")}
}
