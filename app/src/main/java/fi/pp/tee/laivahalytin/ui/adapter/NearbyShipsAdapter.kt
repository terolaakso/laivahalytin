package fi.pp.tee.laivahalytin.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import fi.pp.tee.laivahalytin.data.model.NearbyShipItem
import fi.pp.tee.laivahalytin.databinding.ItemNearbyShipBinding
import java.text.DecimalFormat

class NearbyShipsAdapter :
    ListAdapter<NearbyShipItem, NearbyShipsAdapter.NearbyShipViewHolder>(NearbyShipDiffCallback()) {

    private val distanceFormat = DecimalFormat("#.# km")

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
