package fi.pp.tee.laivahalytin.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import fi.pp.tee.laivahalytin.databinding.FragmentNearbyBinding
import fi.pp.tee.laivahalytin.ui.adapter.NearbyShipsAdapter
import fi.pp.tee.laivahalytin.ui.viewmodel.NearbyViewModel

class NearbyFragment : Fragment() {

    private var _binding: FragmentNearbyBinding? = null
    private val binding get() = _binding!!

    private lateinit var nearbyShipsAdapter: NearbyShipsAdapter
    private val viewModel: NearbyViewModel by viewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNearbyBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupFab()
        observeViewModel()
    }

    private fun setupRecyclerView() {
        nearbyShipsAdapter = NearbyShipsAdapter { mmsi, isBlocked ->
            viewModel.toggleShipBlock(mmsi, isBlocked)
        }

        binding.recyclerViewNearbyShips.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = nearbyShipsAdapter
        }
    }

    private fun setupFab() {
        binding.fabRefresh.setOnClickListener {
            viewModel.refreshNearbyShips()
        }
    }

    private fun observeViewModel() {
        viewModel.nearbyShips.observe(viewLifecycleOwner) { ships ->
            nearbyShipsAdapter.submitList(ships)
            updateEmptyState(ships.isEmpty())
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { isLoading ->
            binding.progressBar.visibility = if (isLoading && nearbyShipsAdapter.itemCount == 0) {
                View.VISIBLE
            } else {
                View.GONE
            }
        }

        viewModel.errorMessage.observe(viewLifecycleOwner) { errorMessage ->
            errorMessage?.let {
                Snackbar.make(binding.root, it, Snackbar.LENGTH_LONG)
                    .setAction("Yritä uudelleen") {
                        viewModel.refreshNearbyShips()
                    }
                    .show()
                viewModel.clearError()
            }
        }
    }

    private fun updateEmptyState(isEmpty: Boolean) {
        if (isEmpty && viewModel.isLoading.value != true) {
            binding.textViewNoNearbyShips.visibility = View.VISIBLE
            binding.recyclerViewNearbyShips.visibility = View.GONE
        } else {
            binding.textViewNoNearbyShips.visibility = View.GONE
            binding.recyclerViewNearbyShips.visibility = View.VISIBLE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
