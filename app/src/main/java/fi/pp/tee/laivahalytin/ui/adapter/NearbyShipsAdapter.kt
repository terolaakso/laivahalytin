package fi.pp.tee.laivahalytin.ui.adapter

import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import fi.pp.tee.laivahalytin.R
import fi.pp.tee.laivahalytin.data.model.NearbyShipItem
import fi.pp.tee.laivahalytin.databinding.ItemNearbyShipBinding
import java.text.DecimalFormat

class NearbyShipsAdapter(
    private val onBlockToggle: (Long, Boolean) -> Unit,
    private val onShipSelected: (NearbyShipItem) -> Unit = {}
) :
    ListAdapter<NearbyShipItem, NearbyShipsAdapter.NearbyShipViewHolder>(NearbyShipDiffCallback()) {

    private val distanceFormat = DecimalFormat("#.# km")
    private var selectedShipMmsi: Long? = null

    fun setSelectedShip(mmsi: Long?) {
        val oldSelectedMmsi = selectedShipMmsi
        selectedShipMmsi = mmsi
        
        // Notify about the old selection change
        if (oldSelectedMmsi != null) {
            val oldPosition = currentList.indexOfFirst { it.mmsi == oldSelectedMmsi }
            if (oldPosition >= 0) {
                notifyItemChanged(oldPosition)
            }
        }
        
        // Notify about the new selection change
        if (mmsi != null) {
            val newPosition = currentList.indexOfFirst { it.mmsi == mmsi }
            if (newPosition >= 0) {
                notifyItemChanged(newPosition)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NearbyShipViewHolder {
        val binding = ItemNearbyShipBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return NearbyShipViewHolder(binding)
    }

    override fun onBindViewHolder(holder: NearbyShipViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class NearbyShipViewHolder(
        private val binding: ItemNearbyShipBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: NearbyShipItem) {
            binding.apply {
                textViewShipName.text = item.name
                textViewDistance.text = distanceFormat.format(item.distance)
                textViewMmsi.text = "MMSI: ${item.mmsi}"
                
                // Show port information if available, otherwise show destination
                if (item.currentPortName != null && item.eventType != null) {
                    textViewPortInfo.text = formatPortDisplay(item)
                    textViewPortInfo.visibility = android.view.View.VISIBLE
                } else if (item.destination != null) {
                    textViewPortInfo.text = item.destination
                    textViewPortInfo.visibility = android.view.View.VISIBLE
                } else {
                    textViewPortInfo.visibility = android.view.View.GONE
                }
                
                // Set the appropriate icon based on blocked status
                val iconRes = if (item.isBlocked) {
                    fi.pp.tee.laivahalytin.R.drawable.ic_notifications_off
                } else {
                    fi.pp.tee.laivahalytin.R.drawable.ic_notifications
                }
                buttonToggleBlock.setImageResource(iconRes)
                
                // Set click listener for the button
                buttonToggleBlock.setOnClickListener {
                    onBlockToggle(item.mmsi, !item.isBlocked)
                }
                
                // Show selection indicator if this ship is selected
                val isSelected = item.mmsi == selectedShipMmsi
                if (isSelected) {
                    imageViewSelectedIndicator.visibility = android.view.View.VISIBLE
                    root.setStrokeWidth(3)
                    val typedValue = TypedValue()
                    root.context.theme.resolveAttribute(
                        com.google.android.material.R.attr.colorPrimary,
                        typedValue,
                        true
                    )
                    root.setStrokeColor(typedValue.data)
                } else {
                    imageViewSelectedIndicator.visibility = android.view.View.GONE
                    root.setStrokeWidth(0)
                }
                
                // Set long-press listener for selection
                root.setOnLongClickListener {
                    onShipSelected(item)
                    true
                }
            }
        }

        private fun formatPortDisplay(item: NearbyShipItem): String {
            return when (item.eventType) {
                "arrival" -> {
                    // For arriving ships: "Previous Port (Country) - Current Port"
                    if (item.prevPortName != null) {
                        val prevPortWithCountry = if (item.prevPortCountry != null && 
                            item.prevPortCountry != item.currentPortCountry) {
                            "${item.prevPortName} (${item.prevPortCountry})"
                        } else {
                            item.prevPortName
                        }
                        "$prevPortWithCountry​–​${item.currentPortName}"
                    } else {
                        item.currentPortName ?: ""
                    }
                }
                "departure" -> {
                    // For departing ships: "Current Port - Next Port (Country)"
                    if (item.nextPortName != null) {
                        val nextPortWithCountry = if (item.nextPortCountry != null && 
                            item.nextPortCountry != item.currentPortCountry) {
                            "${item.nextPortName} (${item.nextPortCountry})"
                        } else {
                            item.nextPortName
                        }
                        "${item.currentPortName}​–​$nextPortWithCountry"
                    } else {
                        item.currentPortName ?: ""
                    }
                }
                else -> item.currentPortName ?: ""
            }
        }
    }

    private class NearbyShipDiffCallback : DiffUtil.ItemCallback<NearbyShipItem>() {
        override fun areItemsTheSame(
            oldItem: NearbyShipItem,
            newItem: NearbyShipItem
        ): Boolean {
            return oldItem.mmsi == newItem.mmsi
        }

        override fun areContentsTheSame(
            oldItem: NearbyShipItem,
            newItem: NearbyShipItem
        ): Boolean {
            return oldItem == newItem
        }
    }
}
