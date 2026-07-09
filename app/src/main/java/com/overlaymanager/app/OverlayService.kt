package com.overlaymanager.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import android.graphics.ImageDecoder

/**
 * The Foreground Service is the Android equivalent of the always-running Windows
 * process: it owns every layered overlay window and keeps them on screen
 * regardless of which app currently has focus, exactly like the WS_EX_LAYERED /
 * WS_EX_TOPMOST windows in the original app.
 *
 * A persistent notification replaces the Windows tray icon, with quick actions
 * to show/hide everything at once (the Ctrl+Alt+H equivalent) and to reopen the app.
 */
class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private val activeViews = mutableMapOf<String, ImageView>()
    private var allHidden = false

    companion object {
        const val CHANNEL_ID = "overlay_manager_channel"
        const val NOTIFICATION_ID = 1

        const val ACTION_REFRESH_LAYER = "com.overlaymanager.app.REFRESH_LAYER"   // live preview of one layer while editing
        const val ACTION_REFRESH_ALL = "com.overlaymanager.app.REFRESH_ALL"       // reload every layer from disk
        const val ACTION_TOGGLE_ALL = "com.overlaymanager.app.TOGGLE_ALL"         // Ctrl+Alt+H equivalent
        const val ACTION_STOP = "com.overlaymanager.app.STOP"

        const val EXTRA_LAYER_ID = "layer_id"

        fun start(context: Context) {
            val intent = Intent(context, OverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, buildNotification())
        }
        redrawAllLayers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REFRESH_LAYER -> {
                val id = intent.getStringExtra(EXTRA_LAYER_ID)
                val layer = LayerStore.load(this).find { it.id == id }
                if (layer != null) addOrUpdateLayerView(layer) else id?.let { removeLayerView(it) }
            }
            ACTION_REFRESH_ALL -> redrawAllLayers()
            ACTION_TOGGLE_ALL -> toggleAllVisibility()
            ACTION_STOP -> {
                stopSelf()
            }
            else -> redrawAllLayers()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        activeViews.keys.toList().forEach { removeLayerView(it) }
        super.onDestroy()
    }

    // ---- core rendering -----------------------------------------------------

    private fun redrawAllLayers() {
        val layers = LayerStore.load(this)
        val currentIds = layers.map { it.id }.toSet()
        // remove views for layers that no longer exist
        activeViews.keys.filter { it !in currentIds }.toList().forEach { removeLayerView(it) }
        // add/update the rest
        layers.forEach { layer ->
            if (layer.enabled && !allHidden) addOrUpdateLayerView(layer) else removeLayerView(layer.id)
        }
    }

    private fun toggleAllVisibility() {
        allHidden = !allHidden
        redrawAllLayers()
    }

    private fun addOrUpdateLayerView(layer: OverlayLayer) {
        removeLayerView(layer.id) // simplest correct approach: rebuild the view on every change

        val uriString = layer.imageUri ?: return
        val imageView = ImageView(this)

        try {
            val uri = Uri.parse(uriString)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(contentResolver, uri)
                val drawable = ImageDecoder.decodeDrawable(source) { decoder, _, _ ->
                    decoder.isMutableRequired = true
                }
                imageView.setImageDrawable(drawable)
                // Animated GIFs decode straight into AnimatedImageDrawable and loop
                // automatically - equivalent of the frame-timer loop in the original
                // app, but handled natively by the platform.
                if (drawable is AnimatedImageDrawable) {
                    drawable.start()
                }
            } else {
                val stream = contentResolver.openInputStream(uri)
                imageView.setImageBitmap(android.graphics.BitmapFactory.decodeStream(stream))
                stream?.close()
            }
        } catch (e: Exception) {
            return // missing/unreadable file - skip this layer rather than crash the service
        }

        imageView.imageAlpha = layer.alpha.coerceIn(0, 255)
        layer.tintColor?.let {
            imageView.setColorFilter(it, PorterDuff.Mode.SRC_ATOP)
        }

        val params = buildLayoutParams(layer)
        try {
            windowManager.addView(imageView, params)
            activeViews[layer.id] = imageView
        } catch (e: Exception) {
            // most likely SYSTEM_ALERT_WINDOW permission missing - caller should check
            // Settings.canDrawOverlays(context) before starting the service
        }
    }

    private fun removeLayerView(id: String) {
        activeViews.remove(id)?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
    }

    private fun buildLayoutParams(layer: OverlayLayer): WindowManager.LayoutParams {
        val overlayType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        // FLAG_NOT_TOUCHABLE = click-through (equivalent of WS_EX_TRANSPARENT).
        // Unlocked layers stay touchable so they could be dragged from an
        // editing surface in a future version of LayerEditActivity.
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (layer.locked) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }

        val params = WindowManager.LayoutParams(
            layer.widthPx,
            layer.heightPx,
            overlayType,
            flags,
            PixelFormat.TRANSLUCENT
        )

        val metrics: DisplayMetrics = resources.displayMetrics
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels

        val offsetXPx = (layer.offsetXPercent / 100f * screenW).toInt()
        val offsetYPx = (layer.offsetYPercent / 100f * screenH).toInt()

        params.gravity = when (layer.anchorV) {
            AnchorV.TOP -> Gravity.TOP
            AnchorV.MIDDLE -> Gravity.CENTER_VERTICAL
            AnchorV.BOTTOM -> Gravity.BOTTOM
        } or when (layer.anchorH) {
            AnchorH.LEFT -> Gravity.START
            AnchorH.CENTER -> Gravity.CENTER_HORIZONTAL
            AnchorH.RIGHT -> Gravity.END
        }

        params.x = if (layer.anchorH == AnchorH.CENTER) 0 else offsetXPx
        params.y = if (layer.anchorV == AnchorV.MIDDLE) 0 else offsetYPx

        return params
    }

    // ---- notification (tray icon equivalent) --------------------------------

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val openAppPending = PendingIntent.getActivity(
            this, 0, openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val toggleIntent = Intent(this, OverlayService::class.java).setAction(ACTION_TOGGLE_ALL)
        val togglePending = PendingIntent.getService(
            this, 1, toggleIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, OverlayService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 2, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(openAppPending)
            .addAction(0, getString(R.string.action_toggle_all), togglePending)
            .addAction(0, getString(R.string.action_stop), stopPending)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
