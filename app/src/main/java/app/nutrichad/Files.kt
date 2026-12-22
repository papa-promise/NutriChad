package app.nutrichad

import android.content.ContentResolver
import android.graphics.*
import android.net.Uri
import android.media.ExifInterface
import java.io.*
import java.util.concurrent.atomic.AtomicReference

class ImportGate {
    private val stage = AtomicReference("reading")
    fun cancel() = stage.compareAndSet("reading","cancelled")
    fun check() = check(stage.get() != "cancelled") { "cancelled" }
    fun commit() = check(stage.compareAndSet("reading","commit")) { "cancelled" }
}
class Files(private val resolver: ContentResolver,private val store: Store) {
    private fun input(uri: Uri) = requireNotNull(resolver.openInputStream(uri))
    fun photo(uri: Uri): String {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        input(uri).use { BitmapFactory.decodeStream(it,null,opts) }
        require(opts.outWidth > 0 && opts.outHeight > 0)
        opts.inJustDecodeBounds = false
        opts.inSampleSize = 1
        while (maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize > 512) opts.inSampleSize *= 2
        val bitmap = requireNotNull(input(uri).use { BitmapFactory.decodeStream(it,null,opts) })
        // Bake orientation into pixels once, before JPEG encoding drops the EXIF tag.
        val orientation = input(uri).use {
            try {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
            } catch (_: IOException) {
                ExifInterface.ORIENTATION_UNDEFINED
            }
        }
        val transform = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> transform.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> transform.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> transform.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                transform.setRotate(90f)
                transform.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> transform.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                transform.setRotate(90f)
                transform.postScale(1f, -1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> transform.setRotate(270f)
        }
        val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, false)
        val stream = ByteArrayOutputStream()
        require(upright.compress(Bitmap.CompressFormat.JPEG,88,stream))
        val bytes = stream.toByteArray()
        val id = bytes.digest()
        store.temp(id).writeBytes(bytes)
        return id
    }
    fun theme(uri: Uri) = input(uri).use { it.limited(65536).decodeToString(throwOnInvalidSequence = true) }
    fun export(uri: Uri) {
        val file = File.createTempFile("out",".zip",store.cache)
        try {
            store.export(file)
            requireNotNull(resolver.openOutputStream(uri,"wt")).use { out -> file.inputStream().use { it.copyTo(out) } }
        } finally { file.delete() }
    }
    fun prepare(uri: Uri, themes: Themes, gate: ImportGate): Plan {
        val file = File.createTempFile("restore",".zip",store.cache)
        try {
            input(uri).use { source ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(65536)
                    var size = 0L
                    while (true) {
                        gate.check()
                        val n = source.read(buffer)
                        if (n < 0) break
                        size += n
                        require(size <= 536870912 && android.os.StatFs(store.cache.path).availableBytes > 2*size + 16777216) {
                            "copy_space:${2*size/1048576+16}"
                        }
                        out.write(buffer,0,n)
                    }
                }
            }
            val expanded = java.util.zip.ZipFile(file).use { zip ->
                zip.entries().asSequence().sumOf { entry ->
                    require(entry.size in 0..67108864L)
                    entry.size
                }
            }
            val reserve = 3*expanded + 16777216
            require(android.os.StatFs(store.cache.path).availableBytes > reserve) {
                "restore_space:${reserve/1048576+1}"
            }
            val plan = store.inspect(file) { themes.resolve(it) }
            gate.check()
            return plan
        } catch (e: Exception) { file.delete(); throw e }
    }
}
