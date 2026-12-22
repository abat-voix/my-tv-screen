package local.xiaomitv.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.AtomicFile
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors

class Wallpaper(private val activity: Activity) {
    private val stored = AtomicFile(File(activity.filesDir, "wallpaper.jpg"))
    private var image: ImageView? = null
    private var current: Bitmap? = null
    private var loaded = false

    fun attach(screen: FrameLayout) {
        val layer = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setColorFilter(0x8008131A.toInt(), android.graphics.PorterDuff.Mode.SRC_ATOP)
            setImageBitmap(current)
        }
        screen.addView(layer, MATCH_PARENT, MATCH_PARENT)
        image = layer
        if (!loaded) {
            loaded = true
            update {
                if (stored.baseFile.exists()) stored.openRead().use { BitmapFactory.decodeStream(it) }
                else null
            }
        }
    }

    fun choose(onTransparency: () -> Unit) {
        val transfer = activity.getExternalFilesDir(null)?.resolve("background.jpg")
        val options = mutableListOf(R.string.pick_photo, R.string.reset_photo, R.string.tile_transparency)
        if (transfer?.isFile == true) options.add(R.string.import_photo)
        AlertDialog.Builder(activity)
            .setTitle(R.string.wallpaper)
            .setItems(options.map { activity.getString(it) }.toTypedArray()) { _, index ->
                when (options[index]) {
                    R.string.pick_photo -> pick()
                    R.string.tile_transparency -> onTransparency()
                    R.string.reset_photo -> update {
                        stored.delete()
                        check(!stored.baseFile.exists())
                        null
                    }
                    R.string.import_photo -> transfer?.let { importPhoto(Uri.fromFile(it)) }
                }
            }
            .show()
    }

    private fun pick() {
        for (action in listOf(Intent.ACTION_OPEN_DOCUMENT, Intent.ACTION_GET_CONTENT, Intent.ACTION_PICK)) {
            val intent = Intent(action).setType("image/*")
            if (action != Intent.ACTION_PICK) intent.addCategory(Intent.CATEGORY_OPENABLE)
            try {
                activity.startActivityForResult(intent, REQUEST)
                return
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        Toast.makeText(activity, R.string.no_picker, Toast.LENGTH_LONG).show()
    }

    fun importPhoto(uri: Uri) = update {
        val photo = decode(uri)
        val output = stored.startWrite()
        try {
            check(photo.compress(Bitmap.CompressFormat.JPEG, 92, output))
            stored.finishWrite(output)
        } catch (error: Exception) {
            stored.failWrite(output)
            throw error
        }
        photo
    }

    private fun decode(uri: Uri): Bitmap {
        val resolver = activity.contentResolver
        if (Build.VERSION.SDK_INT >= 28) {
            val source = ImageDecoder.createSource(resolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = minOf(1.0, 1920.0 / info.size.width, 1080.0 / info.size.height)
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1)
                )
            }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, options) }
        options.inJustDecodeBounds = false
        while (options.outWidth / options.inSampleSize > 1920 ||
            options.outHeight / options.inSampleSize > 1080) {
            options.inSampleSize *= 2
        }
        return requireNotNull(resolver.openInputStream(uri).use {
            BitmapFactory.decodeStream(it, null, options)
        })
    }

    // Serialize reads, imports and resets even when Android recreates the activity.
    private fun update(operation: () -> Bitmap?) {
        worker.execute {
            val result = runCatching(operation)
            activity.runOnUiThread {
                if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
                result.onSuccess {
                    current = it
                    image?.setImageBitmap(it)
                }.onFailure {
                    Toast.makeText(activity, R.string.photo_error, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    companion object {
        const val REQUEST = 42
        private val worker = Executors.newSingleThreadExecutor()
    }
}
