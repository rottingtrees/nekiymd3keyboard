package dev.neki

import androidx.compose.foundation.shape.*
import androidx.compose.ui.graphics.Shape
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey

internal val shapeNames = listOf("Радиус","Прямые","Овал","Без фона","Лепесток","Соты","Срез",
    "Лист","Арка","Чаша","Капля","Скоба","Парус","Бирка","Билет","Щит","Кристалл",
    "Ромб","Трапеция","Наклон","Катушка","Волна","Подушка","Своя форма",
    "Галька","Грань","Крыло","Фонарь","Веер","Бант")
internal const val CUSTOM_SHAPE = 23
internal val cutCorners = intPreferencesKey("cutCorners")
internal val cornerType = intPreferencesKey("cornerType")
internal val corners = List(4) { intPreferencesKey("corner$it") }
internal val cornerDefaults = listOf(42,12,30,4)

private fun polygon(vararg xy: Float) = GenericShape { size,_ ->
    moveTo(size.width * xy[0],size.height * xy[1])
    for (i in 2 until xy.size step 2) lineTo(size.width * xy[i],size.height * xy[i+1])
    close()
}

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
