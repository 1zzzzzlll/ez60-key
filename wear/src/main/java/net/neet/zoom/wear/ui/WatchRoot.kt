package net.neet.zoom.wear.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun WatchRoot(viewModel: WatchViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onStart() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.onStop() }
    val context = LocalContext.current
    val bluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.onBluetoothPermissionsChanged(hasWatchBluetoothPermissions(context))
    }
    LaunchedEffect(state.session != null) {
        if (state.session != null && !hasWatchBluetoothPermissions(context)) {
            bluetooth.launch(bluetoothPermissions())
        }
    }

    // 不接管返回手势的话，在设置页或主题色选择页上返回会直接退出应用。
    val overlayOpen = state.accentPickerOpen || state.settingsOpen
    BackHandler(enabled = overlayOpen) { viewModel.onBack() }

    val prompt = state.auth
    when {
        state.session == null -> LoginScreen(state, viewModel)
        prompt != null -> AuthScreen(prompt, state, viewModel)
        // 主题色选择页从设置页进入，设置页在状态下仍是打开的，所以要先判断主题色选择页。
        state.accentPickerOpen -> AccentPickerScreen(state, viewModel)
        state.settingsOpen -> SettingsScreen(state, viewModel) { enabled ->
            viewModel.setProximity(enabled)
            if (enabled && !hasWatchBluetoothPermissions(context)) bluetooth.launch(bluetoothPermissions())
        }
        else -> MainScreen(state, viewModel)
    }
}

internal fun bluetoothPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

internal fun hasWatchBluetoothPermissions(context: Context): Boolean =
    bluetoothPermissions().all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
