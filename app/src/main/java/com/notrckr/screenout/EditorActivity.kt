package com.notrckr.screenout

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.IOException
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.notrckr.screenout.databinding.ActivityEditorBinding

/**
 * Built-in crop and markup. Saving always writes a new PNG and leaves the original in place.
 */
class EditorActivity : AppCompatActivity() {
    private lateinit var binding: ActivityEditorBinding
    private var imageUri: Uri? = null
    private var source: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        imageUri = uri
        enableEdgeToEdge()
        binding = ActivityEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.editorRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val bitmap = load(uri)
        if (bitmap == null) {
            Toast.makeText(this, R.string.screenshot_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        source = bitmap
        binding.markup.setImage(bitmap)
        wireTools()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.markup.hasEdits()) confirmDiscard() else finish()
            }
        })
    }

    override fun onDestroy() {
        source = null
        super.onDestroy()
    }

    private fun wireTools() {
        binding.drawModeButton.setOnClickListener { setMode(MarkupView.Mode.Draw) }
        binding.cropModeButton.setOnClickListener { setMode(MarkupView.Mode.Crop) }
        binding.undoButton.setOnClickListener { binding.markup.undo() }
        binding.saveButton.setOnClickListener { saveCopy() }
        binding.openWithButton.setOnClickListener { openWith() }
        val density = resources.displayMetrics.density
        binding.inkWhite.setOnClickListener { binding.markup.inkColor = 0xFFFFFFFF.toInt() }
        binding.inkBlack.setOnClickListener { binding.markup.inkColor = 0xFF1B1B1F.toInt() }
        binding.inkRed.setOnClickListener { binding.markup.inkColor = 0xFFE53935.toInt() }
        binding.inkYellow.setOnClickListener { binding.markup.inkColor = 0xFFFDD835.toInt() }
        binding.inkBlue.setOnClickListener { binding.markup.inkColor = 0xFF1E88E5.toInt() }
        binding.strokeSmall.setOnClickListener { binding.markup.inkWidthPx = 4f * density }
        binding.strokeMedium.setOnClickListener { binding.markup.inkWidthPx = 10f * density }
        binding.strokeLarge.setOnClickListener { binding.markup.inkWidthPx = 18f * density }
        binding.aspectFree.setOnClickListener { binding.markup.setCropPreset(null) }
        binding.aspectSquare.setOnClickListener { binding.markup.setCropPreset(1f) }
        binding.aspectFourThree.setOnClickListener { binding.markup.setCropPreset(4f / 3f) }
        binding.aspectSixteenNine.setOnClickListener { binding.markup.setCropPreset(16f / 9f) }
        binding.aspectNineSixteen.setOnClickListener { binding.markup.setCropPreset(9f / 16f) }
        binding.markup.inkWidthPx = 10f * density
        setMode(MarkupView.Mode.Draw)
    }

    private fun setMode(mode: MarkupView.Mode) {
        binding.markup.mode = mode
        val drawing = mode == MarkupView.Mode.Draw
        binding.drawOptions.visibility = if (drawing) View.VISIBLE else View.GONE
        binding.cropOptions.visibility = if (drawing) View.GONE else View.VISIBLE
    }

    private fun saveCopy() {
        val edited = binding.markup.render()
        val saved = ScreenshotStore.save(this, edited)
        edited.recycle()
        if (saved == null) {
            Toast.makeText(this, R.string.editor_save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, R.string.editor_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun openWith() {
        val uri = imageUri ?: return
        val edit = ScreenshotIntents.externalEdit(this, uri)
        try {
            startActivity(Intent.createChooser(edit, getString(R.string.editor_open_with)))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.editor_no_external, Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmDiscard() {
        AlertDialog.Builder(this)
            .setMessage(R.string.editor_discard_message)
            .setNegativeButton(R.string.editor_keep_editing, null)
            .setPositiveButton(R.string.editor_discard) { _, _ -> finish() }
            .show()
    }

    private fun load(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = BitmapSample.sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE)
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }

    companion object {
        private const val MAX_EDGE = 8192

        fun intent(context: android.content.Context, uri: Uri): Intent {
            return Intent(context, EditorActivity::class.java).apply {
                data = uri
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
}
