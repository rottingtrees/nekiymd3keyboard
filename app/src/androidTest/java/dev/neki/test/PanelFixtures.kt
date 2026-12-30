package dev.neki.test

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import androidx.datastore.preferences.core.*
import dev.neki.*
import kotlinx.coroutines.runBlocking

// Only the debug APK on the disposable CI emulator seeds synthetic records.
// The runner then replaces it with the exact release APK before taking pictures.
object PanelFixtures {
    @JvmStatic fun seed(ctx: Context, profile: String) = runBlocking {
        check(ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && Build.HARDWARE in listOf("ranchu","goldfish"))
        ctx.store.edit { p ->
            p[booleanPreferencesKey(flags[0])] = false
            p[booleanPreferencesKey(flags[10])] = false
            p[lastLanguage] = "ru"
            p[glideEnabled] = true
            p[clipImages] = true
            p[calculate] = profile != "dark"
            p[calculateOnSpace] = profile != "custom"
            p[mode] = when (profile) { "light" -> 1; "wide" -> 3; else -> 2 }
            p[height] = if (profile == "light") 58 else 48
            p[portraitMode.mode] = when (profile) { "dark" -> 2; "custom" -> 3; else -> 0 }
            p[interfaceSize] = when (profile) { "custom" -> 24; "wide" -> 22; else -> 18 }
            p[quickCount] = 6
            p[interfaceFace] = if (profile == "custom") "manrope" else "system"
            p[animations] = true
            p[panelMotion] = true
            p[pageTime] = if (profile == "dark") 320 else 160
            p[portraitMode.row] = 43
            p[portraitMode.width] = 78
            p[landscapeMode.mode] = if (profile == "wide") 4 else 0
            p[wideHeight] = 38
            if (profile == "custom") {
                p[PaintPart.BOARD.key] = 0xff10231d.toInt()
                p[PaintPart.KEY.key] = 0xff233d34.toInt()
                p[PaintPart.ACTION.key] = 0xff365e4b.toInt()
                p[PaintPart.ENTER.key] = 0xffa3e1b5.toInt()
            }
            p[symbolHistory] = """["🌼","★","❤️","😭","🥹","✨","😂","🖤","👩🏽‍💻"]"""
            if (profile == "dark") {
                p[supportedOnly] = true
                p[emojiHistory] = """["🫯","🫪","🌼","👩🏽‍💻"]"""
            }
            p[favorites] = setOf("★","🐈","🌼")
            p[macroData] = Macro.encode(listOf(
                Macro("спс","Благодарность","Спасибо за помощь!","Общение",true),
                Macro("дата","Сегодня","Сегодня {date}","Работа"),
                Macro("встреча","Встреча","Давай встретимся у метро в {cursor}.","Общение")))
        }
        if (profile == "light") {
            val dao = ClipStore.history(ctx)
            dao.save("https://example.org/neki")
            dao.save("Доброе утро! Увидимся в парке.")
            val file = ctx.clipFile("panel-test.png")
            file.parentFile?.mkdirs()
            val bitmap = Bitmap.createBitmap(320,540,Bitmap.Config.ARGB_8888)
            with(Canvas(bitmap)) {
                drawColor(0xffb9e4ea.toInt())
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.color = 0xffffe994.toInt()
                drawCircle(260f,84f,42f,paint)
                paint.color = 0xff689585.toInt()
                drawCircle(365f,338f,227f,paint)
                paint.color = 0xff285b54.toInt()
                drawCircle(85f,400f,290f,paint)
            }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
            dao.insert(Clip(image = file.name,screenshot = true))
            dao.pin(dao.save("Встреча в пятницу в 18:00"))
        }
        Unit
    }
}
