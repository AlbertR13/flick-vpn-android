package app.flickvpn

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*
import kotlin.random.Random

private fun now() = if (ValueAnimator.areAnimatorsEnabled()) android.os.SystemClock.uptimeMillis() / 1000f else 0f

/** Film grain plus a few slowly wandering fireflies behind the whole screen. */
class Backdrop(context: Context, private val dark: Boolean) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grain = Paint().apply {
        val tile = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
        val r = Random(7)
        for (x in 0 until 160) for (y in 0 until 160) {
            val v = if (r.nextBoolean()) 255 else 0
            tile.setPixel(x, y, Color.argb(r.nextInt(if (dark) 14 else 18), v, v, v))
        }
        shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }
    private val glow = RadialGradient(0f, 0f, 1f, intArrayOf(
        Color.parseColor(if (dark) "#E6D8FF9A" else "#B36FA81E"), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
    private val matrix = Matrix()
    private val wash = Paint()
    private var colors = intArrayOf(0, 0)
    private var strength = 0f

    /** A soft wash for the connected protocol; an empty list fades it out. */
    fun tint(to: List<Int>) {
        if (to.isEmpty()) { on = false; return }
        on = true
        val next = intArrayOf(to.first(), to.last())
        if (!next.contentEquals(colors)) { colors = next; strength = 0f; shade() }
    }
    private var on = false
    private fun shade() {
        wash.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colors[0], colors[1], Shader.TileMode.CLAMP)
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = shade()

    override fun onDraw(c: Canvas) {
        strength += ((if (on) 1f else 0f) - strength) * .06f
        wash.alpha = (strength * if (dark) 46 else 34).toInt()
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), wash)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), grain)
        val t = now()
        val d = resources.displayMetrics.density
        for (i in 1..14) {
            val x = width * (.5f + .47f * sin(t * (.03f + i % 5 * .011f) + i * 2.4f))
            val y = height * (.5f + .47f * cos(t * (.025f + i % 3 * .014f) + i * 1.7f))
            val radius = (5 + i % 4 * 2) * d
            matrix.setScale(radius, radius); matrix.postTranslate(x, y)
            glow.setLocalMatrix(matrix)
            paint.shader = glow
            paint.alpha = (90 + 150 * abs(sin(t * .9f + i))).toInt()
            c.drawCircle(x, y, radius, paint)
        }
        postInvalidateDelayed(40)
    }
}

/** Jagged electric arcs circling the connect button while it is on. */
class Sparks(context: Context, private val color: Int) : View(context) {
    var active = false
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()

    override fun onDraw(c: Canvas) {
        if (!active) return
        val t = now()
        val r = Random((t * 14).toInt())
        val d = resources.displayMetrics.density
        for (wave in 0..2) {
            val base = width * (.37f + wave * .045f)
            path.reset()
            for (arc in 0..3) {
                val start = t * (1.1f + wave * .5f) * (if (wave == 1) -1 else 1) + arc * 1.571f
                for (s in 0..9) {
                    val a = start + s * .09f
                    val rad = base + (r.nextFloat() - .5f) * 11 * d
                    val x = width / 2f + cos(a) * rad
                    val y = height / 2f + sin(a) * rad
                    if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
            }
            paint.color = color; paint.alpha = 210 - wave * 60; paint.strokeWidth = (2.2f - wave * .5f) * d
            c.drawPath(path, paint)
        }
        postInvalidateDelayed(40)
    }
}
