package app.nutrichad

import android.content.ContentResolver
import android.graphics.*
import android.net.Uri
import java.io.*
import java.util.concurrent.atomic.AtomicReference

class ImportGate {
    private val stage = AtomicReference("reading")
    fun cancel() = stage.compareAndSet("reading","cancelled")
    fun check() = check(stage.get() != "cancelled") { "Импорт отменён" }
    fun commit() = check(stage.compareAndSet("reading","commit")) { "Импорт отменён" }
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
        val stream = ByteArrayOutputStream()
        require(bitmap.compress(Bitmap.CompressFormat.JPEG,88,stream))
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
    fun restore(uri: Uri, themes: Themes, gate: ImportGate): Int {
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
                            "Лимит ZIP 512 МБ. Для копии требуется ещё ${2*size/1048576+16} МБ"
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
                "Для восстановления требуется ${reserve/1048576+1} МБ свободного места"
            }
            return store.restore(file,{ themes.resolve(it) },gate::commit)
        } finally { file.delete() }
    }
}
