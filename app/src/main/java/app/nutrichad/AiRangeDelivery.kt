package app.nutrichad

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.OutputStream

internal fun writeAiRangeDocument(context:Context,destination:Uri,write:(OutputStream)->Unit) {
    requireNotNull(context.contentResolver.openOutputStream(destination,"wt")).use(write)
}

internal fun prepareAiRangeShare(context:Context,range:AiDateRange,write:(OutputStream)->Unit):Intent {
    val cache=File(context.cacheDir,"day-images/ai-cache").apply { mkdirs() }
    // Same private grant boundary as Share Day. Prune only our own expired files.
    cache.listFiles()?.filter { it.isDirectory && it.name.startsWith("ai-") &&
        it.lastModified()<System.currentTimeMillis()-86_400_000 }?.forEach { old ->
        old.listFiles()?.filter { it.isFile && it.name.startsWith("NutriChad-AI-") &&
            it.extension=="txt" }?.forEach { it.delete() }
        old.delete()
    }
    val dir=kotlin.io.path.createTempDirectory(cache.toPath(),"ai-").toFile()
    val file=File(dir,range.fileName)
    try {
        file.outputStream().use(write)
        val uri=FileProvider.getUriForFile(context,context.packageName+".days",file)
        return Intent(Intent.ACTION_SEND).apply {
            type="text/plain"
            putExtra(Intent.EXTRA_TITLE,range.fileName)
            putExtra(Intent.EXTRA_STREAM,uri)
            clipData=ClipData.newUri(context.contentResolver,range.fileName,uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } catch (e:Exception) {
        file.delete()
        dir.delete()
        throw e
    }
}
