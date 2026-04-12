package fi.pp.tee.laivahalytin.ui.fragment

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import fi.pp.tee.laivahalytin.R
import fi.pp.tee.laivahalytin.databinding.FragmentPortsBinding
import fi.pp.tee.laivahalytin.ui.PortSettingsActivity
import fi.pp.tee.laivahalytin.ui.adapter.PortsAdapter
import fi.pp.tee.laivahalytin.ui.viewmodel.PortSelectionViewModel
import fi.pp.tee.laivahalytin.ui.viewmodel.PortSortMode

class PortsFragment : Fragment() {
    
    private var _binding: FragmentPortsBinding? = null
    private val binding get() = _binding!!
    
    private val viewModel: PortSelectionViewModel by viewModels()
    private lateinit var portsAdapter: PortsAdapter
    private lateinit var countryAdapter: ArrayAdapter<String>
    private var pendingScrollToTop = false
    
    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPortsBinding.inflate(inflater, container, false)
        return binding.root
    }
    
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        
        setupCountryDropdown()
        setupRecyclerView()
        setupSortButton()
        observeViewModel()
    }
    
    private fun setupCountryDropdown() {
        countryAdapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_dropdown_item_1line,
            mutableListOf<String>()
        )
        
        binding.autoCompleteTextViewCountry.setAdapter(countryAdapter)
        binding.autoCompleteTextViewCountry.setOnItemClickListener { _, _, position, _ ->
            val selectedCountry = countryAdapter.getItem(position)
            selectedCountry?.let {
                viewModel.selectCountry(it)
            }
        }
    }
    
    private fun setupRecyclerView() {
        portsAdapter = PortsAdapter(
            onPortClicked = { port ->
                val intent = Intent(requireContext(), PortSettingsActivity::class.java).apply {
                    putExtra(PortSettingsActivity.EXTRA_PORT_ID, port.portId)
                    putExtra(PortSettingsActivity.EXTRA_PORT_NAME, port.name)
                }
                startActivity(intent)
            }
        )
        
        binding.recyclerViewPorts.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = portsAdapter
        }
    }
    
    private fun setupSortButton() {
        binding.buttonSort.setOnClickListener { view ->
            val popup = PopupMenu(requireContext(), view)
            popup.menuInflater.inflate(R.menu.menu_port_sort, popup.menu)

            val currentMode = viewModel.sortMode.value ?: PortSortMode.ALPHABETICAL
            val checkedId = when (currentMode) {
                PortSortMode.ALPHABETICAL -> R.id.sort_alphabetical
                PortSortMode.DISTANCE -> R.id.sort_distance
                PortSortMode.ALERTS_FIRST -> R.id.sort_alerts_first
            }
            popup.menu.findItem(checkedId)?.isChecked = true

            val distanceItem = popup.menu.findItem(R.id.sort_distance)
            distanceItem?.isEnabled = viewModel.isLocationAvailable.value == true

            popup.setOnMenuItemClickListener { item ->
                val mode = when (item.itemId) {
                    R.id.sort_alphabetical -> PortSortMode.ALPHABETICAL
                    R.id.sort_distance -> PortSortMode.DISTANCE
                    R.id.sort_alerts_first -> PortSortMode.ALERTS_FIRST
                    else -> return@setOnMenuItemClickListener false
                }
                viewModel.setSortMode(mode)
                true
            }
            popup.show()
        }
    }

    private fun observeViewModel() {
        viewModel.availableCountries.observe(viewLifecycleOwner) { countries ->
            countryAdapter.clear()
            countryAdapter.addAll(countries)
            countryAdapter.notifyDataSetChanged()
            
            // Set default country if needed
            viewModel.setDefaultCountryIfNeeded(countries)
        }
        
        viewModel.selectedCountry.observe(viewLifecycleOwner) { country ->
            if (binding.autoCompleteTextViewCountry.text.toString() != country) {
                binding.autoCompleteTextViewCountry.setText(country, false)
            }
        }
        
        viewModel.sortedPorts.observe(viewLifecycleOwner) { ports ->
            val scrollToTop = pendingScrollToTop
            pendingScrollToTop = false
            portsAdapter.submitList(ports) {
                if (scrollToTop) {
                    binding.recyclerViewPorts.scrollToPosition(0)
                }
            }
            updateEmptyState(ports.isEmpty())
        }

        viewModel.sortMode.observe(viewLifecycleOwner) {
            pendingScrollToTop = true
        }
        
        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            binding.progressBar.visibility = if (isLoading && portsAdapter.itemCount == 0) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }
        
        viewModel.errorMessage.observe(viewLifecycleOwner) { errorMessage ->
            errorMessage?.let {
                Snackbar.make(binding.root, it, Snackbar.LENGTH_LONG)
                    .setAction("Yritä uudelleen") {
                        viewModel.refreshPorts()
                    }
                    .show()
                viewModel.clearError()
            }
        }
    }
    
    private fun updateEmptyState(isEmpty: Boolean) {
        if (isEmpty && viewModel.isLoading.value != true) {
            binding.textViewEmpty.visibility = View.VISIBLE
            binding.textViewEmpty.text = "Ei satamia saatavilla"
        } else {
            binding.textViewEmpty.visibility = View.GONE
        }
    }
    
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
