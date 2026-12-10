package net.neet.zoom.wear.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.neet.zoom.core.model.IovSignals
import net.neet.zoom.core.model.VehicleSnapshot
import javax.inject.Inject
import javax.inject.Singleton

interface StatusStore {
    fun read(): Pair<VehicleSnapshot, Long>?
    fun write(snapshot: VehicleSnapshot, updatedAt: Long)
    fun clear()
}

@Serializable
data class CachedStatus(
    val locked: Boolean = true,
    val airOn: Boolean = false,
    val airTemp: String = "",
    val trunkOpen: Boolean = false,
    val updatedAt: Long = 0L,
) {
    fun toSnapshot(): VehicleSnapshot = VehicleSnapshot(
        driverDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        trunk = if (trunkOpen) IovSignals.Door.OPEN else IovSignals.Door.CLOSE,
        airStatus = if (airOn) 1 else 0,
        airConditioningSetTemperature = airTemp,
    )

    companion object {
        fun from(vehicle: VehicleSnapshot, updatedAt: Long) = CachedStatus(
            locked = vehicle.doorsLocked,
            airOn = vehicle.airOn,
            airTemp = vehicle.airTempText,
            trunkOpen = vehicle.trunkOpen,
            updatedAt = updatedAt,
        )
    }
}

@Singleton
class FileStatusCache @Inject constructor(@ApplicationContext context: Context) : StatusStore {
    private val file = File(context.filesDir, "watch_status.json")
    private val json = Json { ignoreUnknownKeys = true }

    override fun read(): Pair<VehicleSnapshot, Long>? = runCatching {
        json.decodeFromString<CachedStatus>(file.readText())
    }.getOrNull()?.let { it.toSnapshot() to it.updatedAt }

    override fun write(snapshot: VehicleSnapshot, updatedAt: Long) {
        runCatching { file.writeText(json.encodeToString(CachedStatus.from(snapshot, updatedAt))) }
    }

    override fun clear() {
        runCatching { file.delete() }
    }
}
