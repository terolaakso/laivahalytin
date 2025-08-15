package fi.pp.tee.laivahalytin.ui.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.viewModelScope
import fi.pp.tee.laivahalytin.LaivahalytinApplication
import fi.pp.tee.laivahalytin.data.model.AlertDisplayItem
import fi.pp.tee.laivahalytin.data.model.PortCall
import kotlinx.coroutines.launch
import java.util.Date
import java.util.concurrent.TimeUnit

class ShipsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LaivahalytinApplication
    private val database = app.database
    private val portCallDao = database.portCallDao()
    private val portDao = database.portDao()
    private val portSettingsDao = database.portSettingsDao()

    private val _shipsDisplayItems = MediatorLiveData<List<AlertDisplayItem>>()
    val shipsDisplayItems: LiveData<List<AlertDisplayItem>> = _shipsDisplayItems

    // LiveData sources
    private val allPortCalls = portCallDao.getAllPortCalls()
    private val allPorts = portDao.getAllPorts()
    private val selectedPorts = portDao.getSelectedPorts()

    init {
        // Combine past alerts and future potential alerts
        _shipsDisplayItems.addSource(allPortCalls) { combineSources() }
        _shipsDisplayItems.addSource(allPorts) { combineSources() }
        _shipsDisplayItems.addSource(selectedPorts) { combineSources() }
    }

    private fun combineSources() {
        val portCallsList = allPortCalls.value ?: emptyList()
        val portsList = allPorts.value ?: emptyList()
        val selectedPortsList = selectedPorts.value ?: emptyList()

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

                    displayItems.add(
                        AlertDisplayItem(
                            id = "${portCall.id}_${portCall.eventType}",
                            mmsi = portCall.mmsi,
                            shipName = portCall.shipName,
                            portId = portCall.portId,
                            portName = port?.name ?: portCall.portId,
                            eventType = portCall.eventType,
                            alertTime = calculatedAlertTime,
                            estimatedEventTime = portCall.estimatedTime,
                            actualEventTime = portCall.actualTime,
                        )
                    )
                }
            }

            // Log summary of what was added
            Log.d("ShipsViewModel", "Added items: ${displayItems.size}")

            // Sort by alert time
            val sortedItems = displayItems.sortedBy { it.alertTime ?: Date(0) }
            _shipsDisplayItems.postValue(sortedItems)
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
                    if (!settings.arrivalAlertEnabled) {
                        Log.d("ShipsViewModel", "Arrival alerts disabled for ${portCall.portId}")
                        return null
                    }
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
                    if (!settings.departureAlertEnabled) {
                        Log.d("ShipsViewModel", "Departure alerts disabled for ${portCall.portId}")
                        return null
                    }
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
}
