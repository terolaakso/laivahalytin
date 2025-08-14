package fi.pp.tee.laivahalytin.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import fi.pp.tee.laivahalytin.databinding.FragmentAlertsBinding
import fi.pp.tee.laivahalytin.ui.adapter.AlertsAdapter
import fi.pp.tee.laivahalytin.ui.viewmodel.AlertsViewModel

class AlertsFragment : Fragment() {

    private var _binding: FragmentAlertsBinding? = null
    private val binding get() = _binding!!

    private lateinit var alertsAdapter: AlertsAdapter
    private val viewModel: AlertsViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAlertsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        observeAlerts()
    }

    private fun setupRecyclerView() {
        alertsAdapter = AlertsAdapter()

        binding.recyclerViewAlerts.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = alertsAdapter
        }
    }

    private fun observeAlerts() {
        viewModel.alertsDisplayItems.observe(viewLifecycleOwner) { alerts ->
            if (alerts.isEmpty()) {
                binding.recyclerViewAlerts.visibility = View.GONE
                binding.textViewNoAlerts.visibility = View.VISIBLE
            } else {
                binding.recyclerViewAlerts.visibility = View.VISIBLE
                binding.textViewNoAlerts.visibility = View.GONE
                alertsAdapter.submitList(alerts)
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
