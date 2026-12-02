package com.talkiwalkie.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.talkiwalkie.R
import com.talkiwalkie.databinding.BottomSheetSettingsBinding

class SettingsBottomSheet : BottomSheetDialogFragment() {

    private var _binding: BottomSheetSettingsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // ── Language ─────────────────────────────────────────────────────────────
        val currentLang = AppCompatDelegate.getApplicationLocales().get(0)?.language ?: "en"
        binding.rgLanguage.check(if (currentLang == "fa") R.id.rbFarsi else R.id.rbEnglish)

        binding.rgLanguage.setOnCheckedChangeListener { _, checkedId ->
            val tag = if (checkedId == R.id.rbFarsi) "fa" else "en"
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        }

        // ── Theme ─────────────────────────────────────────────────────────────────
        val prefs = requireContext().getSharedPreferences("talki_prefs", Context.MODE_PRIVATE)
        val savedMode = prefs.getInt("theme_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        binding.rgTheme.check(
            when (savedMode) {
                AppCompatDelegate.MODE_NIGHT_NO  -> R.id.rbLight
                AppCompatDelegate.MODE_NIGHT_YES -> R.id.rbDark
                else                             -> R.id.rbSystem
            }
        )

        binding.rgTheme.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbLight -> AppCompatDelegate.MODE_NIGHT_NO
                R.id.rbDark  -> AppCompatDelegate.MODE_NIGHT_YES
                else         -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            prefs.edit().putInt("theme_mode", mode).apply()
            AppCompatDelegate.setDefaultNightMode(mode)
        }

    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
