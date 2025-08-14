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

class AlertsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as LaivahalytinApplication
    private val database = app.database
    private val portCallDao = database.portCallDao()
    private val portDao = database.portDao()
    private val portSettingsDao = database.portSettingsDao()

    private val _alertsDisplayItems = MediatorLiveData<List<AlertDisplayItem>>()
    val alertsDisplayItems: LiveData<List<AlertDisplayItem>> = _alertsDisplayItems

    // LiveData sources
    private val allPortCalls = portCallDao.getAllPortCalls()
    private val allPorts = portDao.getAllPorts()
    private val selectedPorts = portDao.getSelectedPorts()

    init {
        // Combine past alerts and future potential alerts
        _alertsDisplayItems.addSource(allPortCalls) { combineSources() }
        _alertsDisplayItems.addSource(allPorts) { combineSources() }
        _alertsDisplayItems.addSource(selectedPorts) { combineSources() }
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

            Log.d("AlertsViewModel", "Selected ports: $selectedPortIds")
            Log.d("AlertsViewModel", "Port calls count: ${portCallsList.size}")

            // Add past port activity (actual events) for selected ports
            val displayedPortCalls = portCallsList.filter { portCall ->
                selectedPortIds.contains(portCall.portId) && (portCall.actualTime
                    ?: portCall.estimatedTime)?.after(timeRangeStart) == true && (portCall.actualTime
                    ?: portCall.estimatedTime)?.before(timeRangeEnd) == true
            }
            Log.d(
                "AlertsViewModel",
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
            Log.d("AlertsViewModel", "Added items: ${displayItems.size}")

            // Sort by alert time
            val sortedItems = displayItems.sortedBy { it.alertTime ?: Date(0) }
            _alertsDisplayItems.postValue(sortedItems)
        }
    }

    private suspend fun calculateAlertTime(portCall: PortCall): Date? {
        return try {
            val settings = portSettingsDao.getPortSettings(portCall.portId)
            Log.d("AlertsViewModel", "Port settings for ${portCall.portId}: $settings")

            if (settings == null) {
                Log.d("AlertsViewModel", "No port settings found for ${portCall.portId}")
                return null
            }

            val eventTime = portCall.actualTime ?: portCall.estimatedTime
            Log.d("AlertsViewModel", "Event time for ${portCall.id}: $eventTime")

            if (eventTime == null) {
                Log.d("AlertsViewModel", "No event time for ${portCall.id}")
                return null
            }

            val offsetMillis = when (portCall.eventType) {
                "arrival" -> {
                    if (!settings.arrivalAlertEnabled) {
                        Log.d("AlertsViewModel", "Arrival alerts disabled for ${portCall.portId}")
                        return null
                    }
                    val hours = settings.arrivalTimeOffsetHours
                    val minutes = settings.arrivalTimeOffsetMinutes
                    val offset = (hours * 60 + minutes) * 60 * 1000L
                    Log.d(
                        "AlertsViewModel",
                        "Arrival offset for ${portCall.portId}: ${hours}h ${minutes}m = ${offset}ms"
                    )
                    -offset
                }

                "departure" -> {
                    if (!settings.departureAlertEnabled) {
                        Log.d("AlertsViewModel", "Departure alerts disabled for ${portCall.portId}")
                        return null
                    }
                    val hours = settings.departureTimeOffsetHours
                    val minutes = settings.departureTimeOffsetMinutes
                    val offset = (hours * 60 + minutes) * 60 * 1000L
                    Log.d(
                        "AlertsViewModel",
                        "Departure offset for ${portCall.portId}: ${hours}h ${minutes}m = ${offset}ms"
                    )
                    offset
                }

                else -> {
                    Log.d("AlertsViewModel", "Unknown event type: ${portCall.eventType}")
                    return null
                }
            }

            val alertTime = Date(eventTime.time + offsetMillis)
            Log.d(
                "AlertsViewModel",
                "Calculated alert time: $alertTime (event: $eventTime, offset: ${offsetMillis}ms)"
            )
            alertTime
        } catch (e: Exception) {
            Log.e("AlertsViewModel", "Error calculating alert time for ${portCall.id}", e)
            null
        }
    }
}
