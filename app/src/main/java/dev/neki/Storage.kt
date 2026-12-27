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
internal val macroData = stringPreferencesKey("macros")
internal val calculateOnSpace = booleanPreferencesKey("calculateOnSpace")
internal val calculate = booleanPreferencesKey("calculator")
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
private val defaultFlags = setOf(0,3,5,6,7,8,9,10,11,12,13,14,16,17,18,19,20)
private val flagKeys = flags.map { booleanPreferencesKey(it) }
fun Preferences.enabled(i: Int) = this[flagKeys[i]] ?: (i in defaultFlags)

@Entity
data class Clip(@PrimaryKey(autoGenerate = true) val id: Long = 0, val pinned: Boolean = false,
    @ColumnInfo(defaultValue = "0") val created: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    @ColumnInfo(defaultValue = "''") val folder: String = "",
    @ColumnInfo(defaultValue = "''") val image: String = "",
    @ColumnInfo(defaultValue = "0") val screenshot: Boolean = false)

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
    @Query("""SELECT Clip.*, COALESCE(substr(CAST(Part.bytes AS TEXT), 1, 180), '') AS preview
        FROM Clip LEFT JOIN Part ON Clip.id = Part.owner AND Part.position = 0
        ORDER BY Clip.pinned DESC, Clip.created DESC, Clip.id DESC""")
    abstract fun observe(): Flow<List<ClipPreview>>

    @Transaction
    @Query("SELECT * FROM Clip WHERE id = :id")
    abstract suspend fun read(id: Long): Entry?

    @Insert abstract suspend fun insert(clip: Clip): Long
    @Insert abstract suspend fun write(part: Part)
    @Query("UPDATE Clip SET pinned = NOT pinned WHERE id = :id")
    abstract suspend fun pin(id: Long)
    @Query("UPDATE Clip SET favorite = NOT favorite WHERE id = :id")
    abstract suspend fun favorite(id: Long)
    @Query("UPDATE Clip SET folder = :folder WHERE id = :id")
    abstract suspend fun move(id: Long,folder: String): Int
    @Query("DELETE FROM Part WHERE owner = :id")
    abstract suspend fun dropParts(id: Long)
    @Transaction
    @Query("SELECT * FROM Clip ORDER BY id DESC LIMIT 1") abstract suspend fun latest(): Entry?

    @Query("SELECT * FROM Clip WHERE id = :id OR (:id = 0 AND pinned = 0 AND favorite = 0 AND created < :before)")
    abstract suspend fun candidates(id: Long,before: Long): List<Clip>
    @Query("DELETE FROM Clip WHERE id = :id")
    abstract suspend fun delete(id: Long)
    @Transaction
    open suspend fun removeEntries(id: Long,before: Long): List<String> {
        val rows = candidates(id,before)
        rows.forEach { delete(it.id) }
        return rows.map { it.image }.filter { it.isNotEmpty() }
    }

    @Transaction
    open suspend fun replace(id: Long,text: String?,folder: String): Boolean {
        if (move(id,folder) == 0) return false
        if (text != null) {
            require(text.isNotEmpty())
            dropParts(id)
            writeText(id,text)
        }
        return true
    }

    @Transaction
    open suspend fun save(text: String): Long {
        require(text.isNotEmpty())
        val last = latest()
        if (last != null && last.content() == text) return last.clip.id
        val id = insert(Clip())
        writeText(id,text)
        return id
    }

    protected suspend fun writeText(id: Long,text: String) {
        var start = 0
        while (start < text.length) {
            val end = text.chunkEnd(start)
            write(Part(id, start, text.substring(start, end).toByteArray()))
            start = end
        }
    }
}

@Database(entities = [Clip::class, Part::class], version = 2, exportSchema = false)
abstract class DatabaseFile : RoomDatabase() {
    abstract fun history(): History
}

internal val clipMigration = object : androidx.room.migration.Migration(1,2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        for (name in listOf("created","favorite","screenshot"))
            db.execSQL("ALTER TABLE Clip ADD COLUMN $name INTEGER NOT NULL DEFAULT 0")
        for (name in listOf("folder","image"))
            db.execSQL("ALTER TABLE Clip ADD COLUMN $name TEXT NOT NULL DEFAULT ''")
        db.execSQL("UPDATE Clip SET created = ?",arrayOf<Any>(System.currentTimeMillis()))
    }
}

internal object ClipStore {
    @Volatile private var instance: DatabaseFile? = null
    fun history(ctx: Context) = (instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(ctx.applicationContext,DatabaseFile::class.java,"history.db")
            .addMigrations(clipMigration).build().also { instance = it }
    }).history()
}
