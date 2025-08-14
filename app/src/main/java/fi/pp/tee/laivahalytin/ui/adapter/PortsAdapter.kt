package fi.pp.tee.laivahalytin.ui.adapter

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import fi.pp.tee.laivahalytin.data.model.Port
import fi.pp.tee.laivahalytin.databinding.ItemPortBinding

class PortsAdapter(
    private val onPortSelectionChanged: (Port, Boolean) -> Unit,
    private val onPortSettingsClicked: (Port) -> Unit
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
                
                // Set checkbox state without triggering listener
                checkboxPortSelected.setOnCheckedChangeListener(null)
                checkboxPortSelected.isChecked = port.isSelected
                
                // Set listener after setting the state
                checkboxPortSelected.setOnCheckedChangeListener { _, isChecked ->
                    onPortSelectionChanged(port, isChecked)
                }
                
                buttonPortSettings.setOnClickListener {
                    onPortSettingsClicked(port)
                }
                
                // Settings button is always enabled, but visual style changes based on selection
                buttonPortSettings.isEnabled = true
                buttonPortSettings.alpha = if (port.isSelected) 1.0f else 0.7f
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
