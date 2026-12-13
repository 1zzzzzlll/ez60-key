package net.neet.zoom.core.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import net.neet.zoom.core.common.Diag
import net.neet.zoom.core.common.friendlyMessage

/**
 * 均悦充家充桩的蓝牙链路：连上、找到 FFFF 服务下的 FF02 特征、打开通知，然后一问一答。
 *
 * 用完就断开。桩只在下发指令的那几秒需要这条链路，平时占着只会耗电。
 */
@SuppressLint("MissingPermission")
class PileBleLink(private val context: Context) {

    suspend fun connect(address: String): Result<PileSession> {
        val adapter = runCatching {
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        }.getOrNull() ?: return Result.failure(IllegalStateException("本机不支持蓝牙"))
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) {
            return Result.failure(IllegalStateException("请先打开手机蓝牙"))
        }
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
            ?: return Result.failure(IllegalStateException("充电桩蓝牙地址无效"))
        val link = Link()
        val gatt = runCatching {
            device.connectGatt(context, false, link, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull() ?: return Result.failure(IllegalStateException("无法发起蓝牙连接"))

        val result = runCatching { open(gatt, link) }.getOrElse {
            Result.failure(IllegalStateException(friendlyMessage(it, fallback = "连接充电桩失败")))
        }
        result.onFailure {
            Diag.w(TAG, "open failed: ${it.message}")
            link.close()
            runCatching { gatt.close() }
        }
        Diag.i(TAG, "open ${if (result.isSuccess) "ok" else "failed"} mtu=${link.mtuValue}")
        return result
    }

    private suspend fun open(gatt: BluetoothGatt, link: Link): Result<PileSession> {
        val status = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { link.connected.await() }
            ?: return Result.failure(IllegalStateException("连接充电桩超时，请靠近充电桩后重试"))
        if (status != BluetoothGatt.GATT_SUCCESS) {
            return Result.failure(IllegalStateException("连接充电桩失败（status=$status）"))
        }
        if (!runCatching { gatt.discoverServices() }.getOrDefault(false) ||
            withTimeoutOrNull(DISCOVER_TIMEOUT_MS) { link.services.await() } != BluetoothGatt.GATT_SUCCESS
        ) {
            return Result.failure(IllegalStateException("未找到充电桩的蓝牙服务"))
        }
        // 均悦充会把 MTU 谈到 512，让指令一帧发完；谈不下来就分段写。
        if (runCatching { gatt.requestMtu(MTU_REQUEST) }.getOrDefault(false)) {
            withTimeoutOrNull(MTU_TIMEOUT_MS) { link.mtu.await() }
        }
        val service = gatt.services.orEmpty()
            .firstOrNull { it.uuid.toString().startsWith("0000ffff", ignoreCase = true) }
            ?: return Result.failure(IllegalStateException("未找到充电桩的蓝牙服务"))
        val characteristics = service.characteristics.orEmpty()
        val notify = characteristics.firstOrNull {
            it.uuid.toString().contains("ff02", ignoreCase = true) &&
                it.properties and (PROPERTY_NOTIFY or PROPERTY_INDICATE) != 0
        }
        val write = characteristics.firstOrNull {
            it.uuid.toString().contains("ff02", ignoreCase = true) &&
                it.properties and (PROPERTY_WRITE or PROPERTY_WRITE_NO_RESPONSE) != 0
        }
        if (notify == null || write == null) {
            Diag.w(
                TAG,
                "characteristics missing: " + characteristics.joinToString(",") { "${it.uuid}[p=${it.properties}]" },
            )
            return Result.failure(IllegalStateException("未找到充电桩的读写特征"))
        }
        Diag.i(
            TAG,
            "service=${service.uuid.short()} chars=" +
                characteristics.joinToString(",") { "${it.uuid.short()}[p=${it.properties}]" },
        )
        gatt.setCharacteristicNotification(notify, true)
        val cccd = notify.getDescriptor(CCCD_UUID)
            ?: return Result.failure(IllegalStateException("充电桩不支持蓝牙通知"))
        val enable = if (notify.properties and PROPERTY_INDICATE != 0) {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }
        val accepted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(cccd, enable) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = enable
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(cccd)
            }
        }.getOrDefault(false)
        if (!accepted ||
            withTimeoutOrNull(DESCRIPTOR_TIMEOUT_MS) { link.notifyOn.await() } != BluetoothGatt.GATT_SUCCESS
        ) {
            return Result.failure(IllegalStateException("开启充电桩通知失败"))
        }
        return Result.success(PileSession(gatt, link, write))
    }

    internal class Link : BluetoothGattCallback() {
        val connected = CompletableDeferred<Int>()
        val services = CompletableDeferred<Int>()
        val mtu = CompletableDeferred<Unit>()
        val notifyOn = CompletableDeferred<Int>()
        val replies = Channel<PileReply>(Channel.UNLIMITED)
        private val buffer = PileRxBuffer()

        @Volatile
        var mtuValue = DEFAULT_MTU
            private set

        @Volatile
        var writeGate: CompletableDeferred<Int>? = null

        fun close() {
            replies.close()
        }

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            Diag.i(TAG, "state status=$status newState=$newState")
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                connected.complete(status)
                return
            }
            connected.complete(if (status != BluetoothGatt.GATT_SUCCESS) status else DISCONNECTED)
            services.complete(BluetoothGatt.GATT_FAILURE)
            writeGate?.complete(BluetoothGatt.GATT_FAILURE)
            close()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            services.complete(status)
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            mtuValue = mtu
            this.mtu.complete(Unit)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            Diag.i(TAG, "descriptor ${descriptor.uuid.short()} status=$status")
            notifyOn.complete(status)
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            writeGate?.complete(status)
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            consume(characteristic, value)
        }

        @Deprecated("API 33 前的回调")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
            @Suppress("DEPRECATION")
            characteristic.value?.let { consume(characteristic, it) }
        }

        private fun consume(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            Diag.i(TAG, "rx ${characteristic.uuid.short()} ${value.hex()}")
            buffer.feed(value).forEach {
                Diag.i(TAG, "reply type=${"%04X".format(it.type)} payload=${it.payload.hex()}")
                replies.trySend(it)
            }
        }
    }

    private companion object {
        const val TAG = "pile"
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val DISCOVER_TIMEOUT_MS = 8_000L
        const val MTU_TIMEOUT_MS = 3_000L
        const val DESCRIPTOR_TIMEOUT_MS = 5_000L
        const val MTU_REQUEST = 512
        const val DEFAULT_MTU = 23
        const val ATT_HEADER_SIZE = 3
        const val DISCONNECTED = -1
        const val PROPERTY_NOTIFY = BluetoothGattCharacteristic.PROPERTY_NOTIFY
        const val PROPERTY_INDICATE = BluetoothGattCharacteristic.PROPERTY_INDICATE
        const val PROPERTY_WRITE = BluetoothGattCharacteristic.PROPERTY_WRITE
        const val PROPERTY_WRITE_NO_RESPONSE = BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}

/** 一条已经连通的充电桩链路。用完必须 [close]。 */
class PileSession internal constructor(
    private val gatt: BluetoothGatt,
    private val link: PileBleLink.Link,
    private val write: BluetoothGattCharacteristic,
) {
    private val chunkSize = (link.mtuValue - ATT_HEADER_SIZE).coerceAtLeast(20)
    private val writeType =
        if (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }

    /** 发一条指令，等桩回 `answerType`；桩顺带上报的其它帧交给 [onOther]。 */
    suspend fun request(
        frame: ByteArray,
        answerType: Int,
        onOther: (PileReply) -> Unit = {},
    ): Result<PileReply> {
        while (link.replies.tryReceive().isSuccess) Unit
        val chunks = frame.toList().chunked(chunkSize)
        Diag.i(
            TAG,
            "tx len=${frame.size} expect=${"%04X".format(answerType)} " +
                "write=$writeType chunk=$chunkSize chunks=${chunks.size}",
        )
        chunks.forEachIndexed { index, chunk ->
            val status = writeChunk(chunk.toByteArray())
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Diag.w(TAG, "tx failed status=$status size=${chunk.size}")
                return Result.failure(IllegalStateException("向充电桩发送指令失败"))
            }
            if (index < chunks.lastIndex) delay(CHUNK_GAP_MS)
        }
        val deadline = SystemClock.elapsedRealtime() + REPLY_TIMEOUT_MS
        while (true) {
            val wait = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1)
            val reply = withTimeoutOrNull(wait) { link.replies.receiveCatching() }
                ?: run {
                    Diag.w(TAG, "reply timeout expect=${"%04X".format(answerType)}")
                    return Result.failure(IllegalStateException("充电桩没有响应"))
                }
            val value = reply.getOrNull()
                ?: return Result.failure(IllegalStateException("蓝牙连接已断开"))
            if (value.type == answerType) return Result.success(value)
            onOther(value)
        }
    }

    fun close() {
        link.close()
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
    }

    private suspend fun writeChunk(bytes: ByteArray): Int {
        val gate = CompletableDeferred<Int>()
        link.writeGate = gate
        val accepted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(write, bytes, writeType) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                write.value = bytes
                @Suppress("DEPRECATION")
                write.writeType = writeType
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(write)
            }
        }.getOrDefault(false)
        if (!accepted) return BluetoothGatt.GATT_FAILURE
        return withTimeoutOrNull(WRITE_TIMEOUT_MS) { gate.await() } ?: BluetoothGatt.GATT_FAILURE
    }

    private companion object {
        const val TAG = "pile"
        const val REPLY_TIMEOUT_MS = 8_000L
        const val WRITE_TIMEOUT_MS = 5_000L
        const val CHUNK_GAP_MS = 40L
        const val ATT_HEADER_SIZE = 3
    }
}

private fun UUID.short(): String = toString().substring(4, 8)

private fun ByteArray.hex(): String = joinToString("") { "%02X".format(it) }
