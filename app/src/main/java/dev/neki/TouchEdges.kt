package dev.neki

import kotlin.math.abs

// Coordinates are fractions of the pressed key. Reassign only a short tap
// which starts at the edge and ends clearly inside the neighbouring letter.
internal sealed interface TouchEdge {
    fun near(x: Float, y: Float): Boolean
    fun letter(x0: Float, y0: Float, x: Float, y: Float): Char?
}

private class HorizontalEdge(
    private val left: Char?, private val right: Char?, private val width: Float = 1f
) : TouchEdge {
    override fun near(x: Float, y: Float) = x in 0f..1f && y in .08f..0.92f &&
        (left != null && x * width <= .14f || right != null && (1f-x)*width <= .14f)

    override fun letter(x0: Float, y0: Float, x: Float, y: Float): Char? {
        if (!near(x0,y0) || y !in .08f..0.92f || abs(y-y0) > .30f) return null
        return when {
            x0 < .5f && -x*width in .08f..0.35f -> left
            x0 > .5f && (x-1f)*width in .08f..0.35f -> right
            else -> null
        }
    }
}

private class SpaceEdge(
    private val row: String, private val start: Float, private val span: Float
) : TouchEdge {
    override fun near(x: Float, y: Float) = y in 0f..0.12f && x in 0f..1f

    override fun letter(x0: Float, y0: Float, x: Float, y: Float): Char? {
        if (!near(x0,y0) || x !in 0f..1f || -y !in .08f..0.34f || abs(x-x0)*span > .30f) return null
        val column = start + x*span
        if (column < 0f || abs(column % 1f - .5f) > .40f) return null
        return row.getOrNull(column.toInt())
    }
}

// Shared by touch geometry and Board. The split spacebar leaves exactly
// half of the bottom row's weight on either side of the physical gap.
internal const val MODE_WEIGHT = 1.5f
internal const val GLOBE_WEIGHT = 1.1f
internal const val ENTER_WEIGHT = 1.6f
internal const val SPACE_WEIGHT = 4.5f
private const val BEFORE_SPACE = MODE_WEIGHT + GLOBE_WEIGHT + 1f
private const val TOTAL = BEFORE_SPACE + SPACE_WEIGHT + 1f + ENTER_WEIGHT
internal const val SPACE_LEFT = TOTAL/2f - BEFORE_SPACE
internal const val SPACE_RIGHT = SPACE_WEIGHT - SPACE_LEFT

internal class TouchEdges(layout: LetterLayout, split: Boolean) {
    val rows: List<List<TouchEdge>> = layout.rows.map { row ->
        val seam = if (split) (row.length+1)/2 else -1
        row.mapIndexed { i, _ ->
            HorizontalEdge(
                if (i == seam) null else row.getOrNull(i-1),
                if (i+1 == seam) null else row.getOrNull(i+1)
            )
        }
    }
    private val bottom = layout.rows.last()
    val shift: TouchEdge = HorizontalEdge(null,bottom.first(),layout.side)
    val delete: TouchEdge = HorizontalEdge(bottom.last(),null,layout.side)
    val space: TouchEdge
    val rightSpace: TouchEdge?
    init {
        if (split) {
            val left = (bottom.length+1)/2
            val leftScale = 2f*(left + layout.side)/TOTAL
            val rightScale = 2f*(bottom.length - left + layout.side)/TOTAL
            space = SpaceEdge(bottom,BEFORE_SPACE*leftScale-layout.side,SPACE_LEFT*leftScale)
            rightSpace = SpaceEdge(bottom,left.toFloat(),SPACE_RIGHT*rightScale)
        } else {
            val scale = (bottom.length + 2f*layout.side)/TOTAL
            space = SpaceEdge(bottom,BEFORE_SPACE*scale-layout.side,SPACE_WEIGHT*scale)
            rightSpace = null
        }
    }
}
