package com.yasin.assistant

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider

/** Holds the result of one camera photo for the look_camera tool. */
object PhotoTaker {
    @Volatile
    var pending: kotlinx.coroutines.CompletableDeferred<String?>? = null
    @Volatile
    var useFront: Boolean = false
}

/**
 * Small invisible activity that opens the phone camera, saves the photo to the app cache
 * and completes the pending result. The camera app does the work, so no camera library is added.
 */
class TakePhotoActivity : ComponentActivity() {

    private var file: java.io.File? = null

    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val f = file
        if (result.resultCode == RESULT_OK && f != null && f.exists() && f.length() > 0) done(f.absolutePath)
        else done(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val f = java.io.File(cacheDir, "vision_${System.currentTimeMillis()}.jpg")
            file = f
            val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (PhotoTaker.useFront) {
                try { intent.putExtra("android.intent.extras.CAMERA_FACING", 1) } catch (e: Exception) {}
            }
            if (intent.resolveActivity(packageManager) == null) {
                done(null)
                return
            }
            launcher.launch(intent)
        } catch (e: Exception) {
            done(null)
        }
    }

    private fun done(path: String?) {
        val d = PhotoTaker.pending
        PhotoTaker.pending = null
        try { d?.complete(path) } catch (e: Exception) {}
        finish()
    }

    override fun onDestroy() {
        if (PhotoTaker.pending != null && isFinishing) {
            val d = PhotoTaker.pending
            PhotoTaker.pending = null
            try { d?.complete(null) } catch (e: Exception) {}
        }
        super.onDestroy()
    }
}
