package com.overlaymanager.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.CompoundButton
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class MainActivity : AppCompatActivity() {

    private lateinit var adapter: LayerAdapter
    private lateinit var recyclerView: RecyclerView
    private lateinit var emptyText: TextView
    private lateinit var masterSwitch: Switch
    private lateinit var autoStartSwitch: Switch

    private val overlayPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Settings.canDrawOverlays(this)) {
                startOverlayService()
            } else {
                Toast.makeText(this, R.string.overlay_permission_denied, Toast.LENGTH_LONG).show()
                masterSwitch.isChecked = false
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* no-op either way */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        recyclerView = findViewById(R.id.recyclerLayers)
        emptyText = findViewById(R.id.textEmpty)
        masterSwitch = findViewById(R.id.switchMaster)
        autoStartSwitch = findViewById(R.id.switchAutoStart)

        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = LayerAdapter(
            onEdit = { layer -> openEditor(layer.id) },
            onDelete = { layer -> deleteLayer(layer) },
            onToggleEnabled = { layer, checked -> toggleLayerEnabled(layer, checked) }
        )
        recyclerView.adapter = adapter

        findViewById<Button>(R.id.buttonAddLayer).setOnClickListener { openEditor(null) }

        val prefs = getSharedPreferences(Prefs.NAME, MODE_PRIVATE)
        autoStartSwitch.isChecked = prefs.getBoolean(Prefs.KEY_AUTO_START, false)
        autoStartSwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            prefs.edit().putBoolean(Prefs.KEY_AUTO_START, checked).apply()
        }

        masterSwitch.setOnCheckedChangeListener { _: CompoundButton, checked: Boolean ->
            if (checked) requestPermissionsAndStart() else stopOverlayService()
        }

        maybeRequestNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun refreshList() {
        val layers = LayerStore.load(this)
        adapter.submitList(layers)
        emptyText.visibility = if (layers.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openEditor(layerId: String?) {
        val intent = Intent(this, LayerEditActivity::class.java)
        layerId?.let { intent.putExtra(LayerEditActivity.EXTRA_LAYER_ID, it) }
        startActivity(intent)
    }

    private fun deleteLayer(layer: OverlayLayer) {
        val layers = LayerStore.load(this)
        layers.removeAll { it.id == layer.id }
        LayerStore.save(this, layers)
        refreshList()
        notifyServiceRefreshLayer(layer.id, removed = true)
    }

    private fun toggleLayerEnabled(layer: OverlayLayer, enabled: Boolean) {
        val layers = LayerStore.load(this)
        layers.find { it.id == layer.id }?.enabled = enabled
        LayerStore.save(this, layers)
        notifyServiceRefreshLayer(layer.id, removed = !enabled)
    }

    private fun requestPermissionsAndStart() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            // Below Android 6 (API 23), SYSTEM_ALERT_WINDOW is a normal permission
            // granted automatically at install time - there is no runtime prompt
            // and Settings.canDrawOverlays() doesn't even exist on these OS versions.
            startOverlayService()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            overlayPermissionLauncher.launch(intent)
        } else {
            startOverlayService()
        }
    }

    private fun maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun startOverlayService() {
        OverlayService.start(this)
        masterSwitch.isChecked = true
    }

    private fun stopOverlayService() {
        val intent = Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_STOP)
        startService(intent)
        masterSwitch.isChecked = false
    }

    private fun notifyServiceRefreshLayer(layerId: String, removed: Boolean) {
        val intent = Intent(this, OverlayService::class.java)
            .setAction(OverlayService.ACTION_REFRESH_LAYER)
            .putExtra(OverlayService.EXTRA_LAYER_ID, layerId)
        startService(intent)
    }
}
