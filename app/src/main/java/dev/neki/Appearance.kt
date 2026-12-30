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
internal val interfaceFace = stringPreferencesKey("interfaceFace")
internal val interfaceSize = intPreferencesKey("interfaceSize")
internal const val FOLLOW_KEYS = "followKeys"
val mainFace = stringPreferencesKey("mainFace")
val smallFace = stringPreferencesKey("smallFace")
val letterWeight = intPreferencesKey("letterWeight")
val slanted = booleanPreferencesKey("slanted")
val hintSize = intPreferencesKey("hintSize")
val animations = booleanPreferencesKey("animations")
val pageTime = intPreferencesKey("pageTime")
val pageMotion = booleanPreferencesKey("pageMotion")
val liveGlide = booleanPreferencesKey("liveGlide")
val glideSpace = booleanPreferencesKey("glideSpace")
val eraseGlide = booleanPreferencesKey("eraseGlide")
val panelMotion = booleanPreferencesKey("panelMotion")
val themeMotion = booleanPreferencesKey("themeMotion")
val Preferences.animateKeys get() = this[animations] != false && this[motion] != false
val Preferences.panelDuration get() = if (this[animations] != false && this[panelMotion] != false) (this[pageTime] ?: 160).coerceIn(80,320) else 0
val Preferences.pageDuration get() = if (this[pageMotion] == false) 0 else panelDuration
val Preferences.animateTheme get() = this[animations] != false && this[themeMotion] != false
val motion = booleanPreferencesKey("motion")
val pressLight = booleanPreferencesKey("pressLight")
val pressDepth = intPreferencesKey("pressDepth")
val pressSpeed = intPreferencesKey("pressSpeed")
val pressTime = intPreferencesKey("pressTime")
val bounce = intPreferencesKey("bounce")
val powerMode = intPreferencesKey("powerMode")

enum class Profile(val title: String, val hintWait: Long, val syncWait: Long, val burstInterval: Long?) {
    SAVER("Экономичный", 115, 520, null),
    NORMAL("Сбалансированный", 42, 300, 120),
    FAST("Максимальный", 28, 360, 90)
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
    Design("Иней",false,0xff285994,0xffdeecff,0xfff9fbff,0xffb0d7ff,0xff244b82,28),
    Design("Сумерки",true,0xffc7a8ff,0xff221d38,0xff393056,0xff5a417b,0xffffbbcc,30),
    Design("Цитрус",false,0xff956113,0xfffff0cd,0xfffffbef,0xffffd37b,0xff397050,36),
    Design("Бриз",false,0xff117a85,0xffd9f3f8,0xfff7ffff,0xff9edee0,0xff136778,24),
    Design("Брусника",true,0xfffa7e9d,0xff321521,0xff502437,0xff793451,0xffffa4b7,44),
    Design("Мох",true,0xffb2d887,0xff1a261a,0xff2e412d,0xff485e38,0xffc0e997,18),
    Design("Дюны",false,0xff99562d,0xfff7e6cd,0xfffff8ef,0xffe3be96,0xff884424,30),
    Design("Неон",true,0xff7cebf1,0xff100f22,0xff262042,0xff493466,0xff64ffdb,36),
    Design("Кино",false,0xff62483e,0xffe9e1d6,0xfffffbf2,0xffd7c6b6,0xff8f3730,24),
    Design("Крепость",true,0xffceac76,0xff191d27,0xff363945,0xff525469,0xfff8d490,44),
    Design("Изумруд",true,0xff46e2ac,0xff082b28,0xff10453f,0xff16635c,0xff86fac7,18),
    Design("Призма",false,0xff7944be,0xffebdfff,0xfffaf6ff,0xffd4bbfc,0xff4733a0,30),
    Design("Бумага",false,0xff424a51,0xffe6e7e7,0xffffffff,0xffc9d4db,0xff294355,36),
    Design("Турбо",true,0xffff7859,0xff1c1c20,0xff36363c,0xff614239,0xffff9466,24),
    Design("Шёлк",false,0xff9e4965,0xfff9e6ee,0xfffffafd,0xffe8bfd2,0xff783952,44),
    Design("Волна",true,0xff79abff,0xff091932,0xff172e52,0xff244e77,0xff86e2ff,18),
    Design("Облака",false,0xff5174af,0xffe5effd,0xffffffff,0xffc1dcfa,0xff40568e,30),
    Design("Латте",false,0xff865337,0xfff4e3db,0xfffffaf5,0xffe3c3af,0xff664336,36),
    Design("Слива",true,0xffef94fe,0xff29132d,0xff46224c,0xff633568,0xfff1a1ff,24),
    Design("Мята",false,0xff207764,0xffd9f6ec,0xfff4fffb,0xffa2e3ce,0xff185b53,44),
    Design("Лава",true,0xffff6656,0xff220e0c,0xff401e1c,0xff70302a,0xffffa881,18),
    Design("Луна",true,0xffaec4ff,0xff080c18,0xff1c2437,0xff343f59,0xffe5edff,30),
    Design("Полярная ночь",true,0xff86eed1,0xff07191f,0xff123139,0xff25515f,0xff79ebc9,22),
    Design("Мандарин",false,0xffa13700,0xffffebd9,0xfffffbf6,0xffffcf98,0xff993911,36),
    Design("Ирис",true,0xffbd94ff,0xff191027,0xff312040,0xff563975,0xffe0c5ff,46),
    Design("Фарфор",false,0xff295c99,0xffdceaf6,0xfff8fcff,0xffbed6ee,0xff214e83,14),
    Design("Кассета",true,0xffffad53,0xff151619,0xff28292e,0xff474448,0xffffb45d,8),
    Design("Сакура",false,0xff922656,0xffffe5ee,0xfffff8fa,0xffffc0d2,0xff8c244c,40),
    Design("Берег",false,0xff0a6b78,0xffdbeee9,0xfffffdf4,0xff9dd7cb,0xff075864,35),
    Design("Обсидиан",true,0xffc3baff,0xff100f17,0xff282632,0xff543e75,0xffd6c8ff,20),
    Design("Закат",true,0xffffaa89,0xff231833,0xff463051,0xff873f53,0xffffce8f,26),
    Design("Фонари",true,0xfff5c957,0xff101f28,0xff203947,0xff315b66,0xffffde72,14),
    Design("Матча",false,0xff426632,0xffe6ebcf,0xfffafbe7,0xffbdd591,0xff3b591d,34),
    Design("Зефир",false,0xff7b4485,0xfff4e5f4,0xfffffaff,0xffe7bbd3,0xff694477,38),
    Design("Пион",false,0xffA02A54,0xffFFE3E7,0xffFFFAF5,0xffF6A7B9,0xffA02A54,30),
    Design("Космос",true,0xffFFDA7D,0xff141530,0xff323460,0xff575399,0xffFFDA7D,30),
    Design("Роса",false,0xff156458,0xffC7EBDE,0xffF5FFF7,0xff94D5B6,0xff156458,30),
    Design("Вега",true,0xffFFC4EC,0xff271938,0xff51365F,0xff744A82,0xffFFC4EC,30),
    Design("Ривьера",false,0xff17489C,0xffDAEAFE,0xffF8FCFF,0xff96BFE7,0xff17489C,30),
    Design("Сепия",true,0xffFFCA89,0xff382521,0xff604038,0xff865441,0xffFFCA89,30),
    Design("Котёнок",false,0xff903c54,0xffffe6d6,0xfffffaf4,0xffffbbac,0xff912f54,32),
    Design("Фейерверк",true,0xffffba60,0xff290f2a,0xff492341,0xff822e56,0xffffd276,18),
    Design("Сонар",true,0xff53edcd,0xff051630,0xff102c46,0xff105468,0xff67ffdb,38),
    Design("Полярное сияние",true,0xff8efadc,0xff08142b,0xff19364d,0xff155860,0xff73f5ba,32),
    Design("Лимонад",false,0xff716100,0xfffff4ca,0xfffffefa,0xffffd397,0xff856020,40),
    Design("Пульсар",true,0xffdb9bff,0xff160e26,0xff39274e,0xff673488,0xffff9cd6,24)
)

fun MutablePreferences.applyDesign(design: Design?) {
    PaintPart.entries.forEach { remove(it.key) }
    remove(picture)
    remove(boardOpacity)
    remove(keyOpacity)
    remove(actionOpacity)
    remove(actionRadius)
    remove(backgroundMotion)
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
    PressPreset("Пружинный",9,48,85),
    PressPreset("Щелчок",7,95,8),
    PressPreset("Желе",14,30,78)
)

val glideEnabled = booleanPreferencesKey("glide")
val traceVisible = booleanPreferencesKey("traceVisible")
val traceStyle = intPreferencesKey("traceStyle")
val traceOpacity = intPreferencesKey("traceOpacity")
val transitionKey = intPreferencesKey("pageTransition")
val traceWidth = intPreferencesKey("traceWidth")
val traceColor = intPreferencesKey("traceColor")
val glideThreshold = intPreferencesKey("glideThreshold")
val spaceSwitch = booleanPreferencesKey("spaceSwitch")
val spaceCursor = booleanPreferencesKey("spaceCursor")
val wordErase = booleanPreferencesKey("wordErase")
val smartEdges = booleanPreferencesKey("smartEdges")
val languageDistance = intPreferencesKey("languageDistance")
val eraseStep = intPreferencesKey("eraseStep")
val upwardDistance = intPreferencesKey("upwardDistance")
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
    FONTS("fonts","Aa","Шрифты"), FAVORITES("favorites","★","Избранное"),
    EDIT("edit","✎","Правка"), FLOAT("float","▣","Плавающая"),
    TRANSLATE("translate","A文","Переводчик"), NUMPAD("numpad","123","Цифровая"),
    MACROS("macros","/…","Шаблоны"), THEMES("themes","◉","Темы");

    fun icon(hand: Int) = when {
        this != HAND || hand == 0 -> glyph
        hand == 4 -> "↔"
        hand == 1 -> "→"
        else -> "←"
    }
}

fun toolSequence(raw: String?): List<Tool> {
    val order = raw?.split(',')?.mapNotNull { name -> Tool.entries.find { it.name == name } }.orEmpty()
    return (order + Tool.entries).distinct()
}

enum class Look(val title: String, val palette: Int, val round: Int, val special: Int,
                val fill: Int, val shadow: Int, val gradient: Int, val form: Int = 0,
                val effect: Int = 0, val actionForm: Int = 0) {
    EXPRESSIVE("Expressive",0,34,50,100,1,32),
    MINIMAL("Minimal",1,24,42,0,0,0),
    CLASSIC("Classic",2,12,16,100,2,0),
    GLASS("Glass",3,32,46,46,1,68),
    OLED("AMOLED",5,25,50,100,0,0),
    TIDE("Прилив",6,30,44,88,1,54,0,1,1),
    PETAL("Лепесток",7,45,50,100,1,30,4,1,3),
    HONEY("Соты",8,14,22,100,2,36,5,4,2),
    ICE("Лёд",9,30,40,90,1,42,6,4,2),
    DUSK("Сумерки",10,30,42,100,0,60,7,3,1),
    CITRUS("Цитрус",11,36,48,95,1,24,8,2,2),
    SEA("Бриз",12,24,36,90,2,38,9,1,1),
    BERRY("Брусника",13,44,50,100,0,0,10),
    MOSS("Мох",14,18,30,95,1,60,11,1,3),
    SAND("Дюны",15,30,42,90,2,24,12),
    NEON("Неон",16,36,48,100,0,38,13,2,2),
    FILM("Кино",17,24,36,95,1,0,14),
    CASTLE("Крепость",18,44,50,90,2,60,15),
    GEM("Изумруд",19,18,30,100,0,24,16,4,2),
    PRISM("Призма",20,30,42,95,1,38,17,4,2),
    PAPER("Бумага",21,36,48,90,2,0,18),
    RACE("Турбо",22,24,36,100,0,60,19),
    SPOOL("Шёлк",23,44,50,95,1,24,20),
    SURF("Волна",24,18,30,90,2,38,21,1,1),
    CLOUD("Облака",25,30,42,100,0,0,22),
    LATTE("Латте",26,36,48,95,1,60,0),
    PLUM("Слива",27,24,36,90,2,24,4),
    MINT("Мята",28,44,50,100,0,38,2),
    LAVA("Лава",29,18,30,95,1,0,6),
    MOON("Луна",30,30,42,90,2,60,22,3,1),
    POLAR("Полярная ночь",31,22,42,92,1,62,6),
    MANDARIN("Мандарин",32,36,48,100,2,25,0),
    IRIS("Ирис",33,46,50,89,1,50,4),
    PORCELAIN("Фарфор",34,14,24,100,1,15,0),
    TAPE("Кассета",35,8,14,100,2,0,0),
    SAKURA("Сакура",36,40,50,96,1,36,10,1,3),
    SHORE("Берег",37,35,48,96,1,45,24,1,1),
    OBSIDIAN("Обсидиан",38,20,30,100,0,16,25),
    SUNSET("Закат",39,26,48,92,2,64,26,2,2),
    LANTERN("Фонари",40,14,28,100,1,34,27),
    MATCHA("Матча",41,34,50,94,0,42,28),
    MARSHMALLOW("Зефир",42,38,50,96,1,45,29),
    BLOOM("Пион",43,30,36,100,0,0,34,1,3),
    COSMOS("Космос",44,30,36,100,0,0,35,3,1),
    CLOVER("Роса",45,30,36,100,0,0,36,1,3),
    AURORA("Вега",46,30,36,100,0,0,37,3,1),
    RIVIERA("Ривьера",47,30,36,100,0,0,30),
    SEPIA("Сепия",48,30,36,100,0,0,32),
    KITTEN("Котёнок",49,32,40,100,1,26,38,1,3),
    FIREWORKS("Фейерверк",50,18,26,100,1,42,6,2,2),
    SONAR("Сонар",51,38,50,96,0,58,39,1,1),
    AURORA_GLASS("Полярное сияние",52,32,46,84,1,40,0,3,1),
    LEMONADE("Лимонад",53,40,46,94,1,22,22,1,3),
    PULSAR("Пульсар",54,24,36,100,0,52,6,4,2)
}

fun MutablePreferences.applyLook(look: Look) {
    val oldPhoto = this[picture]
    applyDesign(designs[look.palette])
    overrides.forEach { remove(it) }
    remove(finishOpacity)
    when (look) {
        Look.AURORA_GLASS, Look.LEMONADE -> this[finishKey] = 1
        Look.PULSAR -> this[finishKey] = 2
        else -> remove(finishKey)
    }
    if (look == Look.PULSAR || look == Look.LEMONADE) this[waveKey] = true else remove(waveKey)
    this[shapeKey] = look.form
    this[radius] = look.round
    this[actionRadius] = look.special
    if (look.actionForm == 0) remove(actionShapeKey) else this[actionShapeKey] = look.actionForm
    if (look.effect == 0) remove(touchEffect) else this[touchEffect] = look.effect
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
