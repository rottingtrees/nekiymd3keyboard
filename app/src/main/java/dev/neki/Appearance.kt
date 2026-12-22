package dev.neki

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.datastore.preferences.core.*

val shapeKey = intPreferencesKey("keyShape")
val sideInset = intPreferencesKey("sideInset")
val keyOpacity = intPreferencesKey("keyOpacity")
val boardOpacity = intPreferencesKey("boardOpacity")
val pictureShade = intPreferencesKey("pictureShade")
val picture = stringPreferencesKey("picture")
val mainFace = stringPreferencesKey("mainFace")
val smallFace = stringPreferencesKey("smallFace")
val letterWeight = intPreferencesKey("letterWeight")
val slanted = booleanPreferencesKey("slanted")
val hintSize = intPreferencesKey("hintSize")
val animations = booleanPreferencesKey("animations")
val panelMotion = booleanPreferencesKey("panelMotion")
val themeMotion = booleanPreferencesKey("themeMotion")
val Preferences.animateKeys get() = this[animations] != false && this[motion] != false
val Preferences.panelDuration get() = if (this[animations] != false && this[panelMotion] != false) 125 else 0
val Preferences.animateTheme get() = this[animations] != false && this[themeMotion] != false
val motion = booleanPreferencesKey("motion")
val pressLight = booleanPreferencesKey("pressLight")
val pressDepth = intPreferencesKey("pressDepth")
val pressSpeed = intPreferencesKey("pressSpeed")
val bounce = intPreferencesKey("bounce")
val powerMode = intPreferencesKey("powerMode")

enum class Profile(val title: String, val hintWait: Long, val syncWait: Long) {
    SAVER("Экономичный", 115, 520),
    NORMAL("Сбалансированный", 42, 300),
    FAST("Максимальный", 70, 360)
}

fun Preferences.profile() = Profile.entries.getOrNull(this[powerMode] ?: 1) ?: Profile.NORMAL

enum class PaintPart(val title: String) {
    BOARD("Фон"), KEY("Клавиши"), INK("Буквы"), HINT("Подсказки"),
    ACTION("Служебные"), SYMBOL("Значки"), SPACE("Пробел"), ENTER("Ввод"),
    ACTIVE("Нажатие"), EDGE("Кайма");
    val key = intPreferencesKey("paint.$name")
}

fun Color.ink() = if (luminance() > .18f) Color(0xff121318) else Color.White

@Immutable
data class KeyColors(
    val board: Color, val key: Color, val ink: Color, val hint: Color, val action: Color,
    val symbol: Color, val space: Color, val enter: Color, val active: Color, val edge: Color
) {
    fun part(role: PaintPart) = when (role) {
        PaintPart.BOARD -> board
        PaintPart.KEY -> key
        PaintPart.INK -> ink
        PaintPart.HINT -> hint
        PaintPart.ACTION -> action
        PaintPart.SYMBOL -> symbol
        PaintPart.SPACE -> space
        PaintPart.ENTER -> enter
        PaintPart.ACTIVE -> active
        PaintPart.EDGE -> edge
    }
}

fun keyboardColors(p: Preferences, c: ColorScheme): KeyColors {
    fun pick(role: PaintPart, fallback: Color) = p[role.key]?.let { Color(it) } ?: fallback
    val bg = pick(PaintPart.BOARD, c.surface)
    val keys = pick(PaintPart.KEY, lerp(c.surfaceVariant, c.surface, .26f))
    val clear = p[shapeKey] == 3
    val ink = pick(PaintPart.INK, if (clear) bg.ink() else keys.ink())
    val special = pick(PaintPart.ACTION, c.primaryContainer)
    val symbol = pick(PaintPart.SYMBOL, if (clear) bg.ink() else special.ink())
    return KeyColors(bg, keys, ink, pick(PaintPart.HINT, ink.copy(alpha = .72f)),
        special, symbol, pick(PaintPart.SPACE, special), pick(PaintPart.ENTER, c.primary),
        pick(PaintPart.ACTIVE, c.primary), pick(PaintPart.EDGE, ink.copy(alpha = .22f)))
}

val LocalKeyColors = staticCompositionLocalOf<KeyColors> { error("Missing keyboard colors") }

data class Design(
    val name: String, val dark: Boolean, val base: Long, val board: Long,
    val key: Long, val action: Long, val enter: Long, val rounding: Int
)

val designs = listOf(
    Design("Лаванда",false,0xff7251ba,0xffeae4f9,0xfffdfaff,0xffd9cbff,0xff6543ad,32),
    Design("Фисташка",false,0xff466528,0xffe2edda,0xfff8fff3,0xffc4e9a0,0xff395d27,50),
    Design("Персик",false,0xffad4636,0xffffe5d7,0xfffff9f5,0xffffc4b2,0xff9b392f,22),
    Design("Черника",true,0xff7e8fff,0xff16172c,0xff30314d,0xff494982,0xffc1c5ff,28),
    Design("Хвоя",true,0xff48c59b,0xff0d211c,0xff203933,0xff225c49,0xff73dfb8,45),
    Design("Графит",true,0xff8591aa,0xff000000,0xff202125,0xff383a40,0xffdee1eb,16),
    Design("Лагуна",true,0xff45dadd,0xff05262f,0xff103944,0xff12616b,0xff7af7eb,24),
    Design("Сакура",false,0xffb23a69,0xffffe3ec,0xfffff7fa,0xffffbad6,0xff9e2358,42),
    Design("Мёд",true,0xfffbc259,0xff22190d,0xff392b18,0xff674617,0xffffce72,12),
    Design("Иней",false,0xff285994,0xffdeecff,0xfff9fbff,0xffb0d7ff,0xff244b82,28)
)

fun MutablePreferences.applyDesign(design: Design?) {
    PaintPart.entries.forEach { remove(it.key) }
    remove(picture)
    remove(boardOpacity)
    remove(keyOpacity)
    remove(actionOpacity)
    remove(actionRadius)
    remove(gradientEnd)
    remove(gradientMix)
    remove(gradientAngle)
    remove(keyShadow)
    remove(photoBlur)
    this[booleanPreferencesKey(flags[0])] = design == null
    if (design == null) {
        remove(mode)
        remove(seed)
        return
    }
    this[seed] = design.base.toInt()
    this[mode] = if (design.dark) 2 else 1
    this[radius] = design.rounding
    this[shapeKey] = 0
    this[PaintPart.BOARD.key] = design.board.toInt()
    this[PaintPart.KEY.key] = design.key.toInt()
    this[PaintPart.ACTION.key] = design.action.toInt()
    this[PaintPart.ENTER.key] = design.enter.toInt()
}

data class PressPreset(val name: String, val depth: Int, val speed: Int, val spring: Int)
val pressPresets = listOf(
    PressPreset("Статичный",0,100,0),
    PressPreset("Мягкий",3,35,12),
    PressPreset("Стандартный",5,55,45),
    PressPreset("Выраженный",12,65,30),
    PressPreset("Пружинный",9,48,85)
)

val glideEnabled = booleanPreferencesKey("glide")
val traceVisible = booleanPreferencesKey("traceVisible")
val traceWidth = intPreferencesKey("traceWidth")
val traceColor = intPreferencesKey("traceColor")
val glideThreshold = intPreferencesKey("glideThreshold")
val spaceSwitch = booleanPreferencesKey("spaceSwitch")
val spaceCursor = booleanPreferencesKey("spaceCursor")
val wordErase = booleanPreferencesKey("wordErase")
val cursorStep = intPreferencesKey("cursorStep")

val actionRadius = intPreferencesKey("actionRadius")
val actionOpacity = intPreferencesKey("actionOpacity")
val labelX = intPreferencesKey("labelX")
val labelY = intPreferencesKey("labelY")
val hintX = intPreferencesKey("hintX")
val hintY = intPreferencesKey("hintY")
val edgeWidth = intPreferencesKey("edgeWidth")
val keyShadow = intPreferencesKey("keyShadow")
val gradientEnd = intPreferencesKey("gradientEnd")
val gradientAngle = intPreferencesKey("gradientAngle")
val gradientMix = intPreferencesKey("gradientMix")
val photoBlur = intPreferencesKey("photoBlur")
val toolbarOrder = stringPreferencesKey("toolbarOrder")

enum class Tool(val id: String, val glyph: String, val title: String) {
    BOARD("", "⌨","Клавиатура"), CLIPS("clips","▤","Буфер обмена"),
    EMOJI("emoji","☺","Эмодзи"), SIGNS("unicode","Ω","Символы"),
    HAND("hand","◫","Одна рука"), SETTINGS("settings","⚙","Настройки"),
    FONTS("fonts","Aa","Шрифты"), FAVORITES("favorites","★","Избранное");

    fun icon(hand: Int) = when {
        this != HAND || hand == 0 -> glyph
        hand == 1 -> "→"
        else -> "←"
    }
}

fun toolSequence(raw: String?): List<Tool> {
    val order = raw?.split(',')?.mapNotNull { name -> Tool.entries.find { it.name == name } }.orEmpty()
    return (order + Tool.entries).distinct()
}

enum class Look(val title: String, val palette: Int, val round: Int, val special: Int,
                val fill: Int, val shadow: Int, val gradient: Int) {
    EXPRESSIVE("Expressive",0,34,50,100,1,32),
    MINIMAL("Minimal",1,24,42,0,0,0),
    CLASSIC("Classic",2,12,16,100,2,0),
    GLASS("Glass",3,32,46,46,1,68),
    OLED("AMOLED",5,25,50,100,0,0),
    TIDE("Прилив",6,30,44,88,1,54),
    PETAL("Лепесток",7,45,50,100,1,30),
    HONEY("Соты",8,14,22,100,2,36),
    ICE("Лёд",9,30,40,90,1,42)
}

fun MutablePreferences.applyLook(look: Look) {
    val oldPhoto = this[picture]
    applyDesign(designs[look.palette])
    when (look) {
        Look.PETAL -> this[shapeKey] = 4
        Look.HONEY -> this[shapeKey] = 5
        Look.ICE -> this[shapeKey] = 6
        else -> this[shapeKey] = 0
    }
    this[radius] = look.round
    this[actionRadius] = look.special
    this[keyOpacity] = look.fill
    this[actionOpacity] = if (look == Look.GLASS) 78 else 100
    this[keyShadow] = look.shadow
    this[gradientMix] = look.gradient
    this[gradientEnd] = designs[look.palette].action.toInt()
    this[booleanPreferencesKey(flags[1])] = look == Look.GLASS || look == Look.CLASSIC
    this[edgeWidth] = 1
    this[photoBlur] = if (look == Look.GLASS) 12 else 0
    if (look == Look.GLASS && oldPhoto != null) this[picture] = oldPhoto
    if (look == Look.OLED) this[mode] = 3
}
