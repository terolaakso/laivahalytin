package fi.pp.tee.laivahalytin.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fi.pp.tee.laivahalytin.R
import fi.pp.tee.laivahalytin.databinding.FragmentNearbyBinding
import fi.pp.tee.laivahalytin.databinding.DialogSelectShipLocationBinding
import fi.pp.tee.laivahalytin.data.model.NearbyShipItem
import fi.pp.tee.laivahalytin.ui.adapter.NearbyShipsAdapter
import fi.pp.tee.laivahalytin.ui.viewmodel.NearbyViewModel
import java.text.DecimalFormat

class NearbyFragment : Fragment() {

    private var _binding: FragmentNearbyBinding? = null
    private val binding get() = _binding!!

    private lateinit var nearbyShipsAdapter: NearbyShipsAdapter
    private val viewModel: NearbyViewModel by viewModels()
    private val distanceFormat = DecimalFormat("#.# km")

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
        nearbyShipsAdapter = NearbyShipsAdapter(
            onBlockToggle = { mmsi, imo, isBlocked ->
                viewModel.toggleShipBlock(mmsi, imo, isBlocked)
            },
            onShipSelected = { ship ->
                showShipSelectionDialog(ship)
            }
        )

        binding.recyclerViewNearbyShips.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = nearbyShipsAdapter
        }
    }

    private fun setupFab() {
        binding.fabRefresh.setOnClickListener {
            viewModel.refreshNearbyShips(force = true)
        }
    }

    private fun observeViewModel() {
        viewModel.nearbyShips.observe(viewLifecycleOwner) { ships ->
            nearbyShipsAdapter.submitList(ships)
            updateEmptyState()
        }

        viewModel.isRefreshing.observe(viewLifecycleOwner) {
            updateOverlayVisibility()
            updateEmptyState()
        }

        viewModel.isLocating.observe(viewLifecycleOwner) {
            updateOverlayVisibility()
            updateEmptyState()
        }

        viewModel.errorMessage.observe(viewLifecycleOwner) { errorMessage ->
            errorMessage?.let {
                Snackbar.make(binding.root, it, Snackbar.LENGTH_LONG)
                    .setAction("Yritä uudelleen") {
                        viewModel.refreshNearbyShips(force = true)
                    }
                    .show()
                viewModel.clearError()
            }
        }

        // Update adapter when selected ship changes
        viewModel.selectedShipMmsi.observe(viewLifecycleOwner) { selectedMmsi ->
            nearbyShipsAdapter.setSelectedShip(selectedMmsi)
        }
    }

    private fun updateOverlayVisibility() {
        val busy = viewModel.isRefreshing.value == true || viewModel.isLocating.value == true
        binding.progressIndicatorOverlay.visibility = if (busy) View.VISIBLE else View.GONE
    }

    private fun updateEmptyState() {
        val isEmpty = viewModel.nearbyShips.value.isNullOrEmpty()
        val busy = viewModel.isRefreshing.value == true || viewModel.isLocating.value == true
        if (isEmpty && !busy) {
            binding.textViewNoNearbyShips.visibility = View.VISIBLE
            binding.recyclerViewNearbyShips.visibility = View.GONE
        } else {
            binding.textViewNoNearbyShips.visibility = View.GONE
            binding.recyclerViewNearbyShips.visibility = View.VISIBLE
        }
    }

    /**
     * Show dialog asking user to confirm ship selection as location
     */
    private fun showShipSelectionDialog(ship: NearbyShipItem) {
        val dialogBinding = DialogSelectShipLocationBinding.inflate(
            LayoutInflater.from(requireContext())
        )

        // Fill in the ship information
        dialogBinding.apply {
            textViewShipNameDialog.text = ship.name
            textViewMmsiDialog.text = "MMSI: ${ship.mmsi}"
            textViewDistanceDialog.text = "${getString(R.string.distance)}: ${distanceFormat.format(ship.distance)}"

            // Show port info if available
            if (ship.currentPortName != null && ship.eventType != null) {
                val portDisplay = formatPortDisplay(ship)
                textViewPortInfoDialog.text = portDisplay
                textViewPortInfoDialog.visibility = View.VISIBLE
            } else if (ship.destination != null) {
                textViewPortInfoDialog.text = ship.destination
                textViewPortInfoDialog.visibility = View.VISIBLE
            } else {
                textViewPortInfoDialog.visibility = View.GONE
            }
        }

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .create()

        dialogBinding.buttonCancel.setOnClickListener {
            dialog.dismiss()
        }

        dialogBinding.buttonConfirm.setOnClickListener {
            viewModel.selectShipAsLocation(ship)
            dialog.dismiss()
            Snackbar.make(
                binding.root,
                "${ship.name} valittu - etäisyyshälytykset käyttävät laivan sijaintia",
                Snackbar.LENGTH_LONG
            ).show()
        }

        dialog.show()
    }

    private fun formatPortDisplay(ship: NearbyShipItem): String {
        return when (ship.eventType) {
            "arrival" -> {
                // For arriving ships: "Previous Port (Country) - Current Port"
                if (ship.prevPortName != null) {
                    val prevPortWithCountry = if (ship.prevPortCountry != null &&
                        ship.prevPortCountry != ship.currentPortCountry
                    ) {
                        "${ship.prevPortName} (${ship.prevPortCountry})"
                    } else {
                        ship.prevPortName
                    }
                    "$prevPortWithCountry–${ship.currentPortName}"
                } else {
                    ship.currentPortName ?: ""
                }
            }
            "departure" -> {
                // For departing ships: "Current Port - Next Port (Country)"
                if (ship.nextPortName != null) {
                    val nextPortWithCountry = if (ship.nextPortCountry != null &&
                        ship.nextPortCountry != ship.currentPortCountry
                    ) {
                        "${ship.nextPortName} (${ship.nextPortCountry})"
                    } else {
                        ship.nextPortName
                    }
                    "${ship.currentPortName}–$nextPortWithCountry"
                } else {
                    ship.currentPortName ?: ""
                }
            }
            else -> ship.currentPortName ?: ""
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshNearbyShips()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
