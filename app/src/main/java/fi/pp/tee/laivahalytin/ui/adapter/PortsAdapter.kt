package fi.pp.tee.laivahalytin.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.databinding.ItemPortBinding

class PortsAdapter(
    private val onPortClicked: (Port) -> Unit
) : ListAdapter<Port, PortsAdapter.PortViewHolder>(PortDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PortViewHolder {
        val binding = ItemPortBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return PortViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PortViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class PortViewHolder(
        private val binding: ItemPortBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(port: Port) {
            binding.apply {
                textViewPortName.text = port.name
                textViewPortCode.text = port.portId
                imageViewMonitored.visibility = if (port.isSelected) View.VISIBLE else View.GONE
                root.setOnClickListener { onPortClicked(port) }
            }
        }
    }

    private class PortDiffCallback : DiffUtil.ItemCallback<Port>() {
        override fun areItemsTheSame(oldItem: Port, newItem: Port): Boolean {
            return oldItem.portId == newItem.portId
        }

        override fun areContentsTheSame(oldItem: Port, newItem: Port): Boolean {
            return oldItem == newItem
        }
    }
}
