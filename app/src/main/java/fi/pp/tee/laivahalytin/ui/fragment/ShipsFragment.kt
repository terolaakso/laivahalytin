package fi.pp.tee.laivahalytin.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.recyclerview.widget.LinearLayoutManager
import fi.pp.tee.laivahalytin.databinding.FragmentShipsBinding
import fi.pp.tee.laivahalytin.ui.adapter.ShipsAdapter
import fi.pp.tee.laivahalytin.ui.viewmodel.ShipsViewModel

class ShipsFragment : Fragment() {

    private var _binding: FragmentShipsBinding? = null
    private val binding get() = _binding!!

    private lateinit var shipsAdapter: ShipsAdapter
    private val viewModel: ShipsViewModel by viewModels()
    private var shouldScrollToNext = true

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentShipsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        observeShips()
    }

    override fun onResume() {
        super.onResume()
        shouldScrollToNext = true
        scrollToNextAlert()
        viewModel.refresh()
    }

    private fun scrollToNextAlert() {
        if (!shouldScrollToNext) return
        val pos = shipsAdapter.getNextAlertPosition()
        if (pos >= 0) {
            binding.recyclerViewShips.post {
                val lm = binding.recyclerViewShips.layoutManager as LinearLayoutManager
                val recyclerHeight = binding.recyclerViewShips.height
                val scrollPos = if (pos + 1 < shipsAdapter.itemCount) pos + 1 else pos
                lm.scrollToPositionWithOffset(scrollPos, recyclerHeight / 2)
            }
            shouldScrollToNext = false
        }
    }

    private fun setupRecyclerView() {
        shipsAdapter = ShipsAdapter { mmsi, isBlocked ->
            viewModel.toggleShipBlock(mmsi, isBlocked)
        }

        binding.recyclerViewShips.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = shipsAdapter
        }
    }

    private fun observeShips() {
        viewModel.shipsDisplayItems.observe(viewLifecycleOwner) { ships ->
            if (ships.isEmpty()) {
                binding.recyclerViewShips.visibility = View.GONE
                binding.textViewNoShips.visibility = View.VISIBLE
            } else {
                binding.recyclerViewShips.visibility = View.VISIBLE
                binding.textViewNoShips.visibility = View.GONE
                shipsAdapter.submitList(ships)
                scrollToNextAlert()
            }
        }

        viewModel.isFetching.observe(viewLifecycleOwner) { fetching ->
            binding.progressIndicatorOverlay.visibility = if (fetching) View.VISIBLE else View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
