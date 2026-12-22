package dev.neki

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow

val Context.store by preferencesDataStore("neki")
internal val Context.learningStore by preferencesDataStore("learning")
internal val learningEnabled = booleanPreferencesKey("enabled")
internal val learnedCounts = stringSetPreferencesKey("counts")
val seed = intPreferencesKey("seed")
val mode = intPreferencesKey("mode")
const val DEFAULT_ROW_HEIGHT = 58
val touchOffset = intPreferencesKey("touchOffset")
val height = intPreferencesKey("height")
val recent = stringPreferencesKey("recent")
val personalWords = stringSetPreferencesKey("personalWords")
val radius = intPreferencesKey("radius")
val spacing = intPreferencesKey("spacing")
val holdTime = intPreferencesKey("holdTime")
val keyFont = intPreferencesKey("keyFont")
val deleteSpeed = intPreferencesKey("deleteSpeed")
val bottomSpace = intPreferencesKey("bottomSpace")
val strength = intPreferencesKey("strength")
val flags = listOf("Цвета обоев", "Границы клавиш", "Ряд цифр", "Вибрация",
    "Звук", "Caps Lock двойным нажатием", "Автоисправление", "История буфера",
    "Заглавные в начале предложения", "Точка двойным пробелом", "Предлагать вставку",
    "Превью при нажатии", "Подсказки слов", "Следующее слово", "Пробел после запятой",
    "Пробел после точки", "Пробел после !", "Пробел после ?", "Пробел после двоеточия",
    "Пробел после точки с запятой", "Пробел после многоточия")
private val defaultFlags = setOf(0,3,5,7,8,9,10,11,12,13,14,16,17,18,19,20)
private val flagKeys = flags.map { booleanPreferencesKey(it) }
fun Preferences.enabled(i: Int) = this[flagKeys[i]] ?: (i in defaultFlags)

@Entity
data class Clip(@PrimaryKey(autoGenerate = true) val id: Long = 0, val pinned: Boolean = false)

@Entity(primaryKeys = ["owner","position"], foreignKeys = [
    ForeignKey(entity = Clip::class, parentColumns = ["id"], childColumns = ["owner"],
        onDelete = ForeignKey.CASCADE)
])
data class Part(val owner: Long, val position: Int, val bytes: ByteArray)

data class Entry(@Embedded val clip: Clip,
    @Relation(parentColumn = "id", entityColumn = "owner") val parts: List<Part>) {
    fun content() = buildString {
        parts.sortedBy { it.position }.forEach { append(String(it.bytes, Charsets.UTF_8)) }
    }
}

data class ClipPreview(@Embedded val clip: Clip, val preview: String)

@Dao
abstract class History {
    @Query("""SELECT Clip.*, substr(CAST(Part.bytes AS TEXT), 1, 180) AS preview
        FROM Clip JOIN Part ON Clip.id = Part.owner AND Part.position = 0
        ORDER BY Clip.pinned DESC, Clip.id DESC""")
    abstract fun observe(): Flow<List<ClipPreview>>

    @Transaction
    @Query("SELECT * FROM Clip WHERE id = :id")
    abstract suspend fun read(id: Long): Entry?

    @Insert abstract suspend fun insert(clip: Clip): Long
    @Insert abstract suspend fun write(part: Part)
    @Update abstract suspend fun update(clip: Clip)
    @Delete abstract suspend fun delete(clip: Clip)
    @Query("DELETE FROM Clip WHERE pinned = 0") abstract suspend fun clear()
    @Transaction
    @Query("SELECT * FROM Clip ORDER BY id DESC LIMIT 1") abstract suspend fun latest(): Entry?

    @Transaction
    open suspend fun save(text: String) {
        if (latest()?.content() == text) return
        val id = insert(Clip())
        var start = 0
        while (start < text.length) {
            var end = minOf(start + 32000, text.length)
            if (end < text.length && text[end - 1].isHighSurrogate()) end--
            write(Part(id, start, text.substring(start, end).toByteArray()))
            start = end
        }
    }
}

@Database(entities = [Clip::class, Part::class], version = 1, exportSchema = false)
abstract class DatabaseFile : RoomDatabase() {
    abstract fun history(): History
}
