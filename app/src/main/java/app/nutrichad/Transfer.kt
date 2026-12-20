package app.nutrichad

import java.io.*
import java.security.MessageDigest
import java.time.*
import java.util.zip.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable data class Photo(val id: String, val size: Int, val format: String = "jpg")
@Serializable data class Settings(val themes: List<String> = emptyList(), val active: String? = null,
    val goal: Int? = null, val workouts: List<Workout> = emptyList(), val workoutPercent: Int = 0,
    val proteinGoal: Long? = null, val fatGoal: Long? = null, val carbsGoal: Long? = null,
    val showPercent: Boolean = false, val pounds:Boolean=false, val goalPercent:Boolean=false,
    val grouping: Int = 0, val mealNames: List<String> = List(4) { "" },
    val starts: List<Int> = listOf(0,720,1080,1320),val retention: Int = 5,
    val removed: Set<String> = emptySet(), val hideChad:Boolean=false, val caffeineHours:Double=5.0,val caffeineTarget:Double=30.0) {
    fun macros() = listOf(proteinGoal,fatGoal,carbsGoal)
    init {
        require(caffeineHours.isFinite() && caffeineHours>0 && caffeineTarget.isFinite() && caffeineTarget>0)
        require(grouping in 0..2 && starts.size == 4 && mealNames.size == 4 && retention in 1..365)
        require(starts.all { it in 0..1439 } && starts.zipWithNext().all { it.first < it.second })
        require(mealNames.all { it.length <= 60 })
        require(macros().all { it == null || it in 1 until SCALE*100000000 })
        require(workoutPercent in 0..100)
        require(goal == null || goal in 1..99999)
        require(workouts.distinctBy { it.id }.size == workouts.size)
        workouts.forEach {
            LocalDate.parse(it.date)
            require(it.id.isNotBlank() && it.seconds > 0 && it.extra in 0..99999)
        }
    }
    fun target(day: String) = goal?.toLong()?.plus(workouts.filter { it.date == day }.sumOf { it.extra.toLong() })
}
@Serializable data class Archive(
    val version: Int, val scale: Long, val products: List<Product>, val batches: List<Batch>,
    val entries: List<Entry>, val photos: List<Photo>, val settings: Settings
) {
    fun checkData() {
        require(version == 1 && scale == SCALE)
        fun unique(ids: List<String>) = ids.toSet().also { keys ->
            require(keys.size == ids.size && keys.all { it.isNotBlank() && it.length <= 100 })
        }
        val media = unique(photos.map { it.id })
        photos.forEach { require(hashPattern.matches(it.id) && it.format == "jpg" && it.size in 1..524288) }
        val catalog = unique(products.map { it.id })
        val groups = unique(batches.map { it.id })
        unique(entries.map { it.id })
        batches.forEach {
            LocalDate.parse(it.diaryDay)
            ZoneId.of(it.zone)
            val date = OffsetDateTime.parse(it.iso)
            require(date.toInstant().toEpochMilli() == it.eatenAtMs && date.offset.totalSeconds == it.offsetSeconds)
        }
        products.forEach { Item(it).validate(); require(it.photoId == null || it.photoId in media) }
        entries.forEach {
            val p = it.item.snapshot
            it.item.validate()
            it.editedIso?.let { time -> OffsetDateTime.parse(time) }
            require(it.batchId in groups && p.id in catalog && (p.photoId == null || p.photoId in media))
        }
        val byBatch = entries.groupBy { it.batchId }
        require(byBatch.keys == groups)
        byBatch.values.forEach { rows -> require(rows.map { it.position }.sorted() == rows.indices.toList()) }
        require(settings.active == null || settings.active in settings.themes)
    }
}
private val hashPattern = Regex("[0-9a-f]{64}")
fun ByteArray.digest() = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }
fun InputStream.limited(max: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        require(result.size()+n <= max) { "too_large" }
        result.write(buffer,0,n)
    }
    return result.toByteArray()
}
data class Restore(val data: Archive, val missing: Int)
object Transfer {
    private val format = Json { encodeDefaults = true }
    fun write(file: File, data: Archive, photo: (String) -> ByteArray) {
        data.checkData()
        ZipOutputStream(file.outputStream().buffered()).use { z ->
            z.putNextEntry(ZipEntry("nutrichad.json"))
            z.write(format.encodeToString(data).encodeToByteArray())
            for (p in data.photos) {
                z.putNextEntry(ZipEntry("photos/${p.id}.jpg"))
                z.write(photo(p.id))
            }
        }
        require(read(file).missing == 0)
    }

    fun read(file: File, local: List<Photo> = emptyList(), save: (String,ByteArray) -> Unit = { _,_ -> }): Restore = ZipFile(file).use { z ->
        val paths = mutableSetOf<String>()
        val allowed = Regex("photos/[0-9a-f]{64}\\.jpg")
        var size = 0L
        z.entries().asSequence().forEach {
            require(paths.add(it.name) && (it.name == "nutrichad.json" || allowed.matches(it.name)))
            require(it.size in 0..67108864L)
            size += it.size
            require(size <= 536870912 && paths.size <= 20001)
        }
        val manifest = requireNotNull(z.getEntry("nutrichad.json"))
        fun bytes(entry: ZipEntry, limit: Int) = z.getInputStream(entry).use { it.limited(limit) }.also {
            require(CRC32().apply { update(it) }.value == entry.crc)
        }
        val a = Json.decodeFromString<Archive>(bytes(manifest,67108864).decodeToString(throwOnInvalidSequence = true))
        a.checkData()
        val valid = a.photos.filter { p ->
            val b = try { z.getEntry("photos/${p.id}.jpg")?.let { bytes(it,524288) } }
                catch (_: IOException) { null } catch (_: IllegalArgumentException) { null }
            if (b != null && b.size == p.size && b.digest() == p.id) {
                save(p.id,b)
                true
            } else false
        }
        val ids = (valid+local).map { it.id }.toSet()
        fun Product.clean() = copy(photoId = photoId?.takeIf { it in ids })
        Restore(a.copy(products = a.products.map { it.clean() }, photos = valid,
            entries = a.entries.map { it.copy(item = it.item.copy(snapshot = it.item.snapshot.clean())) }),
            a.photos.size-valid.size)
    }
}
