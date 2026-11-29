package com.notrckr.screenout

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.notrckr.screenout.databinding.ActivityPreviewBinding

/** Full screenshot with share and delete. Opened from the thumbnail or the save notification. */
class PreviewActivity : AppCompatActivity() {
    private lateinit var binding: ActivityPreviewBinding
    private var imageUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        if (uri == null) {
            finish()
            return
        }
        imageUri = uri
        binding = ActivityPreviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val bitmap = loadSampled(uri)
        if (bitmap == null) {
            Toast.makeText(this, R.string.screenshot_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        binding.preview.setImageBitmap(bitmap)
        binding.shareButton.setOnClickListener { share(uri) }
        binding.deleteButton.setOnClickListener { delete(uri) }
    }

    private fun loadSampled(uri: Uri): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_EDGE || bounds.outHeight / sample > MAX_EDGE) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, options)
        }
    }

    private fun share(uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newUri(contentResolver, "screenshot", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, getString(R.string.share_screenshot)))
    }

    private fun delete(uri: Uri) {
        val removed = ScreenshotStore.delete(this, uri)
        Toast.makeText(
            this,
            if (removed) R.string.screenshot_deleted else R.string.screenshot_delete_failed,
            Toast.LENGTH_SHORT,
        ).show()
        if (removed) finish()
    }

    companion object {
        private const val MAX_EDGE = 1600

        fun intent(context: android.content.Context, uri: Uri): Intent {
            return Intent(context, PreviewActivity::class.java).apply {
                data = uri
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
}
