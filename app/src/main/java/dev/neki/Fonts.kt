package dev.neki

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.core.provider.FontRequest
import androidx.core.provider.FontsContractCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream

private const val FONT_LIMIT = 20 * 1024 * 1024
val Context.installedFonts by preferencesDataStore("fonts")
val builtInFonts = linkedMapOf(
    "system" to "Системный",
    "lobster" to "Lobster", "russoone" to "Russo One", "yesevaone" to "Yeseva One",
    "manrope" to "Manrope", "montserrat" to "Montserrat",
    "rubik" to "Rubik", "comfortaa" to "Comfortaa", "unbounded" to "Unbounded",
    "jetbrainsmono" to "JetBrains Mono", "robotoflex" to "Roboto Flex",
    "googlesansflex" to "Google Sans Flex",
    "oswald" to "Oswald", "nunito" to "Nunito", "playfairdisplay" to "Playfair Display",
    "lora" to "Lora", "caveat" to "Caveat", "commissioner" to "Commissioner",
    "exo2" to "Exo 2", "raleway" to "Raleway", "finlandica" to "Finlandica",
    "vollkorn" to "Vollkorn", "jost" to "Jost", "literata" to "Literata",
    "onest" to "Onest", "golostext" to "Golos Text", "bitter" to "Bitter",
    "podkova" to "Podkova", "marckscript" to "Marck Script", "badscript" to "Bad Script",
    "alice" to "Alice", "marmelad" to "Marmelad", "kurale" to "Kurale",
    "pangolin" to "Pangolin", "philosopher" to "Philosopher", "poiretone" to "Poiret One"
)

data class CatalogFace(val name: String, val russian: Boolean)

object FontLibrary {
    private val staticFaces = setOf("lobster","russoone","yesevaone","marckscript","badscript","alice","kurale","marmelad","pangolin","poiretone","philosopher")
    private val cache = LruCache<String,FontFamily>(28)
    @Volatile private var catalog: List<CatalogFace>? = null

    fun families(ctx: Context): List<CatalogFace> = catalog ?: ctx.assets.open("font_catalog.txt")
        .bufferedReader().useLines { lines ->
            lines.map { CatalogFace(it.substringBefore('|'),it.endsWith("|1")) }.toList()
        }.also { catalog = it }

    internal fun releaseCache() = cache.evictAll()

    fun cached(id: String, weight: Int) = cache.get("$id/$weight")

    fun load(ctx: Context, id: String, weight: Int): FontFamily {
        cached(id,weight)?.let { return it }
        val typeface = when {
            id == "system" -> weighted(Typeface.DEFAULT,weight)
            id in staticFaces ->
                Typeface.Builder(ctx.assets,"fonts/$id.ttf").build()?.let { weighted(it,weight) }
            id in builtInFonts -> Typeface.Builder(ctx.assets,"fonts/$id.ttf")
                .setFontVariationSettings("'wght' $weight").setWeight(weight).build()
            else -> {
                val file = ctx.assetFile(id,"font")
                val base = Typeface.Builder(file).build()
                if (base == null) null else weighted(base,weight)
            }
        }
        return FontFamily(typeface ?: Typeface.DEFAULT).also { cache.put("$id/$weight",it) }
    }

    private fun weighted(base: Typeface, weight: Int) =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(base,weight,false)
        else Typeface.create(base,if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)

    suspend fun install(ctx: Context, uri: Uri): String {
        val name = ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?.substringBeforeLast('.')?.take(50) ?: "Мой шрифт"
        return add(ctx,requireNotNull(ctx.contentResolver.openInputStream(uri)),name)
    }

    // Only explicit selections in Settings reach the signed Play services
    // provider. No keyboard input or editor context is part of the request.
    suspend fun download(ctx: Context, family: CatalogFace): String {
        require(family in families(ctx))
        val request = FontRequest("com.google.android.gms.fonts","com.google.android.gms",
            "name=${family.name}&weight=400&italic=0&besteffort=true",
            R.array.com_google_android_gms_fonts_certs)
        val result = FontsContractCompat.fetchFonts(ctx,null,request)
        check(result.statusCode == FontsContractCompat.FontFamilyResult.STATUS_OK)
        val font = requireNotNull(result.fonts?.firstOrNull { it.resultCode == 0 && it.ttcIndex == 0 })
        return add(ctx,requireNotNull(ctx.contentResolver.openInputStream(font.uri)),family.name)
    }

    private suspend fun add(ctx: Context, stream: InputStream, name: String): String {
        val bytes = stream.readBounded(FONT_LIMIT)
        val signature = String(bytes,0,4,Charsets.US_ASCII)
        require(signature in listOf("\u0000\u0001\u0000\u0000","OTTO","true","ttcf"))
        val id = ctx.putAsset(bytes,"font") { file ->
            val face = requireNotNull(Typeface.Builder(file).build())
            check(Paint().apply { typeface = face }.measureText("Аa") > 0)
        }
        ctx.installedFonts.edit { it[stringPreferencesKey(id)] = name }
        return id
    }
}

@Composable
fun rememberFace(id: String, weight: Int): FontFamily {
    val ctx = LocalContext.current.applicationContext
    val family by rememberLoaded(FontLibrary.cached(id,weight) ?: FontFamily.Default, id,weight) {
        FontLibrary.cached(id,weight) ?: withContext(Dispatchers.IO) {
            runCatching { FontLibrary.load(ctx,id,weight) }.getOrDefault(FontFamily.Default)
        }
    }
    return family
}
