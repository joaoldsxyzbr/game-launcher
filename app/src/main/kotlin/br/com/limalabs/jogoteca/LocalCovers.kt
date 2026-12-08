package br.com.limalabs.jogoteca

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Covers are imported into private local storage; no media permission or network is used. */
internal class LocalCovers(private val activity: Activity) : AutoCloseable {
    private val io = Executors.newSingleThreadExecutor()
    private val directory = File(activity.filesDir, "covers")
    private val cache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val requests = mutableMapOf<String, MutableList<WeakReference<ImageView>>>()
    private val missing = mutableSetOf<String>()
    private val showing = java.util.WeakHashMap<ImageView, String>()
    private val bindings = java.util.WeakHashMap<ImageView, String>()

    private fun file(id: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(directory, name + ".jpg")
    }

    private fun paint(id: String, target: ImageView, bitmap: Bitmap) {
        showing[target] = id
        target.scaleType = ImageView.ScaleType.CENTER_CROP
        target.setImageBitmap(bitmap)
    }

    fun reset(view: ImageView) { bindings.remove(view); showing.remove(view) }

    fun isShowing(view: ImageView, id: String) = showing[view] == id

    fun show(id: String, view: ImageView) {
        bindings[view] = id
        cache.get(id)?.let { paint(id, view, it); return }
        if (id in missing) return
        val waiters = requests[id]
        if (waiters != null) {
            if (waiters.none { it.get() === view }) waiters.add(WeakReference(view))
            return
        }
        requests[id] = mutableListOf(WeakReference(view))
        io.execute {
            val image = runCatching { BitmapFactory.decodeFile(file(id).absolutePath) }.getOrNull()
            activity.runOnUiThread {
                val targets = requests.remove(id)
                if (activity.isDestroyed) return@runOnUiThread
                if (image == null) {
                    missing.add(id)
                    return@runOnUiThread
                }
                cache.put(id, image)
                targets?.forEach { ref ->
                    val target = ref.get()
                    if (target != null && bindings[target] == id) paint(id, target, image)
                }
            }
        }
    }

    fun importImage(id: String, uri: Uri, done: (Boolean) -> Unit) {
        io.execute {
            val ok = runCatching {
                if (!directory.isDirectory && !directory.mkdirs()) error("storage unavailable")
                val source = File.createTempFile("import-", ".img", directory)
                val thumb = File.createTempFile("cover-", ".jpg", directory)
                try {
                    activity.contentResolver.openInputStream(uri)?.use { input ->
                        source.outputStream().use { output ->
                            val buffer = ByteArray(32768)
                            var total = 0
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                require(total <= 16 * 1024 * 1024)
                                output.write(buffer, 0, read)
                            }
                        }
                    } ?: error("image unavailable")
                    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
                        val width = info.size.width
                        val height = info.size.height
                        require(width in 1..20000 && height in 1..20000)
                        val scale = minOf(1f, 720f / maxOf(width, height))
                        decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1),
                            (height * scale).roundToInt().coerceAtLeast(1))
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                    thumb.outputStream().use { output -> check(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)) }
                    check(thumb.renameTo(file(id)))
                } finally {
                    source.delete()
                    thumb.delete()
                }
            }.isSuccess
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                cache.remove(id)
                missing.remove(id)
                done(ok)
            }
        }
    }

    fun remove(id: String, done: () -> Unit) {
        io.execute {
            val cover = file(id)
            if (cover.isFile) cover.delete()
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                cache.remove(id)
                missing.remove(id)
                done()
            }
        }
    }

    override fun close() {
        io.shutdownNow()
        cache.evictAll()
        missing.clear()
        bindings.clear()
        showing.clear()
        requests.clear()
    }
}
