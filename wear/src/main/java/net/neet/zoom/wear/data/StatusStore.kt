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
import net.neet.zoom.core.model.resolvedAirTemp
import net.neet.zoom.wear.tile.refreshCarTiles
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
    val sentry: Int = 0,
    val sentryLv: Int = 0,
    val cabinTemp: String = "",
) {
    fun toSnapshot(): VehicleSnapshot = VehicleSnapshot(
        driverDoorLock = if (locked) IovSignals.DoorLock.LOCKED else IovSignals.DoorLock.UNLOCKED,
        trunk = if (trunkOpen) IovSignals.Door.OPEN else IovSignals.Door.CLOSE,
        airStatus = if (airOn) 1 else 0,
        airConditioningSetTemperature = airTemp,
        sentry = sentry,
        sentryLv = sentryLv,
        vehicleTemperature = cabinTemp,
    )

    companion object {
        fun from(vehicle: VehicleSnapshot, updatedAt: Long) = CachedStatus(
            locked = vehicle.doorsLocked,
            airOn = vehicle.airOn,
            airTemp = vehicle.airTempText,
            trunkOpen = vehicle.trunkOpen,
            updatedAt = updatedAt,
            sentry = vehicle.sentry,
            sentryLv = vehicle.sentryLv,
            cabinTemp = vehicle.vehicleTemperature,
        )
    }
}

@Singleton
class FileStatusCache @Inject constructor(@ApplicationContext private val context: Context) : StatusStore {
    private val file = File(context.filesDir, "watch_status.json")
    private val json = Json { ignoreUnknownKeys = true }
    private var cached = runCatching { json.decodeFromString<CachedStatus>(file.readText()) }.getOrNull()

    override fun read(): Pair<VehicleSnapshot, Long>? = cached?.let { it.toSnapshot() to it.updatedAt }

    override fun write(snapshot: VehicleSnapshot, updatedAt: Long) {
        val previous = cached
        val next = CachedStatus.from(snapshot, updatedAt)
        cached = next
        runCatching { file.writeText(json.encodeToString(next)) }
        if (previous == null || previous.locked != next.locked || previous.airOn != next.airOn ||
            previous.toSnapshot().resolvedAirTemp() != snapshot.resolvedAirTemp()
        ) {
            refreshCarTiles(context)
        }
    }

    override fun clear() {
        val changed = cached != null
        cached = null
        runCatching { file.delete() }
        if (changed) refreshCarTiles(context)
    }
}
