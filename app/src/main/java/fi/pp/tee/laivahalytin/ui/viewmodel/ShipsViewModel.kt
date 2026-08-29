package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.asLiveData
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.AlertDisplayItem
import fi.pp.tee.laivahalytin.data.model.BlockedShip
import fi.pp.tee.laivahalytin.data.model.PortCall
import fi.pp.tee.laivahalytin.util.ShipMatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date
import java.util.concurrent.TimeUnit

private const val NEXT_ALERT_TICK_INTERVAL_MS = 60_000L

class ShipsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LaivahalytinApplication
    private val database = app.database
    private val portCallDao = database.portCallDao()
    private val portDao = database.portDao()
    private val portSettingsDao = database.portSettingsDao()
    private val blockedShipDao = database.blockedShipDao()
    private val portRepository = app.portRepository

    private val _shipsDisplayItems = MediatorLiveData<List<AlertDisplayItem>>()
    val shipsDisplayItems: LiveData<List<AlertDisplayItem>> = _shipsDisplayItems

    val isFetching: LiveData<Boolean> = portRepository.isFetchingPortCalls.asLiveData()

    // LiveData sources
    private val allPortCalls = portCallDao.getAllPortCalls()
    private val allPorts = portDao.getAllPorts()
    private val selectedPorts = portDao.getSelectedPorts()
    private val blockedShips = blockedShipDao.getAllBlockedShips()
    private val allPortSettings = portSettingsDao.getAllPortSettingsLive()

    // Drives recomputation of `isNextAlert` as wall-clock time crosses alert times,
    // even when no underlying DB row has changed.
    private val nextAlertTick = MutableLiveData<Long>(0L)

    init {
        // Combine past alerts and future potential alerts
        _shipsDisplayItems.addSource(allPortCalls) { combineSources() }
        _shipsDisplayItems.addSource(allPorts) { combineSources() }
        _shipsDisplayItems.addSource(selectedPorts) { combineSources() }
        _shipsDisplayItems.addSource(blockedShips) { combineSources() }
        _shipsDisplayItems.addSource(allPortSettings) { combineSources() }
        _shipsDisplayItems.addSource(nextAlertTick) { combineSources() }

        viewModelScope.launch {
            while (true) {
                delay(NEXT_ALERT_TICK_INTERVAL_MS)
                nextAlertTick.postValue(System.currentTimeMillis())
            }
        }
    }

    private fun combineSources() {
        val portCallsList = allPortCalls.value ?: emptyList()
        val portsList = allPorts.value ?: emptyList()
        val selectedPortsList = selectedPorts.value ?: emptyList()
        val blockedShipsList = blockedShips.value ?: emptyList()
        val blockedMmsiSet = blockedShipsList.map { it.mmsi }.filter { it > 0 }.toSet()
        val blockedImoSet = blockedShipsList.mapNotNull { it.imo }.filter { it > 0 }.toSet()

        viewModelScope.launch {
            // Time range: 24 hours ago to 24 hours in the future
            val timeRangeStart = Date(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(24))
            val timeRangeEnd = Date(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(24))

            val displayItems = mutableListOf<AlertDisplayItem>()
            val selectedPortIds = selectedPortsList.map { it.portId }.toSet()
            val portsMap = portsList.associateBy { it.portId }

            Log.d("ShipsViewModel", "Selected ports: $selectedPortIds")
            Log.d("ShipsViewModel", "Port calls count: ${portCallsList.size}")

            // Add past port activity (actual events) for selected ports
            val displayedPortCalls = portCallsList.filter { portCall ->
                selectedPortIds.contains(portCall.portId) && (portCall.actualTime
                    ?: portCall.estimatedTime)?.after(timeRangeStart) == true && (portCall.actualTime
                    ?: portCall.estimatedTime)?.before(timeRangeEnd) == true
            }
            Log.d(
                "ShipsViewModel",
                "Displayed port calls for selected ports: ${displayedPortCalls.size}"
            )

            for (portCall in displayedPortCalls) {
                val port = portsMap[portCall.portId]
                val eventTime = portCall.actualTime ?: portCall.estimatedTime

                if (eventTime != null) {
                    // Calculate the alert time on current settings
                    val calculatedAlertTime = calculateAlertTime(portCall)
                    
                    // Resolve previous and next port names and countries from IDs
                    val prevPort = portCall.prevPort?.let { portsMap[it] }
                    val nextPort = portCall.nextPort?.let { portsMap[it] }

                    displayItems.add(
                        AlertDisplayItem(
                            id = "${portCall.id}_${portCall.eventType}",
                            mmsi = portCall.mmsi,
                            imo = portCall.imoLloyds,
                            shipName = portCall.shipName,
                            portId = portCall.portId,
                            portName = port?.name ?: portCall.portId,
                            portCountry = port?.country,
                            eventType = portCall.eventType,
                            alertTime = calculatedAlertTime,
                            estimatedEventTime = portCall.estimatedTime,
                            actualEventTime = portCall.actualTime,
                            isBlocked = ShipMatching.isBlocked(
                                portCall.mmsi, portCall.imoLloyds, blockedMmsiSet, blockedImoSet
                            ),
                            prevPortId = portCall.prevPort,
                            prevPortName = prevPort?.name,
                            prevPortCountry = prevPort?.country,
                            nextPortId = portCall.nextPort,
                            nextPortName = nextPort?.name,
                            nextPortCountry = nextPort?.country
                        )
                    )
                }
            }

            // Log summary of what was added
            Log.d("ShipsViewModel", "Added items: ${displayItems.size}")

            // Sort by alert time
            val sortedItems = displayItems.sortedBy { it.alertTime ?: Date(0) }

            // Mark the soonest future alert so the adapter can highlight it without
            // relying on bind-time position lookups (DiffUtil sees the flag flip).
            val tickNow = Date()
            val nextIndex = sortedItems.indexOfFirst { it.alertTime?.after(tickNow) == true }
            val flagged = if (nextIndex >= 0) {
                sortedItems.mapIndexed { idx, item ->
                    if (idx == nextIndex) item.copy(isNextAlert = true) else item
                }
            } else {
                sortedItems
            }

            _shipsDisplayItems.postValue(flagged)
        }
    }

    private suspend fun calculateAlertTime(portCall: PortCall): Date? {
        return try {
            val settings = portSettingsDao.getPortSettings(portCall.portId)
            Log.d("ShipsViewModel", "Port settings for ${portCall.portId}: $settings")

            if (settings == null) {
                Log.d("ShipsViewModel", "No port settings found for ${portCall.portId}")
                return null
            }

            val eventTime = portCall.actualTime ?: portCall.estimatedTime
            Log.d("ShipsViewModel", "Event time for ${portCall.id}: $eventTime")

            if (eventTime == null) {
                Log.d("ShipsViewModel", "No event time for ${portCall.id}")
                return null
            }

            val offsetMillis = when (portCall.eventType) {
                "arrival" -> {
                    val hours = settings.arrivalTimeOffsetHours
                    val minutes = settings.arrivalTimeOffsetMinutes
                    val offset = (hours * 60 + minutes) * 60 * 1000L
                    Log.d(
                        "ShipsViewModel",
                        "Arrival offset for ${portCall.portId}: ${hours}h ${minutes}m = ${offset}ms"
                    )
                    -offset
                }

                "departure" -> {
                    val hours = settings.departureTimeOffsetHours
                    val minutes = settings.departureTimeOffsetMinutes
                    val offset = (hours * 60 + minutes) * 60 * 1000L
                    Log.d(
                        "ShipsViewModel",
                        "Departure offset for ${portCall.portId}: ${hours}h ${minutes}m = ${offset}ms"
                    )
                    offset
                }

                else -> {
                    Log.d("ShipsViewModel", "Unknown event type: ${portCall.eventType}")
                    return null
                }
            }

            val alertTime = Date(eventTime.time + offsetMillis)
            Log.d(
                "ShipsViewModel",
                "Calculated alert time: $alertTime (event: $eventTime, offset: ${offsetMillis}ms)"
            )
            alertTime
        } catch (e: Exception) {
            Log.e("ShipsViewModel", "Error calculating alert time for ${portCall.id}", e)
            null
        }
    }

    fun refresh() {
        viewModelScope.launch {
            Log.d("ShipsViewModel", "Requesting port-calls refresh")
            val result = portRepository.refreshPortCalls(force = false)
            if (result.isFailure) {
                Log.e("ShipsViewModel", "Port-calls refresh failed", result.exceptionOrNull())
            }
        }
    }

    fun toggleShipBlock(mmsi: Long, imo: Long, isBlocked: Boolean) {
        viewModelScope.launch {
            try {
                if (isBlocked) {
                    // Block the ship - resolve the name by the same identity used to match.
                    // MMSI 0 is ambiguous (many ships share it), so fall back to IMO there.
                    val namePortCall = if (mmsi > 0) {
                        portCallDao.getPortCallsByMmsi(mmsi).firstOrNull()
                    } else if (imo > 0) {
                        portCallDao.getPortCallsByImo(imo).firstOrNull()
                    } else {
                        null
                    }
                    val shipName = namePortCall?.shipName
                        ?: if (imo > 0) "Alus (IMO $imo)" else "Alus $mmsi"
                    val blockedShip = BlockedShip(
                        mmsi = mmsi,
                        shipName = shipName,
                        blockedAt = java.util.Date(),
                        imo = imo.takeIf { it > 0 }
                    )
                    // Surrogate-id table no longer dedups by MMSI on insert; clear any
                    // existing block for the same identity first to avoid duplicates.
                    blockedShipDao.removeBlockedShipByMmsiOrImo(mmsi, imo)
                    blockedShipDao.insertBlockedShip(blockedShip)
                    Log.d("ShipsViewModel", "Blocked ship: mmsi=$mmsi imo=$imo")
                } else {
                    // Unblock the ship by MMSI or IMO, since it may have been blocked
                    // under a different MMSI namespace (e.g. the live AIS MMSI).
                    blockedShipDao.removeBlockedShipByMmsiOrImo(mmsi, imo)
                    Log.d("ShipsViewModel", "Unblocked ship: mmsi=$mmsi imo=$imo")
                }
            } catch (e: Exception) {
                Log.e("ShipsViewModel", "Error toggling ship block for MMSI $mmsi", e)
            }
        }
    }
}
