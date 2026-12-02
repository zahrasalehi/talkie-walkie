package com.talkiwalkie.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.talkiwalkie.R
import com.talkiwalkie.databinding.FragmentLobbyBinding
import kotlinx.coroutines.launch

private const val SWIPE_THRESHOLD_DP = 80f

class LobbyFragment : Fragment() {

    private var _binding: FragmentLobbyBinding? = null
    private val binding get() = _binding!!

    private val viewModel: LobbyViewModel by viewModels()
    private val adapter = PeerAdapter()

    private var wasLocked = false
    private var pendingMoveToBackground = false
    private var pttDownRawY = 0f
    private var swipeThresholdPx = 0f
    private var lastSwipeProgress = 0f

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startBackgroundMode()
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLobbyBinding.inflate(inflater, container, false)
        return binding.root
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        swipeThresholdPx = SWIPE_THRESHOLD_DP * resources.displayMetrics.density

        binding.rvPeers.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPeers.adapter = adapter

        binding.btnEditName.setOnClickListener { showEditNameDialog() }
        binding.btnMenu.setOnClickListener { showMenu(it) }
        binding.btnRefresh.setOnClickListener { viewModel.refreshDiscovery() }
        updateThemeIcon()
        binding.btnTheme.setOnClickListener { toggleTheme() }

        binding.btnPtt.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    pttDownRawY = event.rawY
                    if (viewModel.uiState.value.micMode != MicMode.LOCKED) {
                        viewModel.onPttDown()
                        // Pop the lock target in above the button
                        binding.lockProgress.progress = 0
                        binding.tvSwipeHint.animate().alpha(0f).setDuration(100).start()
                        binding.lockTarget.animate()
                            .alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(200).start()
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (viewModel.uiState.value.micMode != MicMode.LOCKED) {
                        // Upward swipe (positive dy = finger moved up from press point)
                        val dy = (pttDownRawY - event.rawY).coerceAtLeast(0f)
                        val progress = (dy / swipeThresholdPx).coerceIn(0f, 1f)
                        binding.lockProgress.progress = (progress * 100f).toInt()
                        // Haptic the instant the threshold is first crossed
                        if (progress >= 1f && lastSwipeProgress < 1f) {
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                        lastSwipeProgress = progress
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dy = pttDownRawY - event.rawY
                    lastSwipeProgress = 0f
                    when {
                        viewModel.uiState.value.micMode == MicMode.LOCKED -> {
                            // Tap while locked → unlock; render() will hide the target
                            viewModel.toggleMicLock()
                        }
                        dy > swipeThresholdPx -> {
                            // Slid up far enough → lock; render() transitions to locked state
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            viewModel.toggleMicLock()
                        }
                        else -> {
                            // Released without locking; render() will hide the target
                            viewModel.onPttUp()
                        }
                    }
                    true
                }
                else -> false
            }
        }

        binding.btnBackground.setOnClickListener {
            if (viewModel.uiState.value.isBackgroundActive) {
                stopBackgroundMode()
            } else {
                onBackgroundModeRequested()
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state -> render(state) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val prefs = requireContext().getSharedPreferences("talki_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("tour_shown", false)) {
            val fm = requireActivity().supportFragmentManager
            if (fm.findFragmentByTag("tour") == null) {
                fm.beginTransaction()
                    .add(R.id.fragmentContainer, TourFragment(), "tour")
                    .addToBackStack(null)
                    .commit()
            }
        }
    }

    private fun render(state: LobbyUiState) {
        binding.tvMyName.text = state.myDisplayName

        binding.btnBackground.setImageResource(R.drawable.ic_background_mode)
        binding.btnBackground.contentDescription = getString(
            if (state.isBackgroundActive) R.string.bg_mode_off else R.string.bg_mode_on
        )
        binding.btnBackground.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(
                requireContext(),
                if (state.isBackgroundActive) R.color.accent else R.color.on_surface_muted
            )
        )

        val hasPeers = state.peers.isNotEmpty()
        binding.emptyState.isVisible = !hasPeers
        binding.rvPeers.isVisible = hasPeers
        adapter.submitList(state.peers)

        binding.btnPtt.isEnabled = hasPeers
        binding.btnPtt.alpha = if (hasPeers) 1f else 0.4f

        val locked = state.micMode == MicMode.LOCKED
        if (locked && !wasLocked) {
            binding.btnPtt.animate()
                .scaleX(1.06f).scaleY(1.06f).setDuration(90)
                .withEndAction {
                    binding.btnPtt.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                }.start()
        }
        wasLocked = locked

        val channelBusy = state.isTransmitting || state.peers.any { it.isTalking }
        when {
            locked -> {
                binding.btnPtt.text = getString(R.string.mic_locked)
                binding.tvTransmitIndicator.isVisible = true
                binding.tvSwipeHint.alpha = 0f
                // Show lock target in fully-locked state (ring complete, icon tinted primary)
                binding.lockTarget.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(0).start()
                binding.lockProgress.progress = 100
                binding.btnPtt.setBackgroundResource(R.drawable.bg_ptt_locked)
            }
            state.isTransmitting -> {
                binding.btnPtt.text = getString(R.string.talking)
                binding.tvTransmitIndicator.isVisible = true
                binding.tvSwipeHint.alpha = 0f
                // lockTarget was shown by the touch handler; leave it as-is during active PTT
                binding.btnPtt.setBackgroundResource(R.drawable.bg_ptt_active)
            }
            else -> {
                binding.btnPtt.text = getString(R.string.hold_to_talk)
                binding.tvTransmitIndicator.isVisible = false
                // Dismiss lock target and restore the idle hint
                binding.lockTarget.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(150).start()
                binding.lockProgress.progress = 0
                binding.tvSwipeHint.animate().alpha(if (hasPeers) 1f else 0f).setDuration(150).start()
                binding.btnPtt.setBackgroundResource(
                    if (channelBusy) R.drawable.bg_ptt_active else R.drawable.bg_ptt_idle
                )
            }
        }
    }

    // ── Theme ─────────────────────────────────────────────────────────────────

    private fun toggleTheme() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val newMode = if (isDark) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
        requireContext().getSharedPreferences("talki_prefs", Context.MODE_PRIVATE)
            .edit().putInt("theme_mode", newMode).apply()
        AppCompatDelegate.setDefaultNightMode(newMode)
    }

    private fun updateThemeIcon() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        binding.btnTheme.setImageResource(if (isDark) R.drawable.ic_sun else R.drawable.ic_moon)
        binding.btnTheme.contentDescription =
            getString(if (isDark) R.string.theme_light else R.string.theme_dark)
    }

    // ── Menu ──────────────────────────────────────────────────────────────────

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.menuInflater.inflate(R.menu.lobby_menu, popup.menu)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.menu_tour     -> showTour()
                R.id.menu_settings -> showSettings()
                R.id.menu_about    -> showAbout()
            }
            true
        }
        popup.show()
    }

    private fun showTour() {
        requireActivity().supportFragmentManager.beginTransaction()
            .add(R.id.fragmentContainer, TourFragment(), "tour")
            .addToBackStack(null)
            .commit()
    }

    private fun showSettings() {
        SettingsBottomSheet().show(childFragmentManager, "settings")
    }

    private fun showAbout() {
        val version = runCatching {
            requireContext().packageManager
                .getPackageInfo(requireContext().packageName, 0).versionName
        }.getOrDefault("1.0.0")

        val message = buildString {
            append(getString(R.string.about_body))
            append("\n\n")
            append(getString(R.string.version))
            append(": ")
            append(version)
            append("\n\n")
            append(getString(R.string.privacy_title))
            append("\n")
            append(getString(R.string.privacy_body))
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.about_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.join_channel) { _, _ ->
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.channel_url))))
                }
            }
            .show()
    }

    // ── Name edit ─────────────────────────────────────────────────────────────

    private fun showEditNameDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_edit_name, null)
        val editText = dialogView.findViewById<TextInputEditText>(R.id.etNameInput)
        editText.setText(viewModel.uiState.value.myDisplayName)
        editText.selectAll()

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.set_your_name)
            .setView(dialogView)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                viewModel.setMyName(editText.text?.toString() ?: "")
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ── Background mode ───────────────────────────────────────────────────────

    private fun onBackgroundModeRequested() {
        val prefs = requireContext().getSharedPreferences("talki_prefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("bg_hint_shown", false)) {
            requestNotifPermAndStart()
            return
        }
        prefs.edit().putBoolean("bg_hint_shown", true).apply()

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.bg_hint_title)
            .setMessage(R.string.bg_hint_body)
            .setPositiveButton(R.string.bg_go_to_background) { _, _ ->
                pendingMoveToBackground = true
                requestNotifPermAndStart()
            }
            .setNeutralButton(R.string.bg_stay_in_app) { _, _ ->
                pendingMoveToBackground = false
                requestNotifPermAndStart()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun requestNotifPermAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                requireContext(), Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startBackgroundMode()
    }

    private fun startBackgroundMode() {
        viewModel.activateBackground()
        if (pendingMoveToBackground) {
            requireActivity().moveTaskToBack(true)
        }
    }

    private fun stopBackgroundMode() {
        viewModel.deactivateBackground()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
