package app.flickvpn

import android.content.Context
import android.graphics.*
import android.view.View
import android.widget.AbsListView
import android.widget.ListView
import kotlin.math.*

/** A list shaped like Access's server wheel: rows curve and fade away from the highlighted middle. */
class Wheel(context: Context, private val surface: Int, private val tick: Int, private val ink: Int) : ListView(context) {
    companion object { const val ROW = 68 }
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spacer = View(context)
    private val foot = View(context)

    init {
        divider = null; selector = android.graphics.drawable.ColorDrawable(0); isVerticalScrollBarEnabled = false
        addHeaderView(spacer, null, false); addFooterView(foot, null, false)
        setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(v: AbsListView, state: Int) { if (state == 0) snap() }
            override fun onScroll(v: AbsListView, a: Int, b: Int, c: Int) = invalidate()
        })
    }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val pad = max(0, (h - ROW * d).toInt() / 2)
        post { for (v in listOf(spacer, foot)) v.layoutParams = AbsListView.LayoutParams(-1, pad) }
    }
    private fun snap() {
        val off = (0 until childCount).map { getChildAt(it) }.filter { it !== spacer && it !== foot }
            .map { (it.top + it.bottom) / 2 - height / 2 }.minByOrNull { abs(it) } ?: return
        if (abs(off) > 2) smoothScrollBy(off, 200)
    }
    override fun dispatchDraw(canvas: Canvas) {
        val mid = height / 2f
        paint.color = surface
        canvas.drawRoundRect(44 * d, mid - ROW * d / 2, width.toFloat(), mid + ROW * d / 2, 20 * d, 20 * d, paint)
        paint.color = tick; paint.strokeWidth = 1.5f * d
        for (i in -7..7) {
            if (i == 0) continue
            val a = i * .13f
            val x = 24 * d + (1 - cos(a)) * 90 * d
            canvas.drawLine(x, mid + i * 32 * d, x + 9 * d * cos(a), mid + i * 32 * d + 9 * d * sin(a), paint)
        }
        paint.color = ink
        canvas.drawPath(Path().apply { moveTo(2 * d, mid - 7 * d); lineTo(14 * d, mid); lineTo(2 * d, mid + 7 * d); close() }, paint)
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val far = min(1f, abs((v.top + v.bottom) / 2 - mid) / max(1f, mid))
            v.alpha = 1f - far * .75f
            v.translationX = far * far * 56 * d
        }
        super.dispatchDraw(canvas)
    }
}
