package com.occludeck.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.occludeck.data.export.AnkiDroidExporter

/**
 * Invisible trampoline Activity used when the Floating Assistant needs a fresh
 * MediaProjection screen-capture grant or AnkiDroid database runtime permission while
 * the user is reading inside another app (such as a PDF viewer).
 */
class FloatingPermissionActivity : ComponentActivity() {

    private var mode: String = MODE_MEDIA_PROJECTION

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, FloatingOccluderService::class.java).apply {
                action = FloatingOccluderService.ACTION_REFRESH_PROJECTION_AND_CAPTURE
                putExtra(FloatingOccluderService.EXTRA_PROJECTION_RESULT_CODE, result.resultCode)
                putExtra(FloatingOccluderService.EXTRA_PROJECTION_DATA, data)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        }
        finish()
    }

    private val ankiPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val serviceIntent = Intent(this, FloatingOccluderService::class.java).apply {
            action = FloatingOccluderService.ACTION_ANKI_PERMISSION_RESULT
            putExtra(FloatingOccluderService.EXTRA_ANKI_PERMISSION_GRANTED, granted)
        }
        startService(serviceIntent)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_MEDIA_PROJECTION
        when (mode) {
            MODE_MEDIA_PROJECTION -> {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(manager.createScreenCaptureIntent())
            }
            MODE_ANKI_PERMISSION -> {
                ankiPermissionLauncher.launch(AnkiDroidExporter.ANKI_PERMISSION)
            }
            else -> finish()
        }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_MEDIA_PROJECTION = "media_projection"
        const val MODE_ANKI_PERMISSION = "anki_permission"

        fun launchForMediaProjection(context: Context) {
            val intent = Intent(context, FloatingPermissionActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_MEDIA_PROJECTION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(intent)
        }

        fun launchForAnkiPermission(context: Context) {
            val intent = Intent(context, FloatingPermissionActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_ANKI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(intent)
        }
    }
}
