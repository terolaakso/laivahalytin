package fi.pp.tee.laivahalytin.ui.adapter

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import fi.pp.tee.laivahalytin.R
import fi.pp.tee.laivahalytin.data.model.AlertDisplayItem
import fi.pp.tee.laivahalytin.databinding.ItemAlertBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.DurationUnit

class ShipsAdapter(
    private val onBlockToggle: (Long, Boolean) -> Unit
) :
    ListAdapter<AlertDisplayItem, ShipsAdapter.ShipViewHolder>(ShipDiffCallback()) {

    private val dateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
    private val alertFormat = SimpleDateFormat("HH:mm - dd.MM.yyyy", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ShipViewHolder {
        val binding = ItemAlertBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ShipViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ShipViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    fun getNextAlertPosition(): Int {
        val now = Date()
        return currentList.indexOfFirst { it.alertTime?.after(now) == true }
    }

    inner class ShipViewHolder(
        private val binding: ItemAlertBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AlertDisplayItem) {
            binding.apply {
                textViewShipName.text = item.shipName

                textViewEventType.text = when (item.eventType) {
                    "arrival" -> "Saapuminen"
                    "departure" -> "Lähtö"
                    else -> item.eventType
                }

                textViewPortName.text = formatPortDisplay(item)

                val now = Date()
                val context = root.context

                textViewAlertTime.text =
                    item.alertTime?.let { alertFormat.format(item.alertTime) }
                        ?: "Hälytysaika: Ei määritelty"
                val eventTime = item.actualEventTime ?: item.estimatedEventTime
                textViewEstimatedTime.text = eventTime?.let {
                    val prefix = if (item.actualEventTime != null) "Toteutunut" else "Arvioitu"
                    "$prefix: ${dateFormat.format(it)}"
                } ?: "Tapahtuma-aika: Ei tiedossa"

                textViewEventType.setBackgroundResource(R.drawable.bg_chip)
                textViewAlertTime.typeface = Typeface.DEFAULT_BOLD
                root.strokeWidth = 0
                textViewShipName.textSize = 14f
                textViewAlertTime.textSize = 18f

                if (item.alertTime?.before(now) == true) {
                    // Style for past alerts - muted but readable
                    root.alpha = 0.8f
                    textViewAlertTime.setTextColor(
                        ContextCompat.getColor(
                            context,
                            R.color.alert_past
                        )
                    )
                    textViewShipName.setTextColor(
                        ContextCompat.getColor(
                            context,
                            R.color.alert_past
                        )
                    )
                } else {
                    // Future alert styling
                    val alertTime = item.alertTime
                    if (alertTime != null) {
                        textViewAlertTime.text = alertFormat.format(alertTime)

                        // Calculate time until alert for urgency styling
                        val timeUntilAlert = alertTime.time - now.time
                        val hoursUntilAlert =
                            timeUntilAlert.milliseconds.toDouble(DurationUnit.HOURS)

                        when {
                            hoursUntilAlert <= 1 && timeUntilAlert > 0 -> {
                                // Very urgent - less than 1 hour
                                textViewAlertTime.setTextColor(
                                    ContextCompat.getColor(
                                        context,
                                        R.color.alert_critical
                                    )
                                )
                                textViewShipName.setTextColor(
                                    ContextCompat.getColor(
                                        context,
                                        R.color.text_primary_light
                                    )
                                )
                            }

                            hoursUntilAlert <= 6 && timeUntilAlert > 0 -> {
                                // Urgent - less than 6 hours
                                textViewAlertTime.setTextColor(
                                    ContextCompat.getColor(
                                        context,
                                        R.color.alert_urgent
                                    )
                                )
                                textViewShipName.setTextColor(
                                    ContextCompat.getColor(
                                        context,
                                        R.color.text_primary_light
                                    )
                                )
                            }

                            else -> {
                                // Normal future alert
                                textViewAlertTime.setTextColor(
                                    ContextCompat.getColor(
                                        context,
                                        R.color.alert_normal
                                    )
                                )
                                textViewShipName.setTextColor(
                                    ContextCompat.getColor(
                                        context,
                                        R.color.text_primary_light
                                    )
                                )
                            }
                        }
                    } else {
                        textViewAlertTime.text = "Hälytysaika: Ei määritelty"
                        textViewAlertTime.setTextColor(
                            ContextCompat.getColor(
                                context,
                                R.color.alert_normal
                            )
                        )
                    }

                    // Style for future alerts
                    root.alpha = 1.0f

                    // Highlight the next alert (first future alert in the list)
                    val isNextAlert = alertTime != null && alertTime.after(now) &&
                            bindingAdapterPosition == getNextAlertPosition()

                    if (isNextAlert) {
                        root.strokeWidth = 4
                        root.strokeColor = ContextCompat.getColor(context, R.color.teal_700)

                        // Extra emphasis for the very next alert
                        textViewShipName.textSize = 16f
                        textViewAlertTime.textSize = 20f
                    }
                }

                // Set the appropriate icon based on blocked status
                val iconRes = if (item.isBlocked) {
                    R.drawable.ic_notifications_off
                } else {
                    R.drawable.ic_notifications
                }
                buttonToggleBlock.setImageResource(iconRes)

                // Set click listener for the button
                buttonToggleBlock.setOnClickListener {
                    onBlockToggle(item.mmsi, !item.isBlocked)
                }
            }
        }

        private fun formatPortDisplay(item: AlertDisplayItem): String {
            return when (item.eventType) {
                "arrival" -> {
                    // For arriving ships: "Previous Port (Country) - Current Port"
                    if (item.prevPortName != null) {
                        val prevPortWithCountry = if (item.prevPortCountry != null &&
                            item.prevPortCountry != item.portCountry
                        ) {
                            "${item.prevPortName} (${item.prevPortCountry})"
                        } else {
                            item.prevPortName
                        }
                        "$prevPortWithCountry​–​${item.portName}"
                    } else {
                        item.portName
                    }
                }

                "departure" -> {
                    // For departing ships: "Current Port - Next Port (Country)"
                    if (item.nextPortName != null) {
                        val nextPortWithCountry = if (item.nextPortCountry != null &&
                            item.nextPortCountry != item.portCountry
                        ) {
                            "${item.nextPortName} (${item.nextPortCountry})"
                        } else {
                            item.nextPortName
                        }
                        "${item.portName}​–​$nextPortWithCountry"
                    } else {
                        item.portName
                    }
                }

                else -> item.portName
            }
        }

        private fun getNextAlertPosition(): Int {
            return this@ShipsAdapter.getNextAlertPosition()
        }
    }

    private class ShipDiffCallback : DiffUtil.ItemCallback<AlertDisplayItem>() {
        override fun areItemsTheSame(
            oldItem: AlertDisplayItem,
            newItem: AlertDisplayItem
        ): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(
            oldItem: AlertDisplayItem,
            newItem: AlertDisplayItem
        ): Boolean {
            return oldItem == newItem
        }
    }
}
