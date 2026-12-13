package net.neet.zoom.ui

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.neet.zoom.BuildConfig
import net.neet.zoom.MainActivity
import net.neet.zoom.core.model.AlertTarget
import net.neet.zoom.core.model.ControlCmd
import net.neet.zoom.core.model.ControlRequest
import net.neet.zoom.core.model.resolvedAirTemp
import net.neet.zoom.core.blekey.BleLinkState
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.designsystem.component.LocalZoomOverlay
import net.neet.zoom.core.designsystem.component.ZoomDialog
import net.neet.zoom.core.designsystem.component.ZoomListRow
import net.neet.zoom.core.designsystem.component.ZoomOverlayController
import net.neet.zoom.core.designsystem.component.ZoomOverlayLayer
import net.neet.zoom.core.designsystem.theme.ZoomEase
import net.neet.zoom.core.designsystem.theme.ZoomTheme
import net.neet.zoom.core.designsystem.theme.ZoomType
import net.neet.zoom.ui.appearance.AppearanceConsoleSheet
import net.neet.zoom.ui.appearance.QuickButtonsEditorSheet
import net.neet.zoom.ui.climate.ClimateScreen
import net.neet.zoom.ui.control.ControlAllScreen
import net.neet.zoom.ui.energy.EnergyScreen
import net.neet.zoom.ui.guard.GuardScreen
import net.neet.zoom.ui.home.HomeScreen
import net.neet.zoom.ui.login.LoginScreen
import net.neet.zoom.ui.login.LoginViewModel
import net.neet.zoom.ui.main.ZoomTabBar
import net.neet.zoom.ui.manual.ManualViewModel
import net.neet.zoom.ui.manual.ManualWebActivity
import net.neet.zoom.ui.manual.PdfScreen
import net.neet.zoom.ui.me.MeScreen
import net.neet.zoom.ui.memberday.MemberDayDetailScreen
import net.neet.zoom.ui.memberday.MemberDayDetailViewModel
import net.neet.zoom.ui.memberday.MemberDayListScreen
import net.neet.zoom.ui.memberday.MemberDayListViewModel
import net.neet.zoom.ui.misc.NotifyScreen
import net.neet.zoom.ui.nav.NavMotion
import net.neet.zoom.ui.nav.Route
import net.neet.zoom.ui.nav.Tab
import net.neet.zoom.ui.nav.ZoomNavigator
import net.neet.zoom.ui.nav.pageKey
import net.neet.zoom.ui.nav.zoomPageTransition
import net.neet.zoom.ui.ota.OtaScreen
import net.neet.zoom.ui.ota.OtaViewModel
import net.neet.zoom.ui.overlay.HudHost
import net.neet.zoom.ui.overlay.PinPad
import net.neet.zoom.ui.overlay.ToastHost
import net.neet.zoom.ui.overlay.ZoomSheet
import net.neet.zoom.ui.scene.SceneEditorScreen
import net.neet.zoom.ui.scene.SceneScreen
import net.neet.zoom.ui.settings.DiagViewModel
import net.neet.zoom.ui.settings.SettingsScreen
import net.neet.zoom.ui.trips.ReportScreen
import net.neet.zoom.ui.trips.TripsScreen
import net.neet.zoom.ui.update.AppUpdateDialog
import net.neet.zoom.ui.widget.WidgetPickerDialog
import net.neet.zoom.ui.util.MapNav

@Composable
fun ZoomRoot(
    appVm: AppViewModel = hiltViewModel(),
    loginVm: LoginViewModel = hiltViewModel(),
    openShortcut: String? = null,
    onConsumedShortcut: () -> Unit = {},
    pendingWidgetCmd: ControlRequest? = null,
    onConsumedWidgetCmd: () -> Unit = {},
) {
    val app by appVm.state.collectAsStateWithLifecycle()
    val login by loginVm.state.collectAsStateWithLifecycle()
    val nav = remember { ZoomNavigator() }
    val routeState = remember { mutableStateOf(nav.current) }
    nav.onChange = { routeState.value = nav.current }
    val loggedIn = app.session != null
    val context = LocalContext.current
    LaunchedEffect(loggedIn) {
        if (loggedIn && nav.current is Route.Login) nav.loginDone()
        if (!loggedIn && nav.current !is Route.Login) nav.logout()
        if (loggedIn) appVm.pokeMemberDay()
    }
    LaunchedEffect(openShortcut, loggedIn) {
        val action = openShortcut ?: return@LaunchedEffect
        if (!loggedIn) return@LaunchedEffect
        when (action) {
            MainActivity.SHORTCUT_MEMBER_DAY -> nav.go(Route.MemberDay)
            MainActivity.SHORTCUT_CLIMATE -> nav.go(Route.Climate)
            MainActivity.SHORTCUT_HOME -> nav.tab(Tab.Car)
            MainActivity.SHORTCUT_ENERGY -> nav.tab(Tab.Energy)
            MainActivity.SHORTCUT_GUARD -> {
                nav.tab(Tab.Car)
                nav.go(Route.Guard)
            }
            MainActivity.SHORTCUT_LOCK -> appVm.requestControl(ControlCmd.LockDoor)
            MainActivity.SHORTCUT_UNLOCK -> {
                val locked = context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
                if (locked) appVm.toast("请先解锁手机")
                else appVm.requestControl(ControlCmd.UnLockDoor)
            }
            MainActivity.SHORTCUT_SEARCH -> appVm.requestControl(ControlCmd.RemoteSearchCar)
        }
        onConsumedShortcut()
    }
    LaunchedEffect(pendingWidgetCmd, loggedIn) {
        val req = pendingWidgetCmd ?: return@LaunchedEffect
        if (!loggedIn) return@LaunchedEffect
        val km = context.getSystemService(KeyguardManager::class.java)
        if (km?.isDeviceLocked == true) {
            repeat(15) {
                if (km.isDeviceLocked != true) return@repeat
                delay(200)
            }
        }
        if (km?.isDeviceLocked == true) {
            appVm.toast("请先解锁手机")
        } else {
            appVm.requestControl(req.cmd, req.args)
        }
        onConsumedWidgetCmd()
    }
    val route: Route = when {
        !loggedIn -> Route.Login
        routeState.value is Route.Login -> Route.Main(Tab.Car)
        else -> routeState.value
    }

    ZoomTheme(
        appearance = app.appearance,
        loginLock = route is Route.Login,
    ) {
        val overlays = remember { ZoomOverlayController() }
        var widgetPicker by remember { mutableStateOf(false) }
        var lastMainTab by remember { mutableStateOf(Tab.Car) }
        val mainTab = (route as? Route.Main)?.tab
        SideEffect {
            if (mainTab != null) lastMainTab = mainTab
        }
        val overlayOpen = app.sheet != null || app.pinPending != null || widgetPicker || app.appUpdate.dialogOpen
        val onRootTab = route is Route.Main && route.tab == Tab.Car
        CompositionLocalProvider(LocalZoomOverlay provides overlays) {
        BackHandler(enabled = !overlayOpen && (nav.hasBack || (route is Route.Main && !onRootTab))) {
            when {
                nav.hasBack -> nav.back()
                route is Route.Main && route.tab != Tab.Car -> nav.tab(Tab.Car)
            }
        }
        Box(Modifier.fillMaxSize()) {
            val context = LocalContext.current
            val blePermissions = remember {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    arrayOf(
                        Manifest.permission.BLUETOOTH_SCAN,
                        Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                    )
                } else {
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.BLUETOOTH,
                        Manifest.permission.BLUETOOTH_ADMIN,
                    )
                }
            }
            val pileScanPending = remember { mutableStateOf(false) }
            val blePermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions(),
            ) { granted ->
                if (granted.values.all { it }) appVm.startDigitalKey()
                // 搜充电桩时弹的授权：授完直接接着搜，不用让用户再点一次。
                if (pileScanPending.value) {
                    pileScanPending.value = false
                    if (granted.values.all { it }) appVm.scanPile()
                }
            }
            val bleReady = {
                blePermissions.all {
                    ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                }
            }
            val notifyLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { }
            val bgLocationLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { }
            LaunchedEffect(loggedIn) {
                if (!loggedIn) {
                    appVm.stopDigitalKey()
                    return@LaunchedEffect
                }
                if (bleReady()) appVm.startDigitalKey()
                else blePermissionLauncher.launch(blePermissions)
                // 本地提醒要发通知，Android 13 起得先问一次。
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_START) {
                        appVm.pokeAppUpdate()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            DisposableEffect(lifecycleOwner, loggedIn) {
                if (!loggedIn) return@DisposableEffect onDispose { }
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_START) {
                        Diag.i("app", "foreground")
                        appVm.onForeground()
                        if (bleReady()) appVm.pokeDigitalKey()
                        appVm.pokeSign()
                        appVm.pokeMemberDay()
                    } else if (event == Lifecycle.Event.ON_STOP) {
                        Diag.i("app", "background")
                        appVm.onBackground()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            val resolvedAcTemp = app.vehicle.resolvedAirTemp()
            var syncedAcTemp by remember(resolvedAcTemp) { mutableIntStateOf(resolvedAcTemp) }
            AnimatedContent(
                targetState = route,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val tabs = initialState is Route.Main && targetState is Route.Main
                    zoomPageTransition(if (tabs) NavMotion.Tab else nav.motion)
                },
                contentKey = { it.pageKey() },
                label = "zoom-page",
            ) { r ->
            when (r) {
                Route.Login -> LoginScreen(
                    state = login,
                    themeMode = app.appearance.themeMode,
                    paint = app.appearance.paint,
                    onPhone = loginVm::onPhone,
                    onCode = loginVm::onCode,
                    onSend = { loginVm.sendSms { appVm.toast("验证码已发送") } },
                    onLogin = { loginVm.login { nav.loginDone(); appVm.toast("欢迎回来") } },
                    onTheme = appVm::setTheme,
                    onPaint = appVm::setPaint,
                    onOpenAppearance = { appVm.openSheet(SheetContent.Paint(0)) },
                )
                is Route.Main -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                        when (r.tab) {
                            Tab.Car -> HomeScreen(
                                session = app.session,
                                carNickname = app.carNickname,
                                vehicle = app.vehicle,
                                paint = app.appearance.paint,
                                ble = app.ble,
                                bleKeyReady = app.bleKeyReady,
                                bleRke = app.bleRke,
                                hud = app.hud,
                                pinOpen = app.pinPending != null,
                                appearance = app.appearance,
                                features = app.features,
                                hasAlerts = app.alerts.isNotEmpty(),
                                onSentry = { on ->
                                    appVm.requestControl(
                                        ControlCmd.SetSentryMode,
                                        mapOf("sts" to if (on) "1" else "0", "lv" to app.vehicle.sentryLv.toString()),
                                    )
                                },
                                onBell = { nav.go(Route.Notify) },
                                onAll = { nav.go(Route.ControlAll) },
                                onClimate = { nav.go(Route.Climate) },
                                onEnergy = { nav.tab(Tab.Energy) },
                                onGuard = { nav.go(Route.Guard) },
                                onHealth = { appVm.openSheet(SheetContent.Health) },
                                onCmd = appVm::requestControl,
                                onCmdArgs = appVm::requestControl,
                                onLockToggle = appVm::toggleLock,
                                onNav = {
                                    appVm.toast(
                                        MapNav.navigate(context, app.vehicle.lat, app.vehicle.lng, app.vehicle.address),
                                    )
                                },
                                onPaint = { appVm.openSheet(SheetContent.Paint(0)) },
                                onReorderModules = appVm::setHomeModules,
                                onReorderQuick = appVm::setQuickButtons,
                                onEditQuick = { appVm.openSheet(SheetContent.QuickEditor) },
                                acTemp = syncedAcTemp,
                                onAcTempChange = { syncedAcTemp = it },
                                refreshing = app.refreshing,
                                onRefresh = appVm::refreshNow,
                            )
                            Tab.Scene -> SceneScreen(
                                ble = app.ble,
                                sentryOn = app.vehicle.sentry == 1,
                                onGuard = { nav.go(Route.Guard) },
                                sceneRun = app.sceneRun,
                                onRunScene = appVm::runScene,
                                onCancelScene = appVm::cancelScene,
                                onToast = appVm::toast,
                                custom = app.customScenes,
                                onNewScene = { nav.go(Route.SceneEditor()) },
                                onEditScene = { nav.go(Route.SceneEditor(it)) },
                            )
                            Tab.Energy -> {
                                LaunchedEffect(Unit) { appVm.freshenTrips() }
                                EnergyScreen(
                                    vehicle = app.vehicle,
                                    features = app.features,
                                    pile = app.pile,
                                    onTrips = { nav.go(Route.Trips) },
                                    onReport = { nav.go(Route.Report) },
                                    onToggleChargeReserve = appVm::toggleChargeReserve,
                                    onSaveChargeWindow = appVm::saveChargeWindow,
                                    onToggleBatteryHeat = appVm::toggleBatteryHeat,
                                    onSaveHeatTime = appVm::saveHeatTime,
                                    onUnlockGun = appVm::unlockChargingGun,
                                    plan = app.chargePlan,
                                    onSavePlan = appVm::saveChargePlan,
                                    tripCount = app.trips.size,
                                    tripKm = app.trips.sumOf { it.km },
                                    liveTrip = app.liveTrip,
                                    onPilePin = appVm::setPilePin,
                                    onPileRemember = appVm::setPileRemember,
                                    onPilePhone = appVm::setPilePhone,
                                    onPileAutoStart = appVm::togglePileAutoStart,
                                    onPileScan = {
                                        val ok = blePermissions.all {
                                            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                                        }
                                        if (ok) appVm.scanPile() else {
                                            pileScanPending.value = true
                                            blePermissionLauncher.launch(blePermissions)
                                        }
                                    },
                                    onPileBind = appVm::bindPile,
                                    onPileToggle = appVm::togglePileCharge,
                                )
                            }
                            Tab.Me -> {
                                val manualVm: ManualViewModel = hiltViewModel()
                                MeScreen(
                                    session = app.session,
                                    paint = app.appearance.paint,
                                    sign = app.sign.kind,
                                    memberDayLine = app.memberDay.line,
                                    points = app.points,
                                    onPaint = { appVm.openSheet(SheetContent.Paint(0)) },
                                    onHealth = { appVm.openSheet(SheetContent.Health) },
                                    onManuals = {
                                        manualVm.openDrivingGuide(
                                            onPdf = { path, title -> nav.go(Route.Pdf(path, title)) },
                                            onWeb = { url, title -> ManualWebActivity.open(context, url, title) },
                                        )
                                    },
                                    onNotify = { nav.go(Route.Notify) },
                                    onSettings = { nav.go(Route.Settings) },
                                    onWidget = { widgetPicker = true },
                                    onOta = { nav.go(Route.Ota) },
                                    onMemberDay = { nav.go(Route.MemberDay) },
                                    updateTag = app.appUpdate.available?.tagName.orEmpty(),
                                    onOpenUpdate = appVm::openAppUpdateDialog,
                                )
                            }
                        }
                }
                else -> Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    when (r) {
                        Route.Climate -> ClimateScreen(
                            vehicle = app.vehicle,
                            onBack = nav::back,
                            syncedTemp = syncedAcTemp,
                            onTempChange = { syncedAcTemp = it },
                        ) { cmd, args ->
                            appVm.requestControl(cmd, args)
                        }
                        Route.ControlAll -> ControlAllScreen(
                            onBack = nav::back,
                            vehicle = app.vehicle,
                            bleRke = app.bleRke,
                            features = app.features,
                            washMode = app.washMode,
                            onCmd = appVm::requestControl,
                            onToggleLock = appVm::toggleLock,
                            onWashMode = appVm::setWashMode,
                        )
                        Route.Guard -> GuardScreen(
                            vehicle = app.vehicle,
                            onBack = nav::back,
                            onCmd = appVm::requestControl,
                            onSentryAuto = appVm::setSentryAuto,
                            onSentryLv = appVm::setSentryLv,
                            onSentry = { on ->
                                appVm.requestControl(
                                    ControlCmd.SetSentryMode,
                                    mapOf("sts" to if (on) "1" else "0", "lv" to app.vehicle.sentryLv.toString()),
                                )
                            },
                        )
                        Route.Settings -> {
                            val diagVm: DiagViewModel = hiltViewModel()
                            val diagHint by diagVm.hint.collectAsStateWithLifecycle()
                            LaunchedEffect(Unit) { diagVm.refresh() }
                            SettingsScreen(
                                mode = app.appearance.themeMode,
                                paint = app.appearance.paint,
                                techTheme = app.appearance.techTheme,
                                cornerStyle = app.appearance.cornerStyle,
                                iconScale = app.appearance.iconScale,
                                launcherIcon = app.appearance.launcherIcon,
                                session = app.session,
                                carNickname = app.carNickname,
                                vehicles = app.vehicles,
                                vehiclesLoading = app.vehiclesLoading,
                                switchingVin = app.switchingVin,
                                bleKeyReady = app.bleKeyReady,
                                bleKeyMac = app.bleKeyMac,
                                ble = app.ble,
                                bleOfflineLeft = app.bleOfflineLeft,
                                bleRssi = app.bleRssi,
                                autoKeyEnabled = app.autoKeyEnabled,
                                onBack = nav::back,
                                onTheme = appVm::setTheme,
                                onPaint = appVm::setPaint,
                                onLauncher = appVm::setLauncherIcon,
                                onOpenConsole = { appVm.openSheet(SheetContent.Paint(0)) },
                                onCarNickname = appVm::setCarNickname,
                                onLoadVehicles = appVm::loadVehicles,
                                onSwitchVehicle = appVm::switchVehicle,
                                onRetryKey = {
                                    if (bleReady()) appVm.retryDigitalKey() else blePermissionLauncher.launch(blePermissions)
                                },
                                onSetAutoKey = { on ->
                                    if (on && !bleReady()) blePermissionLauncher.launch(blePermissions)
                                    if (on && bleReady() &&
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                    }
                                    appVm.setAutoKeyEnabled(on)
                                },
                                onRequestBackgroundLocation = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                    }
                                },
                                onLogout = { appVm.logout(); nav.logout() },
                                diagHint = diagHint,
                                onShareDiag = { diagVm.share(context) },
                                onClearDiag = diagVm::clear,
                                appUpdate = app.appUpdate,
                                onCheckUpdate = appVm::openAppUpdateDialog,
                                watchSyncing = app.watchSyncing,
                                onSyncToWatch = appVm::syncSessionToWatch,
                            )
                        }
                        Route.Notify -> NotifyScreen(
                            alerts = app.alerts,
                            rules = app.alertRules,
                            onBack = nav::back,
                            onToggleRule = appVm::setAlertRule,
                            onClear = appVm::clearAlerts,
                            onOpen = { target ->
                                when (target) {
                                    AlertTarget.Home -> nav.tab(Tab.Car)
                                    AlertTarget.Energy -> nav.tab(Tab.Energy)
                                    AlertTarget.Guard -> nav.go(Route.Guard)
                                }
                            },
                            memberDayNotify = app.memberDayNotify,
                            onMemberDayNotify = appVm::setMemberDayNotify,
                        )
                        Route.Trips -> {
                            LaunchedEffect(Unit) { appVm.freshenTrips() }
                            TripsScreen(
                                trips = app.trips,
                                batteryKwh = app.chargePlan.batteryKwh,
                                onBack = nav::back,
                                onClear = appVm::clearTrips,
                                liveTrip = app.liveTrip,
                            )
                        }
                        Route.Ota -> {
                            val otaVm: OtaViewModel = hiltViewModel()
                            val ota by otaVm.state.collectAsStateWithLifecycle()
                            LaunchedEffect(Unit) { otaVm.load() }
                            OtaScreen(
                                ota = ota.ota,
                                loading = ota.loading,
                                onBack = nav::back,
                                onRefresh = otaVm::load,
                            )
                        }
                        is Route.Pdf -> PdfScreen(r.path, r.title, nav::back)
                        Route.Report -> {
                            LaunchedEffect(Unit) { appVm.freshenTrips() }
                            ReportScreen(
                                trips = app.trips,
                                batteryKwh = app.chargePlan.batteryKwh,
                                noteSeen = app.reportNoteSeen,
                                onDismissNote = appVm::dismissReportNote,
                                onBack = nav::back,
                            )
                        }
                        Route.MemberDay -> {
                            val listVm: MemberDayListViewModel = hiltViewModel()
                            val list by listVm.state.collectAsStateWithLifecycle()
                            MemberDayListScreen(
                                state = list,
                                onBack = nav::back,
                                onOpen = { nav.go(Route.MemberDayDetail(it)) },
                                onRetry = listVm::refresh,
                            )
                        }
                        is Route.MemberDayDetail -> {
                            val detailVm: MemberDayDetailViewModel = hiltViewModel(key = r.activityId)
                            val detail by detailVm.state.collectAsStateWithLifecycle()
                            MemberDayDetailScreen(
                                id = r.activityId,
                                state = detail,
                                onBind = detailVm::bind,
                                onBack = nav::back,
                                onField = detailVm::onField,
                                onEnroll = detailVm::enroll,
                                onDismissCalendar = detailVm::dismissCalendar,
                                onToast = appVm::toast,
                            )
                        }
                        is Route.SceneEditor -> SceneEditorScreen(
                            initial = r.sceneId.takeIf { it.isNotBlank() }?.let(appVm::customScene),
                            features = app.features,
                            vehicle = app.vehicle,
                            onBack = nav::back,
                            onSave = {
                                appVm.saveCustomScene(it)
                                nav.back()
                            },
                            onDelete = {
                                appVm.deleteCustomScene(it)
                                nav.back()
                            },
                            onToast = appVm::toast,
                        )
                        else -> Unit
                    }
                }
            }
            }

            AnimatedVisibility(
                visible = mainTab != null,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(200, easing = ZoomEase)) +
                    slideInVertically(tween(240, easing = ZoomEase)) { it / 3 },
                exit = fadeOut(tween(140, easing = ZoomEase)) +
                    slideOutVertically(tween(180, easing = ZoomEase)) { it / 3 },
            ) {
                ZoomTabBar(lastMainTab, nav::tab)
            }

            HudHost(app.hud, aboveTabs = mainTab != null, modifier = Modifier.align(Alignment.BottomCenter))
            ToastHost(app.toasts)
            app.sheet?.let { sheet ->
                when (sheet) {
                    is SheetContent.Paint -> AppearanceConsoleSheet(
                        appearance = app.appearance,
                        initialTab = sheet.initialTab,
                        onTheme = appVm::setTheme,
                        onTechTheme = appVm::setTechTheme,
                        onTechIntensity = appVm::setTechIntensity,
                        onUiScale = appVm::setUiScale,
                        onFontScale = appVm::setFontScale,
                        onIconScale = appVm::setIconScale,
                        onCorner = appVm::setCornerStyle,
                        onPaint = appVm::setPaint,
                        onLauncher = appVm::setLauncherIcon,
                        onReset = appVm::resetAppearanceDefaults,
                        onDismiss = appVm::closeSheet,
                    )
                    SheetContent.QuickEditor -> QuickButtonsEditorSheet(
                        buttons = app.appearance.quickButtons,
                        features = app.features,
                        onSave = appVm::setQuickButtons,
                        onDismiss = appVm::closeSheet,
                    )
                    SheetContent.Health -> ZoomSheet(
                        content = sheet,
                        vehicle = app.vehicle,
                        paint = app.appearance.paint,
                        onDismiss = appVm::closeSheet,
                        onPaint = { appVm.setPaint(it); appVm.closeSheet() },
                    )
                }
            }
            app.pinPending?.let {
                PinPad(
                    title = app.pinTitle,
                    sub = app.pinSub,
                    onConfirm = { appVm.confirmPin(it) },
                    onDismiss = appVm::dismissPin,
                    onResend = if (app.authIsSms) appVm::resendSms else null,
                    isSms = app.authIsSms,
                    verifying = app.pinVerifying,
                    errorText = app.pinError,
                    resendCooldownSec = app.smsCooldownSec,
                    resetKey = app.pinResetSeq,
                )
            }
            if (widgetPicker) {
                WidgetPickerDialog(
                    buttons = app.appearance.widgetButtons,
                    features = app.features,
                    onSaveButtons = appVm::setWidgetButtons,
                    onDismiss = { widgetPicker = false },
                )
            }
            if (app.appUpdate.dialogOpen && app.appUpdate.available != null) {
                AppUpdateDialog(
                    state = app.appUpdate,
                    currentVersion = BuildConfig.VERSION_NAME,
                    onConfirm = appVm::startOrInstallAppUpdate,
                    onDismiss = appVm::dismissAppUpdateDialog,
                    onCancelDownload = appVm::cancelAppUpdateDownload,
                    onIgnore = appVm::ignoreCurrentAppUpdate,
                )
            }
            ZoomOverlayLayer(overlays)
        }
        }
    }
}
