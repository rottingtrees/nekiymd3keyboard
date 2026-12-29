package dev.neki

import androidx.compose.foundation.shape.*
import androidx.compose.ui.graphics.Shape
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey

internal val shapeNames = listOf("Радиус","Прямые","Овал","Без фона","Лепесток","Соты","Срез",
    "Лист","Арка","Чаша","Капля","Скоба","Парус","Бирка","Билет","Щит","Кристалл",
    "Ромб","Трапеция","Наклон","Катушка","Волна","Подушка","Своя форма",
    "Галька","Грань","Крыло","Фонарь","Веер","Бант","Купол","Шеврон","Марка","Свиток","Цветок","Звезда","Клевер","Искра","Ушки","Линза","По точкам")

internal val actionGestures = listOf("space","enter","delete")
internal val overrides = actionGestures.map { intPreferencesKey("shape_$it") }
internal val finishKey = intPreferencesKey("keyFinish")
internal val finishOpacity = intPreferencesKey("finishOpacity")
internal val finishNames = listOf("Обычная","Стекло","Свечение","Металл","Перламутр","Объём","Шёлк")
internal val waveKey = androidx.datastore.preferences.core.booleanPreferencesKey("keyWave")
internal val actionShapeKey = intPreferencesKey("actionShape")
// Preserve the first four IDs in saved themes. Append new presets at the end.
private val extraActions = listOf(1,4,5,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,
    24,25,26,27,28,29,30,31,32,33,34,35,36,37,38,39)
internal val actionShapeNames = listOf("Радиус","Капсула","Срез","Лист") + extraActions.map { shapeNames[it] }
internal fun actionKeyOutline(form: Int): Shape? = when (form) {
    1 -> RoundedCornerShape(50)
    2 -> CutCornerShape(20)
    3 -> RoundedCornerShape(40,8,40,8)
    else -> extraActions.getOrNull(form-4)?.let { keyOutline(it,0) }
}

internal const val CUSTOM_SHAPE = 23
internal val cutCorners = intPreferencesKey("cutCorners")
internal val cornerType = intPreferencesKey("cornerType")
internal val corners = List(4) { intPreferencesKey("corner$it") }
internal val cornerDefaults = listOf(42,12,30,4)

// Each entry maps a destination corner to its old position, clockwise from top left.
internal enum class CornerTransform(val source: List<Int>) {
    CLOCKWISE(listOf(3,0,1,2)),
    MIRROR(listOf(1,0,3,2)),
    FLIP_VERTICAL(listOf(3,2,1,0))
}

// Grouping is an editing tool. Only the resulting four corners belong to the theme.
internal enum class CornerGroup(val title: String, private val partner: Int) {
    SINGLE("По одному",0), ROW("По рядам",1), COLUMN("По столбцам",3),
    DIAGONAL("По диагонали",2), ALL("Все вместе",0);

    fun mask(i: Int) = if (this == ALL) 15 else (1 shl i) or (1 shl (i xor partner))
}

internal fun MutablePreferences.linkSize(i: Int, group: CornerGroup) {
    val value = this[corners[i]] ?: cornerDefaults[i]
    val mask = group.mask(i)
    corners.forEachIndexed { index,key -> if (mask and (1 shl index) != 0) this[key] = value }
}

internal fun MutablePreferences.setCornerCut(i: Int, group: CornerGroup, cut: Boolean) {
    val old = this[cutCorners] ?: 5
    val mask = group.mask(i)
    this[cutCorners] = if (cut) old or mask else old and mask.inv()
}

// Templates expand to ordinary corner values so old theme files stay compatible.
internal enum class CornerTemplate(val title: String, val sizes: List<Int>, val cuts: Int) {
    PILLOW("Подушечка",listOf(35,35,35,35),0),
    DIAGONAL("Диагональ",listOf(42,12,42,12),5),
    TAG("Ярлык",listOf(10,32,32,10),6),
    ARCH("Окошко",listOf(50,50,8,8),12),
    SHARD("Осколок",listOf(36,6,36,6),10),
    TICKET("Талон",listOf(22,22,22,22),15)
}

internal fun MutablePreferences.applyCorners(template: CornerTemplate) {
    corners.forEachIndexed { i,key -> this[key] = template.sizes[i] }
    this[cutCorners] = template.cuts
    this[cornerType] = if (template.cuts == 0) 0 else 2
}

internal fun MutablePreferences.transformCorners(transform: CornerTransform) {
    val old = corners.mapIndexed { i,key -> this[key] ?: cornerDefaults[i] }
    val mask = this[cutCorners] ?: 5
    var updated = 0
    transform.source.forEachIndexed { dest,src ->
        this[corners[dest]] = old[src]
        if (mask and (1 shl src) != 0) updated = updated or (1 shl dest)
    }
    this[cutCorners] = updated
}

private fun polygon(vararg xy: Float) = GenericShape { size,_ ->
    moveTo(size.width * xy[0],size.height * xy[1])
    for (i in 2 until xy.size step 2) lineTo(size.width * xy[i],size.height * xy[i+1])
    close()
}

// Normalize the contour once per shape, outside the per-key draw path.
private fun radial(tips: Int,inner: Float,round: Boolean): Shape {
    val count = tips*2
    val xs = FloatArray(count)
    val ys = FloatArray(count)
    for (i in 0 until count) {
        val angle = kotlin.math.PI*(i.toDouble()/tips - .5)
        val r = if (i%2 == 0) .5f else .5f*inner
        xs[i] = .5f + r*kotlin.math.cos(angle).toFloat()
        ys[i] = .5f + r*kotlin.math.sin(angle).toFloat()
    }
    return GenericShape { s,_ ->
        fun x(i: Int) = xs[i%count]*s.width
        fun y(i: Int) = ys[i%count]*s.height
        moveTo(x(1),y(1))
        for (i in 2..count step 2) {
            if (round) {
                val dx = (x(i+1)-x(i-1))*.42f
                val dy = (y(i+1)-y(i-1))*.42f
                cubicTo(x(i)-dx,y(i)-dy,x(i)+dx,y(i)+dy,x(i+1),y(i+1))
            } else {
                lineTo(x(i),y(i))
                lineTo(x(i+1),y(i+1))
            }
        }
        close()
    }
}

private val flower by lazy { radial(8,.72f,true) }
private val star by lazy { radial(5,.61f,false) }
private val clover by lazy { radial(4,.66f,true) }
private val sparkle by lazy { radial(8,.70f,false) }

internal fun keyOutline(form: Int, radius: Int, p: Preferences? = null): Shape = when (form) {
    4 -> RoundedCornerShape(44,9,44,9)
    5 -> polygon(.5f,0f,1f,.19f,1f,.81f,.5f,1f,0f,.81f,0f,.19f)
    6 -> CutCornerShape(20)
    7 -> RoundedCornerShape(8,48,8,48)
    8 -> RoundedCornerShape(50,50,5,5)
    9 -> RoundedCornerShape(5,5,50,50)
    10 -> RoundedCornerShape(50,0,50,50)
    11 -> RoundedCornerShape(50,6,6,50)
    12 -> RoundedCornerShape(6,50,50,6)
    13 -> CutCornerShape(32,0,32,0)
    14 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(0f,0f)
        lineTo(w,0f)
        lineTo(w,h*.4f)
        cubicTo(w*.8f,h*.4f,w*.8f,h*.6f,w,h*.6f)
        lineTo(w,h)
        lineTo(0f,h)
        lineTo(0f,h*.6f)
        cubicTo(w*.2f,h*.6f,w*.2f,h*.4f,0f,h*.4f)
        close()
    }
    15 -> polygon(0f,0f,1f,0f,1f,.75f,.5f,1f,0f,.75f)
    16 -> polygon(.18f,0f,.82f,0f,1f,.5f,.82f,1f,.18f,1f,0f,.5f)
    17 -> CutCornerShape(46)
    18 -> polygon(.16f,0f,.84f,0f,1f,1f,0f,1f)
    19 -> polygon(.17f,0f,1f,0f,.83f,1f,0f,1f)
    20 -> polygon(0f,0f,1f,0f,.86f,.5f,1f,1f,0f,1f,.14f,.5f)
    21 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(0f,h*.08f)
        cubicTo(w*.4f,-h*.17f,w*.6f,h*.24f,w,h*.04f)
        lineTo(w,h*.92f)
        cubicTo(w*.6f,h*1.17f,w*.4f,h*.76f,0f,h*.96f)
        close()
    }
    22 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(w*.5f,0f)
        cubicTo(w,0f,w,0f,w,h*.5f)
        cubicTo(w,h,w,h,w*.5f,h)
        cubicTo(0f,h,0f,h,0f,h*.5f)
        cubicTo(0f,0f,0f,0f,w*.5f,0f)
        close()
    }
    24 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(.32f*w,.01f*h)
        cubicTo(.9f*w,-.02f*h,w,.14f*h,w,.53f*h)
        cubicTo(w,.9f*h,.71f*w,h,.44f*w,h)
        cubicTo(.12f*w,h,0f,.77f*h,0f,.48f*h)
        cubicTo(0f,.19f*h,.08f*w,.03f*h,.32f*w,.01f*h)
        close()
    }
    25 -> CutCornerShape(8,28,8,28)
    26 -> RoundedCornerShape(50,4,22,4)
    27 -> polygon(.25f,0f,.75f,0f,1f,.2f,1f,.8f,.75f,1f,.25f,1f,0f,.8f,0f,.2f)
    28 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(0f,.17f*h)
        cubicTo(w*.18f,-.05f*h,w*.82f,-.05f*h,w,.17f*h)
        lineTo(.84f*w,.94f*h)
        cubicTo(.7f*w,h,.3f*w,h,.16f*w,.94f*h)
        close()
    }
    29 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(0f,h*.1f)
        cubicTo(0f,-.15f*h,w,.35f*h,w,h*.1f)
        lineTo(w,h*.9f)
        cubicTo(w,h*1.15f,0f,h*.65f,0f,h*.9f)
        close()
    }
    30 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(0f,.38f*h)
        cubicTo(0f,-.12f*h,w,-.12f*h,w,.38f*h)
        lineTo(w,.86f*h)
        lineTo(.84f*w,h)
        lineTo(.16f*w,h)
        lineTo(0f,.86f*h)
        close()
    }
    31 -> polygon(0f,0f,.8f,0f,1f,.5f,.8f,1f,0f,1f,.16f,.5f)
    32 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        val notch = s.minDimension * .12f
        moveTo(0f,0f)
        lineTo(w,0f)
        for (i in 0 until 5) quadraticTo(w-notch,h*(i+.5f)/5,w,h*(i+1)/5)
        lineTo(0f,h)
        for (i in 5 downTo 1) quadraticTo(notch,h*(i-.5f)/5,0f,h*(i-1)/5)
        close()
    }
    33 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(0f,0f)
        quadraticTo(w*.5f,h*.23f,w,0f)
        cubicTo(w*.85f,h*.33f,w*.85f,h*.67f,w,h)
        quadraticTo(w*.5f,h*.77f,0f,h)
        cubicTo(w*.15f,h*.67f,w*.15f,h*.33f,0f,0f)
        close()
    }
    34 -> flower
    35 -> star
    36 -> clover
    37 -> sparkle
    38 -> polygon(0f,.28f,.08f,0f,.32f,.14f,.68f,.14f,.92f,0f,1f,.28f,
        1f,.8f,.84f,1f,.16f,1f,0f,.8f)
    39 -> GenericShape { s,_ ->
        val w = s.width
        val h = s.height
        moveTo(0f,.5f*h)
        cubicTo(.07f*w,-h/6f,.93f*w,-h/6f,w,.5f*h)
        cubicTo(.93f*w,h*7f/6f,.07f*w,h*7f/6f,0f,.5f*h)
        close()
    }
    POINT_SHAPE -> {
        val points = pointKeys.indices.map { p.vertex(it) }
        GenericShape { size,_ ->
            points.forEachIndexed { i,v ->
                val x = v.x * size.width / 100f
                val y = v.y * size.height / 100f
                if (i == 0) moveTo(x,y) else lineTo(x,y)
            }
            close()
        }
    }
    CUSTOM_SHAPE -> {
        val (a,b,c,d) = corners.mapIndexed { i,k -> p?.get(k) ?: cornerDefaults[i] }
        when (p?.get(cornerType)) {
            1 -> CutCornerShape(a,b,c,d)
            2 -> mixedCorners(a,b,c,d,p?.get(cutCorners) ?: 5)
            else -> RoundedCornerShape(a,b,c,d)
        }
    }
    else -> RoundedCornerShape(when (form) { 1 -> 0; 2 -> 50; else -> radius })
}


// Bit order matches the editor, clockwise from the top left. At most half
// the shorter side is reserved per corner, even for narrow one-hand keys.
private fun mixedCorners(a: Int,b: Int,c: Int,d: Int,mask: Int) = GenericShape { s,_ ->
    val w = s.width
    val h = s.height
    val unit = s.minDimension / 100f
    fun corner(bit: Int,x: Float,y: Float,endX: Float,endY: Float) {
        if (mask and bit != 0) lineTo(endX,endY)
        else quadraticTo(x,y,endX,endY)
    }
    moveTo(a*unit,0f)
    lineTo(w-b*unit,0f)
    corner(2,w,0f,w,b*unit)
    lineTo(w,h-c*unit)
    corner(4,w,h,w-c*unit,h)
    lineTo(d*unit,h)
    corner(8,0f,h,0f,h-d*unit)
    lineTo(0f,a*unit)
    corner(1,0f,0f,a*unit,0f)
    close()
}
