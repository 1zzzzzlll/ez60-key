package net.neet.zoom.core.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.friendlyMessage
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Silent classic-Bluetooth PIN pairing.
 *
 * Correct flow on modern Android / HyperOS:
 * 1. Register high-priority receiver for ACTION_PAIRING_REQUEST (ordered broadcast)
 * 2. createBond()
 * 3. On PAIRING_REQUEST: setPin(pin) + abortBroadcast() to suppress system UI
 * 4. Wait ACTION_BOND_STATE_CHANGED / poll bondState
 *
 * Calling setPin only before createBond is often ignored; the system still shows
 * its own pairing dialog unless PAIRING_REQUEST is intercepted.
 */
class BluetoothPairHelper(
    private val context: Context,
) {
    fun interface Callback {
        fun onResult(result: Result)
    }

    sealed class Result {
        data class AlreadyBonded(val device: BluetoothDevice) : Result()
        data class Success(val device: BluetoothDevice) : Result()
        data class Failed(val device: BluetoothDevice, val reason: String) : Result()
        data class Timeout(val device: BluetoothDevice) : Result()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null
    private var timeoutRunnable: Runnable? = null
    private var pollRunnable: Runnable? = null
    private var pairingDevice: BluetoothDevice? = null
    private var pairingAddress: String? = null
    private var pendingPin: String? = null
    private var callback: Callback? = null
    private var inProgress: Boolean = false
    private var sawBonding: Boolean = false
    private var pinInjected: Boolean = false

    val isPairing: Boolean
        get() = inProgress

    @SuppressLint("MissingPermission")
    fun pair(device: BluetoothDevice, pin: String, callback: Callback) {
        if (inProgress) {
            callback.onResult(Result.Failed(device, "已有配对进行中"))
            return
        }

        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            callback.onResult(Result.AlreadyBonded(device))
            return
        }

        this.callback = callback
        this.pairingDevice = device
        this.pairingAddress = device.address
        this.pendingPin = pin.takeIf { it.isNotBlank() }
        this.inProgress = true
        this.sawBonding = device.bondState == BluetoothDevice.BOND_BONDING
        this.pinInjected = false

        // Receiver MUST be registered before createBond so we can catch PAIRING_REQUEST.
        registerReceiver()
        scheduleTimeout(device)
        startBondPolling(device)

        try {
            val pinToUse = pendingPin
            if (!pinToUse.isNullOrEmpty()) {
                // Pre-set pin as a best-effort hint; decisive injection is in PAIRING_REQUEST.
                val preSet = setPinBytes(device, pinToUse)
                Diag.i(TAG, "pre-setPin(len=${pinToUse.length}) => $preSet for ${Diag.mac(device.address)}")
            } else {
                Diag.i(TAG, "pair without PIN for ${Diag.mac(device.address)}")
            }

            val bondStarted = device.createBond()
            Diag.i(TAG, "createBond() => $bondStarted for ${Diag.mac(device.address)}")

            if (!bondStarted) {
                mainHandler.postDelayed({
                    if (!inProgress || pairingAddress != device.address) return@postDelayed
                    when (device.bondState) {
                        BluetoothDevice.BOND_BONDED -> finish(Result.Success(device))
                        BluetoothDevice.BOND_BONDING -> sawBonding = true
                        else -> finish(Result.Failed(device, "createBond 失败"))
                    }
                }, 400L)
            }
        } catch (t: Throwable) {
            Diag.e(TAG, "pair failed", t)
            finish(Result.Failed(device, friendlyMessage(t, fallback = "配对失败")))
        }
    }

    fun cancel() {
        cleanup()
    }

    private fun scheduleTimeout(device: BluetoothDevice) {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            if (inProgress && pairingAddress == device.address) {
                finish(Result.Timeout(device))
            }
        }
        timeoutRunnable = runnable
        mainHandler.postDelayed(runnable, PAIR_TIMEOUT_MS)
    }

    @SuppressLint("MissingPermission")
    private fun startBondPolling(device: BluetoothDevice) {
        pollRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = object : Runnable {
            override fun run() {
                if (!inProgress || pairingAddress != device.address) return
                when (device.bondState) {
                    BluetoothDevice.BOND_BONDED -> finish(Result.Success(device))
                    BluetoothDevice.BOND_BONDING -> {
                        sawBonding = true
                        mainHandler.postDelayed(this, POLL_INTERVAL_MS)
                    }
                    BluetoothDevice.BOND_NONE -> {
                        if (sawBonding) {
                            val reason = if (pendingPin.isNullOrEmpty()) {
                                "配对被拒绝（可尝试填写 PIN）"
                            } else {
                                "配对被拒绝或 PIN 错误"
                            }
                            finish(Result.Failed(device, reason))
                        } else {
                            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
                        }
                    }
                    else -> mainHandler.postDelayed(this, POLL_INTERVAL_MS)
                }
            }
        }
        pollRunnable = runnable
        mainHandler.postDelayed(runnable, POLL_INTERVAL_MS)
    }

    private fun registerReceiver() {
        if (receiver != null) return
        val bondReceiver = object : BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothDevice.ACTION_PAIRING_REQUEST -> onPairingRequest(this, intent)
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> onBondStateChanged(intent)
                    ACTION_PAIRING_CANCEL -> onPairingCancel(intent)
                }
            }
        }
        receiver = bondReceiver
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(ACTION_PAIRING_CANCEL)
            // Higher than system Settings so we receive the ordered broadcast first.
            priority = IntentFilter.SYSTEM_HIGH_PRIORITY
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(bondReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(bondReceiver, filter)
        }
    }

    @SuppressLint("MissingPermission")
    private fun onPairingRequest(receiver: BroadcastReceiver, intent: Intent) {
        val device = intent.bluetoothDeviceExtra() ?: return
        if (device.address != pairingAddress) {
            Diag.i(TAG, "PAIRING_REQUEST for other device ${Diag.mac(device.address)}, ignore")
            return
        }

        val variant = intent.getIntExtra(
            BluetoothDevice.EXTRA_PAIRING_VARIANT,
            BluetoothDevice.ERROR,
        )
        val pin = pendingPin
        Diag.i(
            TAG,
            "PAIRING_REQUEST addr=${Diag.mac(device.address)} variant=${pairingVariantName(variant)} pinReady=${!pin.isNullOrEmpty()}",
        )

        try {
            when (variant) {
                BluetoothDevice.PAIRING_VARIANT_PIN,
                PAIRING_VARIANT_PIN_16_DIGITS,
                -> {
                    if (pin.isNullOrEmpty()) {
                        Diag.w(TAG, "device requires PIN but none provided")
                        if (receiver.isOrderedBroadcast) {
                            receiver.abortBroadcast()
                        }
                        finish(Result.Failed(device, "该设备需要 PIN，请重新配对并填写"))
                        return
                    }
                    val ok = setPinBytes(device, pin)
                    pinInjected = ok || pinInjected
                    Diag.i(TAG, "PAIRING_REQUEST setPin => $ok")
                    if (receiver.isOrderedBroadcast) {
                        receiver.abortBroadcast()
                        Diag.i(TAG, "abortBroadcast() done")
                    }
                }

                BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION,
                PAIRING_VARIANT_CONSENT,
                -> {
                    val confirmed = runCatching {
                        device.setPairingConfirmation(true)
                    }.getOrDefault(false)
                    Diag.i(TAG, "setPairingConfirmation(true) => $confirmed")
                    if (receiver.isOrderedBroadcast) {
                        receiver.abortBroadcast()
                        Diag.i(TAG, "abortBroadcast() after confirmation")
                    }
                }

                else -> {
                    if (!pin.isNullOrEmpty()) {
                        val ok = setPinBytes(device, pin)
                        pinInjected = ok || pinInjected
                        Diag.w(TAG, "unexpected variant=$variant, tried setPin => $ok")
                    } else {
                        val confirmed = runCatching {
                            device.setPairingConfirmation(true)
                        }.getOrDefault(false)
                        Diag.w(TAG, "unexpected variant=$variant, confirm => $confirmed")
                    }
                    if (receiver.isOrderedBroadcast) {
                        receiver.abortBroadcast()
                    }
                }
            }
        } catch (t: Throwable) {
            Diag.e(TAG, "handle PAIRING_REQUEST failed", t)
        }
    }

    @SuppressLint("MissingPermission")
    private fun onBondStateChanged(intent: Intent) {
        val device = intent.bluetoothDeviceExtra() ?: return
        if (device.address != pairingAddress) return

        val state = intent.getIntExtra(
            BluetoothDevice.EXTRA_BOND_STATE,
            BluetoothDevice.ERROR,
        )
        val prev = intent.getIntExtra(
            BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE,
            BluetoothDevice.ERROR,
        )
        Diag.i(
            TAG,
            "bond state ${Diag.mac(device.address)}: ${bondStateName(prev)} -> ${bondStateName(state)} pinInjected=$pinInjected",
        )

        when (state) {
            BluetoothDevice.BOND_BONDED -> finish(Result.Success(device))
            BluetoothDevice.BOND_BONDING -> sawBonding = true
            BluetoothDevice.BOND_NONE -> {
                if (inProgress) {
                    val reason = when {
                        prev == BluetoothDevice.BOND_BONDING || sawBonding ->
                            when {
                                pinInjected -> "配对失败（PIN 可能不正确）"
                                pendingPin.isNullOrEmpty() ->
                                    "配对失败（无 PIN 模式未成功，可尝试填写 PIN）"
                                else -> "配对失败（系统弹窗未拦截或 PIN 未注入）"
                            }
                        else -> "配对未完成"
                    }
                    finish(Result.Failed(device, reason))
                }
            }
        }
    }

    private fun onPairingCancel(intent: Intent) {
        val device = intent.bluetoothDeviceExtra() ?: return
        if (device.address != pairingAddress) return
        Diag.i(TAG, "PAIRING_CANCEL for ${Diag.mac(device.address)}")
        finish(Result.Failed(device, "配对已取消"))
    }

    private fun finish(result: Result) {
        if (!inProgress) return
        val cb = callback
        cleanup()
        cb?.onResult(result)
    }

    private fun cleanup() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
        pollRunnable?.let { mainHandler.removeCallbacks(it) }
        pollRunnable = null
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        receiver = null
        pairingDevice = null
        pairingAddress = null
        pendingPin = null
        inProgress = false
        sawBonding = false
        pinInjected = false
        callback = null
    }

    @SuppressLint("MissingPermission")
    private fun setPinBytes(device: BluetoothDevice, pin: String): Boolean {
        // Try UTF-8 first, then US-ASCII — some stacks are picky about encoding.
        val encodings = listOf(StandardCharsets.UTF_8, Charset.forName("US-ASCII"))
        for (charset in encodings) {
            val ok = runCatching {
                device.setPin(pin.toByteArray(charset))
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    private fun Intent.bluetoothDeviceExtra(): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    private fun bondStateName(state: Int): String = when (state) {
        BluetoothDevice.BOND_NONE -> "NONE"
        BluetoothDevice.BOND_BONDING -> "BONDING"
        BluetoothDevice.BOND_BONDED -> "BONDED"
        BluetoothDevice.ERROR -> "ERROR"
        else -> state.toString()
    }

    private fun pairingVariantName(variant: Int): String = when (variant) {
        BluetoothDevice.PAIRING_VARIANT_PIN -> "PIN"
        PAIRING_VARIANT_PIN_16_DIGITS -> "PIN_16"
        BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION -> "PASSKEY_CONFIRMATION"
        PAIRING_VARIANT_CONSENT -> "CONSENT"
        PAIRING_VARIANT_DISPLAY_PASSKEY -> "DISPLAY_PASSKEY"
        PAIRING_VARIANT_DISPLAY_PIN -> "DISPLAY_PIN"
        BluetoothDevice.ERROR -> "ERROR"
        else -> variant.toString()
    }

    companion object {
        private const val TAG = "bt"
        private const val PAIR_TIMEOUT_MS = 30_000L
        private const val POLL_INTERVAL_MS = 800L

        // Hidden / API-level-dependent pairing variant constants.
        private const val PAIRING_VARIANT_CONSENT = 3
        private const val PAIRING_VARIANT_DISPLAY_PASSKEY = 4
        private const val PAIRING_VARIANT_DISPLAY_PIN = 5
        private const val PAIRING_VARIANT_PIN_16_DIGITS = 7

        private const val ACTION_PAIRING_CANCEL =
            "android.bluetooth.device.action.PAIRING_CANCEL"
    }
}
