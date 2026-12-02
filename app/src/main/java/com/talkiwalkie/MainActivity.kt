package com.talkiwalkie

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.talkiwalkie.databinding.ActivityMainBinding
import com.talkiwalkie.ui.LobbyFragment

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val requiredPermissions: Array<String>
        get() = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            // No location permission — SSID display is cosmetic; discovery uses mDNS only
        }.toTypedArray()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            showLobby()
        } else {
            showPermissionDenied()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnRetryPermission.setOnClickListener {
            requestPermissions()
        }

        if (allPermissionsGranted()) {
            showLobby()
        } else {
            requestPermissions()
        }
    }

    private fun allPermissionsGranted() = requiredPermissions.all { perm ->
        ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissions() {
        permissionLauncher.launch(requiredPermissions)
    }

    private fun showLobby() {
        binding.permissionDeniedView.visibility = View.GONE
        if (supportFragmentManager.findFragmentByTag("lobby") == null) {
            supportFragmentManager.beginTransaction()
                .replace(binding.fragmentContainer.id, LobbyFragment(), "lobby")
                .commit()
        }
    }

    private fun showPermissionDenied() {
        binding.permissionDeniedView.visibility = View.VISIBLE
    }
}
