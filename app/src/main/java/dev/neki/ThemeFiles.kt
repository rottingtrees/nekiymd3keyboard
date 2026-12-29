package dev.neki

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

val Context.savedThemes by preferencesDataStore("saved-themes")

// Never accept a filename, a URI or arbitrary preference keys from an imported theme.
private val digestId = Regex("[a-f0-9]{64}")

internal fun InputStream.readBounded(limit: Int): ByteArray = use { it.readBlock(limit) }

internal fun InputStream.readBlock(limit: Int): ByteArray {
    val stream = this
    val out = ByteArrayOutputStream()
    val block = ByteArray(16384)
    while (true) {
        val n = stream.read(block)
        if (n < 0) break
        require(out.size() + n <= limit) { "Файл слишком большой" }
        out.write(block,0,n)
    }
    return out.toByteArray()
}

internal fun Context.assetFile(id: String, type: String): File {
    require(digestId.matches(id))
    return File(filesDir, "$id.$type")
}

internal fun Context.putAsset(data: ByteArray, type: String, verify: (File) -> Unit): String {
    val id = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    val destination = assetFile(id,type)
    if (!destination.exists()) {
        val tmp = File.createTempFile("neki", ".part",filesDir)
        try {
            tmp.writeBytes(data)
            verify(tmp)
            check(tmp.renameTo(destination))
        } finally { tmp.delete() }
    }
    return id
}

object Pictures {
    private val cache = LruCache<String,Bitmap>(1)

    internal fun releaseCache() = cache.evictAll()

    fun cached(id: String) = cache.get(id)
    fun load(ctx: Context, id: String): Bitmap? {
        if (!digestId.matches(id)) return null
        return cached(id) ?: BitmapFactory.decodeFile(ctx.assetFile(id,"jpg").path)?.also { cache.put(id,it) }
    }

    private fun decodeImage(bytes: ByteArray, limit: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        val options = BitmapFactory.Options()
        var sample = 1
        while (maxOf(bounds.outWidth,bounds.outHeight) / sample > limit) sample *= 2
        options.inSampleSize = sample
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size,options))
        val rotation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION,1)
        }.getOrDefault(1)
        val transform = Matrix().apply {
            when (rotation) {
                2 -> setScale(-1f,1f)
                3 -> setRotate(180f)
                4 -> setScale(1f,-1f)
                5 -> { setRotate(90f); postScale(-1f,1f) }
                6 -> setRotate(90f)
                7 -> { setRotate(-90f); postScale(-1f,1f) }
                8 -> setRotate(-90f)
            }
        }
        return Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,transform,true)
    }

    fun saveParticle(ctx: Context, bytes: ByteArray): String {
        val image = decodeImage(bytes,256)
        val out = ByteArrayOutputStream()
        check(image.compress(Bitmap.CompressFormat.PNG,100,out))
        return ctx.putAsset(out.toByteArray(),"png") { check(it.length() > 0) }
    }

    fun save(ctx: Context, bytes: ByteArray): String {
        val oriented = decodeImage(bytes,1920)
        val out = ByteArrayOutputStream()
        check(oriented.compress(Bitmap.CompressFormat.JPEG,90,out))
        val id = ctx.putAsset(out.toByteArray(),"jpg") { check(it.length() > 0) }
        cache.put(id,oriented)
        return id
    }
}

object ThemeFiles {
    private const val FORMAT = "neki-theme-1"
    private val numbers = mapOf(
        mode to 0..3, height to 40..68, radius to 0..50, spacing to 0..8,
        backgroundMotion to 0..3, backgroundSpeed to 25..250, backgroundStrength to 0..100,
        cornerType to 0..2, cutCorners to 0..15, particleMix to (0 until (1 shl particleNames.size)),
        particleSpeed to 25..250, particleGravity to 0..200, particleSpin to 0..300,
        particleSpread to 0..200, particleWind to -100..100, particleFade to 5..100, pressTime to 16..160,
        particleOpacity to 0..100, particleShape to particleNames.indices, particleSize to 4..36, particleCount to 1..16,
        particleMotion to particleMotions.indices, particlePalette to 0..3, particleAngle to 0..355, finishKey to finishNames.indices, finishOpacity to 0..100, shapeKey to shapeNames.indices, keyFont to 16..26, hintSize to 7..12, letterWeight to 100..900,
        bottomSpace to 0..48, sideInset to 0..18, keyOpacity to 0..100, boardOpacity to 0..100,
        pictureShade to 0..100, pressDepth to 0..18, pressSpeed to 0..100, bounce to 0..100,
        touchEffect to touchNames.indices, touchTime to 180..900, touchRadius to 40..180, touchIntensity to 0..100,
        actionShapeKey to actionShapeNames.indices, actionRadius to 0..50, actionOpacity to 0..100, labelX to -4..4, labelY to -6..6,
        hintX to -8..8, hintY to -3..5, edgeWidth to 1..4, keyShadow to 0..4,
        gradientAngle to 0..360, gradientMix to 0..100, photoBlur to 0..24
    ) + corners.associateWith { 0..50 } + pointKeys.associateWith { 0..10200 } +
        overrides.associateWith { actionShapeNames.indices }
    private val colors = listOf(seed,gradientEnd,particleTint) + PaintPart.entries.map { it.key }
    private val switches = listOf(waveKey,motion,pressLight,slanted,particles) +
        listOf(0,1,2,11).map { booleanPreferencesKey(flags[it]) }
    private val strings = listOf(picture,particleImage,mainFace,smallFace)

    fun encode(p: Preferences): JSONObject {
        val settings = JSONObject()
        fun <T> write(k: Preferences.Key<T>) { p[k]?.let { settings.put(k.name,it) } }
        numbers.keys.forEach { write(it) }
        colors.forEach { write(it) }
        switches.forEach { write(it) }
        strings.forEach { write(it) }
        return JSONObject().put("format",FORMAT).put("look",settings)
    }

    fun decode(json: JSONObject): Preferences {
        require(json.getString("format") == FORMAT)
        val look = json.getJSONObject("look")
        val result = mutablePreferencesOf()
        numbers.forEach { (key, range) ->
            if (look.has(key.name)) {
                val value = look.getInt(key.name)
                require(value in range)
                result[key] = value
            }
        }
        colors.forEach { key ->
            if (look.has(key.name)) result[key] = look.getInt(key.name) or 0xff000000.toInt()
        }
        switches.forEach { key ->
            if (look.has(key.name)) result[key] = look.getBoolean(key.name)
        }
        strings.forEach { key ->
            if (look.has(key.name)) {
                val value = look.getString(key.name)
                require(digestId.matches(value) || (key != picture && key != particleImage && value in builtInFonts))
                result[key] = value
            }
        }
        return result
    }

    fun snapshot(source: Preferences): Preferences =
        mutablePreferencesOf().also { apply(it,source) }.toPreferences()

    fun apply(target: MutablePreferences, look: Preferences) {
        fun <T> replace(key: Preferences.Key<T>) {
            val value = look[key]
            if (value == null) target.remove(key) else target[key] = value
        }
        numbers.keys.forEach { replace(it) }
        colors.forEach { replace(it) }
        switches.forEach { replace(it) }
        strings.forEach { replace(it) }
    }

    fun export(ctx: Context, uri: Uri, p: Preferences) {
        val json = encode(p)
        p[picture]?.let {
            json.put("jpg", Base64.encodeToString(ctx.assetFile(it,"jpg").readBytes(),Base64.NO_WRAP))
        }
        p[particleImage]?.let {
            json.put("png",Base64.encodeToString(ctx.assetFile(it,"png").readBytes(),Base64.NO_WRAP))
        }
        requireNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use {
            it.write(json.toString())
        }
    }

    fun import(ctx: Context, uri: Uri): Preferences {
        val raw = requireNotNull(ctx.contentResolver.openInputStream(uri)).readBounded(12*1024*1024)
        val json = JSONObject(String(raw, Charsets.UTF_8))
        val p = decode(json).toMutablePreferences()
        if (json.has("jpg")) {
            p[picture] = Pictures.save(ctx,Base64.decode(json.getString("jpg"),Base64.DEFAULT))
        } else p.remove(picture)
        if (json.has("png")) {
            p[particleImage] = Pictures.saveParticle(ctx,Base64.decode(json.getString("png"),Base64.DEFAULT))
        } else {
            p.remove(particleImage)
            p[particleMix]?.let { p[particleMix] = it and (1 shl 4).inv() }
            if (p[particleShape] == 4) p.remove(particleShape)
        }
        for (key in listOf(mainFace,smallFace)) {
            p[key]?.let { id ->
                if (id !in builtInFonts && !ctx.assetFile(id,"font").isFile) p.remove(key)
            }
        }
        return p
    }
}

// Called inside one DataStore edit so checking the name and writing are atomic.
internal fun storeTheme(shelf: MutablePreferences, title: String, encoded: String, confirmed: String?): String? {
    require(title.isNotBlank() && title == title.trim())
    val existing = shelf.asMap().keys.firstOrNull { it.name.equals(title,true) }?.name
    if (existing != null && confirmed != existing) return existing
    shelf[stringPreferencesKey(existing ?: title)] = encoded
    return null
}
