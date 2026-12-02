package com.talkiwalkie.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import androidx.activity.addCallback
import androidx.core.content.ContextCompat
import androidx.core.view.isInvisible
import androidx.fragment.app.Fragment
import com.talkiwalkie.R
import com.talkiwalkie.databinding.FragmentTourBinding

private const val TOTAL_PAGES = 6

class TourFragment : Fragment() {

    private var _binding: FragmentTourBinding? = null
    private val binding get() = _binding!!

    private var currentPage = 0

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTourBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.viewFlipper.inAnimation  = AnimationUtils.loadAnimation(requireContext(), R.anim.slide_in_right)
        binding.viewFlipper.outAnimation = AnimationUtils.loadAnimation(requireContext(), R.anim.slide_out_left)

        updatePage(0)

        binding.btnNext.setOnClickListener {
            if (currentPage < TOTAL_PAGES - 1) {
                binding.viewFlipper.showNext()
                updatePage(currentPage + 1)
            } else {
                finish()
            }
        }

        binding.btnSkip.setOnClickListener { finish() }

        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) {
            if (currentPage > 0) {
                binding.viewFlipper.inAnimation  = AnimationUtils.loadAnimation(requireContext(), android.R.anim.slide_in_left)
                binding.viewFlipper.outAnimation = AnimationUtils.loadAnimation(requireContext(), android.R.anim.slide_out_right)
                binding.viewFlipper.showPrevious()
                updatePage(currentPage - 1)
                binding.viewFlipper.inAnimation  = AnimationUtils.loadAnimation(requireContext(), R.anim.slide_in_right)
                binding.viewFlipper.outAnimation = AnimationUtils.loadAnimation(requireContext(), R.anim.slide_out_left)
            } else {
                finish()
            }
        }
    }

    private fun updatePage(page: Int) {
        currentPage = page
        val accent = ContextCompat.getColor(requireContext(), R.color.accent)
        val muted  = ContextCompat.getColor(requireContext(), R.color.on_surface_muted)
        val dots   = listOf(binding.dot1, binding.dot2, binding.dot3, binding.dot4, binding.dot5, binding.dot6)
        dots.forEachIndexed { i, dot ->
            dot.backgroundTintList = ColorStateList.valueOf(if (i == page) accent else muted)
        }
        binding.btnSkip.isInvisible = (page == TOTAL_PAGES - 1)
        binding.btnNext.text = getString(if (page == TOTAL_PAGES - 1) R.string.get_started else R.string.next)
    }

    private fun finish() {
        requireContext()
            .getSharedPreferences("talki_prefs", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("tour_shown", true).apply()
        parentFragmentManager.popBackStack()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
