package app.poolt

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.poolt.core.RemoteCommand

private val ScreenBg = Color(0xFF08080C)
private val SurfaceTop = Color(0xFF29292F)
private val SurfaceBottom = Color(0xFF141418)
private val KeySurface = Color(0xFF1D1E23)
private val SoftText = Color(0xFFB7B5BE)
private val Red = Color(0xFFE6263E) // Matches the approved splash-screen wordmark
private val White = Color(0xFFF6F6F8)
private val Green = Color(0xFF35C873)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val view = LocalView.current
    val context = LocalContext.current
    val haptics = remember(context) { HapticEngine(context) }
    var keyboardOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.keyboardSession) {
        if (state.keyboardSession > 0) keyboardOpen = true
    }
    var showAppSettings by rememberSaveable { mutableStateOf(false) }
    var showIrSettings by rememberSaveable { mutableStateOf(false) }
    var useTouchpad by remember(state.selected?.id) { mutableStateOf(false) }
    val isLgWifi = state.mode == ControlMode.WIFI &&
        state.selected?.driverId == "lg.webos"
    val pointerAvailable = isLgWifi && state.selected?.isOnline == true && state.pointerReady
    val feedback: () -> Unit = { haptics.tap(view, state.hapticEnabled) }
    val send: (RemoteCommand) -> Unit = { command ->
        feedback()
        vm.send(command)
    }
    Scaffold(
        containerColor = ScreenBg,
        bottomBar = {
            val tvControls = state.mode != ControlMode.IR ||
                state.selectedIrProfile == null ||
                state.selectedIrProfile?.deviceType == app.poolt.core.DeviceType.TV
            if (tvControls) Column(
                Modifier.fillMaxWidth().background(ScreenBg).navigationBarsPadding()
                    .padding(horizontal = 13.dp, vertical = 6.dp)
            ) { MoreRemoteKeys(send, feedback) }
        },
        topBar = {
            Column(
                Modifier.fillMaxWidth().background(ScreenBg)
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 15.dp, top = 6.dp, bottom = 6.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().height(42.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BrandPowerMark()
                    Spacer(Modifier.width(11.dp))
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = Red)) { append("Пульт") }
                            withStyle(SpanStyle(color = White)) { append("офон") }
                        },
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Spacer(Modifier.weight(1f))
                    BrandHeaderAction(Icons.Default.Add, "Добавить устройство") {
                        feedback()
                        vm.openPicker()
                    }
                    Spacer(Modifier.width(9.dp))
                    BrandHeaderAction(Icons.Default.Settings, "Настройки") {
                        feedback()
                        showAppSettings = true
                    }
                }
                Spacer(Modifier.height(8.dp))
                val connected = when (state.mode) {
                    ControlMode.IR -> state.irVerified &&
                        state.selectedIrProfile != null && state.irAvailable
                    ControlMode.WIFI -> state.selected?.isOnline == true
                }
                val selectedName = when (state.mode) {
                    ControlMode.IR -> state.selectedIrProfile?.let { p ->
                        val model = state.irUserModels[p.id]?.takeIf { it.isNotBlank() }
                        val brand = state.irUserBrands[p.id]?.takeIf { it.isNotBlank() } ?: p.brand
                        if (model != null) "$brand · $model" else if (brand != p.brand) "$brand · ИК-пульт" else "$brand · ${p.model.removePrefix(p.brand + "_")}"
                    }
                    ControlMode.WIFI -> state.selected?.let {
                        it.brand?.let { brand ->
                            if (it.name.startsWith(brand, true)) it.name
                            else "$brand · ${it.name}"
                        } ?: it.name
                    }
                } ?: "Выбрать устройство"
                Row(
                    Modifier.fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(Brush.verticalGradient(listOf(
                            Color(0xFF272027), Color(0xFF17141A)
                        )))
                        .border(1.dp, Color(0xFF5E404A), RoundedCornerShape(21.dp))
                        .clickable { feedback(); if (state.mode == ControlMode.IR && state.selectedIrProfile != null) showIrSettings = true else vm.openPicker() }
                        .padding(start = 14.dp, end = 11.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(8.dp).clip(CircleShape)
                            .background(if (connected) Green else Red)
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        selectedName,
                        modifier = Modifier.weight(1f, fill = false),
                        color = White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.KeyboardArrowDown, "Управление выбранным пультом",
                        modifier = Modifier.size(20.dp), tint = SoftText)
                }
                if (state.mode == ControlMode.IR && state.selectedIrProfile != null) {
                    val checks = state.irChecks[state.selectedIrProfile?.id.orEmpty()].orEmpty()
                    val navigation = listOf(RemoteCommand.UP, RemoteCommand.DOWN, RemoteCommand.LEFT, RemoteCommand.RIGHT, RemoteCommand.OK)
                    val status = when {
                        state.selectedIrProfile?.deviceType != app.poolt.core.DeviceType.TV -> if(state.irVerified) "Питание подтверждено" else "Не проверен"
                        navigation.all { checks[it] == true } -> "Джойстик подтверждён"
                        navigation.any { checks[it] == false } -> "Джойстик работает частично"
                        state.irVerified -> "Проверено питание · джойстик не проверен"
                        else -> "Не проверен"
                    }
                    Text("ИК · " + status,
                        color = SoftText, fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp, top = 5.dp))
                }
                if (state.mode == ControlMode.IR && state.irCommandError.isNotBlank()) {
                    Text(state.irCommandError, color = Color(0xFFFFB9B6), fontSize = 12.sp,
                        modifier = Modifier.padding(top = 5.dp))
                }
            }
        }
    ) { scaffoldPadding ->
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(scaffoldPadding)
                .consumeWindowInsets(scaffoldPadding)
                .background(Brush.verticalGradient(listOf(
                    ScreenBg, Color(0xFF0B090E), Color(0xFF11090E)
                )))
        ) {
          val irProfile=state.selectedIrProfile?.takeIf{state.mode==ControlMode.IR}
          if(irProfile!=null && irProfile.deviceType!=app.poolt.core.DeviceType.TV){
              Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)){
                  if(irProfile.climate!=null) ClimateRemoteControls(irProfile,vm)
                  else {
                      Text("Доступные команды",fontSize=19.sp,fontWeight=FontWeight.Bold,color=White)
                      val labels=irButtonLabels.toMap()
                      irProfile.commands.keys.sortedBy{it.ordinal}.chunked(3).forEach{row->
                          Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                              row.forEach{cmd->OutlinedButton(onClick={send(cmd)},modifier=Modifier.weight(1f)){Text(labels[cmd]?:cmd.name)}}
                          }
                      }
                  }
              }
          }else{
          // Scaffold already includes the system navigation inset. Use the actual available height.
          val compact = maxHeight < 520.dp
          val quickSize = if (compact) 48.dp else 56.dp
          val actionHeight = if (compact) 54.dp else 70.dp
          val keyGap = if (compact) 9.dp else 12.dp
          val rockerHeight = actionHeight * 2 + keyGap
          val extraHeight = if (state.mode == ControlMode.WIFI && state.selected != null && state.selected?.isOnline != true) 60.dp else 0.dp
          // Spend spare height between control groups instead of leaving two empty bands.
          val groupGap = if (compact) 12.dp else ((maxHeight - 510.dp - extraHeight) / 4).coerceIn(18.dp, 40.dp)
          val dialToggleGap = if (compact) 12.dp else 20.dp
          val dialLimit = (maxHeight - quickSize - rockerHeight - 48.dp - dialToggleGap - groupGap * 2 - 22.dp - extraHeight)
              .coerceIn(156.dp, 280.dp)
          val minimumRemoteHeight = (maxHeight - 6.dp - extraHeight).coerceAtLeast(0.dp)
          Column(
              Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                  .padding(start = 13.dp, end = 13.dp, bottom = 6.dp),
              horizontalAlignment = Alignment.CenterHorizontally
          ) {
            // Primary controls receive most visual space. Secondary actions
            // are intentionally separate from the navigation ring.
            Column(
                Modifier.fillMaxWidth().heightIn(min = minimumRemoteHeight)
                    .padding(horizontal = 1.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(groupGap, Alignment.CenterVertically)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RemoteRoundKey(Icons.Default.PowerSettingsNew, "Питание", true, quickSize) {
                        send(RemoteCommand.POWER)
                    }
                    RemoteRoundKey(Icons.Default.Home, "Главная", false, quickSize) {
                        send(RemoteCommand.HOME)
                    }
                    RemoteRoundKey(Icons.Default.Keyboard, "Клавиатура для ввода текста", false, quickSize) {
                        feedback()
                        keyboardOpen = true
                    }
                    RemoteRoundKey(Icons.Default.Input, "Источник", false, quickSize) {
                        send(RemoteCommand.SOURCE)
                    }
                }

                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val dialSize = maxWidth.coerceAtMost(dialLimit)
                    val touchWidth = maxWidth.coerceAtMost(420.dp)
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (useTouchpad) {
                            val padWidth = touchWidth
                            val padHeight = (padWidth * 0.67f).coerceAtMost(dialLimit)
                            if (pointerAvailable) {
                                LgTouchpadSurface(state, vm, padWidth, padHeight)
                            } else {
                                SwipeNavigationPad(
                                    width = padWidth,
                                    height = padHeight,
                                    onMove = { command -> vm.send(command) },
                                    onTap = { send(RemoteCommand.OK) }
                                )
                            }
                        } else {
                            PhysicalCompassPad(dialSize, send)
                        }

                        Spacer(Modifier.height(dialToggleGap))
                        Row(
                            Modifier.clip(RoundedCornerShape(23.dp))
                                .background(Brush.verticalGradient(listOf(
                                    Color(0xFF30252D), Color(0xFF18141B)
                                )))
                                .border(1.dp, Brush.verticalGradient(
                                    listOf(Color(0xFF8B5362), Color(0xFF3D2430))
                                ), RoundedCornerShape(23.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(false to "Джойстик", true to "Тачпад")
                                .forEach { (touchpad, title) ->
                                    val active = useTouchpad == touchpad
                                    Row(
                                        Modifier.clip(RoundedCornerShape(19.dp))
                                            .background(if (active) Brush.verticalGradient(
                                                listOf(Color(0xFFE44459), Color(0xFFB21C34), Color(0xFF841127))
                                            ) else Brush.verticalGradient(
                                                listOf(Color.Transparent, Color.Transparent)
                                            ))
                                            .livePress {
                                                if (useTouchpad != touchpad) feedback()
                                                useTouchpad = touchpad
                                            }
                                            .padding(horizontal = 13.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            if (touchpad) Icons.Default.TouchApp else Icons.Default.Gamepad,
                                            title, Modifier.size(19.dp),
                                            tint = if (active) White else SoftText
                                        )
                                        Text(title, color = if (active) White else SoftText,
                                            fontSize = 13.sp, fontWeight = if (active)
                                                FontWeight.SemiBold else FontWeight.Normal)
                                    }
                                }
                        }
                        if (useTouchpad && pointerAvailable && !state.pointerConfirmed) {
                            TextButton(onClick = vm::confirmLgPointerWorks) {
                                Text("Курсор работает? Подтвердить", color = SoftText, fontSize = 12.sp)
                            }
                        }
                    }
                }

                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val rockerWidth = if (maxWidth < 325.dp) 58.dp else 66.dp
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(keyGap),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NeonRocker(
                            Modifier.width(rockerWidth),
                            "VOL", Icons.Default.Add, Icons.Default.Remove, rockerHeight,
                            { send(RemoteCommand.VOLUME_UP) },
                            { send(RemoteCommand.VOLUME_DOWN) }
                        )
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(keyGap)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(keyGap)
                            ) {
                                CompactActionKey(
                                    Icons.Default.ArrowBack, "Назад", Modifier.weight(1f), actionHeight
                                ) { send(RemoteCommand.BACK) }
                                CompactActionKey(
                                    Icons.Default.VolumeOff, "Звук", Modifier.weight(1f), actionHeight
                                ) { send(RemoteCommand.MUTE) }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(keyGap)
                            ) {
                                CompactActionKey(
                                    Icons.Default.Menu, "Меню", Modifier.weight(1f), actionHeight
                                ) { send(RemoteCommand.MENU) }
                                CompactActionKey(
                                    Icons.Default.ListAlt, "Гид", Modifier.weight(1f), actionHeight
                                ) { send(RemoteCommand.GUIDE) }
                            }
                        }
                        NeonRocker(
                            Modifier.width(rockerWidth),
                            "CH", Icons.Default.KeyboardArrowUp,
                            Icons.Default.KeyboardArrowDown, rockerHeight,
                            { send(RemoteCommand.CHANNEL_UP) },
                            { send(RemoteCommand.CHANNEL_DOWN) }
                        )
                    }
                }

            }
            if (state.mode == ControlMode.WIFI &&
                state.selected != null && state.selected?.isOnline != true
            ) {
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = vm::pairSelected) {
                    Icon(Icons.Default.Refresh, null, tint = SoftText)
                    Spacer(Modifier.width(6.dp))
                    Text("Повторить подключение", color = White, fontSize = 15.sp)
                }
            }
          }
          }
        }
    }

    if (keyboardOpen) {
        TvKeyboardSheet(state = state, vm = vm, onDismiss = { keyboardOpen = false })
    }

    if (showIrSettings && state.selectedIrProfile != null) {
        ModalBottomSheet(onDismissRequest = { showIrSettings = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF17171B), contentColor = White) {
            CurrentIrRemotePanel(state, vm, onClose = { showIrSettings = false })
        }
    }

    if (showAppSettings) {
        ModalBottomSheet(
            onDismissRequest = { showAppSettings = false },
            containerColor = Color(0xFF17171B),
            contentColor = White
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding()
                    .padding(horizontal = 22.dp, vertical = 14.dp)
            ) {
                Text("Настройки приложения", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
                Text("Версия $version", color = SoftText, fontSize = 12.sp)
                Spacer(Modifier.height(18.dp))
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Виброотклик", color = White, fontSize = 16.sp)
                        Spacer(Modifier.height(3.dp))
                        Text("Короткая вибрация при нажатии кнопок пульта", color = SoftText, fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = state.hapticEnabled,
                        onCheckedChange = vm::setHapticEnabled
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    if (state.showDevicePicker) {
        ModalBottomSheet(
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            onDismissRequest = vm::closePicker,
            containerColor = Color(0xFF17171B),
            contentColor = White
        ) {
            DevicePickerContent(state, vm)
        }
    }
}

@Composable
private fun BrandPowerMark() {
    Canvas(Modifier.size(29.dp)) {
        val width = 2.6.dp.toPx()
        drawArc(
            color = Red, startAngle = 205f, sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(size.width * .08f, size.height * .01f),
            size = Size(size.width * .84f, size.height * .41f),
            style = Stroke(width = width, cap = StrokeCap.Round)
        )
        drawArc(
            color = Red, startAngle = -46f, sweepAngle = 272f,
            useCenter = false,
            topLeft = Offset(size.width * .14f, size.height * .27f),
            size = Size(size.width * .72f, size.height * .70f),
            style = Stroke(width = width, cap = StrokeCap.Round)
        )
        drawLine(
            color = Red, start = Offset(size.width * .50f, size.height * .32f),
            end = Offset(size.width * .50f, size.height * .67f),
            strokeWidth = width, cap = StrokeCap.Round
        )
    }
}

@Composable
private fun BrandHeaderAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        Modifier.size(43.dp)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(
                Color(0xFF26242B), Color(0xFF151419)
            )))
            .border(1.dp, Color(0xFF51404A), shape)
            .livePress(onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, label, modifier = Modifier.size(24.dp), tint = White)
    }
}

@Composable
private fun RemoteRoundKey(
    icon: ImageVector,
    contentDescription: String,
    isPower: Boolean,
    diameter: Dp,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(
            stiffness = androidx.compose.animation.core.Spring.StiffnessHigh
        ),
        label = "quick-key-press"
    )
    val shape = RoundedCornerShape(20.dp)
    val colors = when {
        isPower && pressed -> listOf(Color(0xFF9D192C), Color(0xFFBD1D38), Color(0xFF7C1024))
        isPower -> listOf(Color(0xFFFF6876), Color(0xFFDC2644), Color(0xFF92132A))
        pressed -> listOf(Color(0xFF1A1921), Color(0xFF2A1D26), Color(0xFF141219))
        else -> listOf(Color(0xFF504955), Color(0xFF2F2A35), Color(0xFF14141B))
    }
    Box(
        Modifier.size(diameter)
            .graphicsLayer {
                scaleX = 1f - press * .055f
                scaleY = 1f - press * .075f
                translationY = press * 3.dp.toPx()
            }
            .shadow(
                elevation = if (pressed) 1.dp else 6.dp,
                shape = shape,
                ambientColor = if (isPower) Color(0x1DC7243B) else Color(0x25000000),
                spotColor = if (isPower) Color(0x22E6263E) else Color(0x5B000000)
            )
            .clip(shape)
            .background(Brush.verticalGradient(colors))
            .background(Brush.radialGradient(
                listOf(Color(0x1FFFFFFF), Color.Transparent)
            ))
            .border(
                1.2.dp,
                Brush.verticalGradient(
                    if (isPower) listOf(Color(0xFFF999A2), Color(0xFFAE1934))
                    else listOf(Color(0xFF888392), Color(0xFF43313F), Color(0xFF5A2637))
                ),
                shape
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, tint = White, modifier = Modifier.size(27.dp))
    }
}

@Composable
private fun CompactActionKey(
    icon: ImageVector,
    title: String,
    modifier: Modifier,
    height: Dp,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val depth by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(
            stiffness = androidx.compose.animation.core.Spring.StiffnessHigh
        ),
        label = "small-key-depth"
    )
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.height(height)
            .graphicsLayer {
                scaleX = 1f - depth * .05f
                scaleY = 1f - depth * .065f
                translationY = depth * 3.dp.toPx()
            }
            .shadow(3.dp, shape, ambientColor = Color(0x15000000),
                spotColor = Color(0x26000000))
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (pressed) listOf(Color(0xFF191720), Color(0xFF3A202B), Color(0xFF151319))
                    else listOf(Color(0xFF514A56), Color(0xFF2B2731), Color(0xFF131319))
                )
            )
            .background(Brush.radialGradient(listOf(Color(0x13FFFFFF), Color.Transparent)))
            .border(1.dp, Brush.verticalGradient(
                if (pressed) listOf(Color(0xFF6B3A4B), Color(0xFF662334))
                else listOf(Color(0xFF8A838F), Color(0xFF3A313C), Color(0xFF663141))
            ), shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, title, Modifier.size(22.dp), tint = White)
        Spacer(Modifier.height(2.dp))
        Text(title, fontSize = 13.sp, color = White, maxLines = 1)
    }
}

@Composable
private fun NeonRocker(
    modifier: Modifier,
    title: String,
    topIcon: ImageVector,
    bottomIcon: ImageVector,
    height: Dp,
    onTop: () -> Unit,
    onBottom: () -> Unit
) {
    val shape = RoundedCornerShape(25.dp)
    Column(
        modifier.height(height)
            .shadow(4.dp, shape, ambientColor = Color(0x13000000),
                spotColor = Color(0x24000000))
            .clip(shape)
            .background(Brush.verticalGradient(
                listOf(Color(0xFF514A56), Color(0xFF282530), Color(0xFF131319))
            ))
            .background(Brush.radialGradient(listOf(Color(0x0FFFFFFF), Color.Transparent)))
            .border(1.dp, Brush.verticalGradient(listOf(
                Color(0xFF87808F), Color(0xFF39313B), Color(0xFF623242)
            )), shape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        RockerHalf(
            icon = topIcon,
            title = "$title +",
            modifier = Modifier.weight(1f),
            onClick = onTop
        )
        Text(
            title, color = White, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1
        )
        RockerHalf(
            icon = bottomIcon,
            title = "$title −",
            modifier = Modifier.weight(1f),
            onClick = onBottom
        )
    }
}

@Composable
private fun RockerHalf(icon: ImageVector, title: String, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val depth by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(
            stiffness = androidx.compose.animation.core.Spring.StiffnessHigh
        ),
        label = "rocker-press"
    )
    Box(
        modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = 1f - .04f * depth
                scaleY = 1f - .048f * depth
                translationY = 2.5.dp.toPx() * depth
            }
            .background(if (pressed) Brush.verticalGradient(
                listOf(Color(0xFF2D1A24), Color(0xFF51202E))
            ) else Brush.verticalGradient(
                listOf(Color.Transparent, Color.Transparent)
            ))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, title, tint = White, modifier = Modifier.size(30.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreRemoteKeys(onCommand: (RemoteCommand) -> Unit, feedback: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(
                Color(0xFF39303A), Color(0xFF201A22), Color(0xFF141118)
            )))
            .border(1.dp, Brush.verticalGradient(listOf(
                Color(0xFF7F6C78), Color(0xFF422935), Color(0xFF6B2F40)
            )), RoundedCornerShape(16.dp))
            .livePress { feedback(); expanded = true }
            .padding(vertical = 10.dp, horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Dialpad, "Открыть цифровую клавиатуру", tint = White)
        Spacer(Modifier.width(12.dp))
        Text(
            "Цифры и медиакнопки",
            color = White, fontSize = 15.sp, modifier = Modifier.weight(1f)
        )
        Icon(Icons.Default.KeyboardArrowDown, "Открыть медиакнопки", tint = SoftText)
    }
    if (expanded) {
        ModalBottomSheet(
            onDismissRequest = { expanded = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color(0xFF17171B),
            contentColor = White
        ) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Клавиатура пульта", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(15.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    RectKey("◀◀", Modifier.weight(1f)) { onCommand(RemoteCommand.REWIND) }
                    RectKey("▶/Ⅱ", Modifier.weight(1f)) { onCommand(RemoteCommand.PLAY_PAUSE) }
                    RectKey("▶▶", Modifier.weight(1f)) { onCommand(RemoteCommand.FAST_FORWARD) }
                }
                Spacer(Modifier.height(16.dp))
                val rows = listOf(
                    listOf("1" to RemoteCommand.NUMBER_1, "2" to RemoteCommand.NUMBER_2, "3" to RemoteCommand.NUMBER_3),
                    listOf("4" to RemoteCommand.NUMBER_4, "5" to RemoteCommand.NUMBER_5, "6" to RemoteCommand.NUMBER_6),
                    listOf("7" to RemoteCommand.NUMBER_7, "8" to RemoteCommand.NUMBER_8, "9" to RemoteCommand.NUMBER_9),
                    listOf("Гид" to RemoteCommand.GUIDE, "0" to RemoteCommand.NUMBER_0, "Инфо" to RemoteCommand.INFO)
                )
                rows.forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        row.forEach { (label, command) ->
                            RectKey(label, Modifier.weight(1f)) { onCommand(command) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun RectKey(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(47.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF332C36), Color(0xFF18161C))))
            .border(1.dp, Color(0xFF60404B), RoundedCornerShape(15.dp))
            .livePress(onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = White, fontWeight = FontWeight.Medium, fontSize = 16.sp)
    }
}

@Composable
private fun Modifier.livePress(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val depth by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = androidx.compose.animation.core.spring(
            stiffness = androidx.compose.animation.core.Spring.StiffnessHigh
        ),
        label = "remote-key-depth"
    )
    return this.graphicsLayer {
        scaleX = 1f - depth * .05f
        scaleY = 1f - depth * .065f
        translationY = depth * 2.8.dp.toPx()
    }.clickable(interactionSource = interaction, indication = null, onClick = onClick)
}
