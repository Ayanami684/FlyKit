package io.github.aiexile.flykit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.withClip
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal fun Context.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

internal class MenuStyle(context: Context) {
    val dark = context.resources.configuration.isNightModeActive
    val text = if (dark) 0xfff4f5f7.toInt() else 0xff191b20.toInt()
    val secondary = if (dark) 0xffc8c9ce.toInt() else 0xff60636a.toInt()
    val accent = if (dark) 0xff92bcff.toInt() else 0xff0059cc.toInt()
    val chip = if (dark) 0x21ffffff else 0x54ffffff
    val field = if (dark) 0x26ffffff else 0x88ffffff.toInt()
    val placeholder = if (dark) 0x21ffffff else 0x10000000
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

internal sealed interface MenuRow {
    data class Heading(val title: String) : MenuRow
    data class Entry(val item: Zoom.Item) : MenuRow
    data class Folder(val expanded: Boolean, val preview: List<Zoom.Item>) : MenuRow

    companion object {
        fun rows(page: MenuCache.Page, query: String, expanded: Boolean): List<MenuRow> = buildList {
            val term = query.trim().lowercase(Locale.ROOT)
            val tools = if (term.isEmpty()) page.tools else page.tools.filter { it.matches(term) }
            val apps = if (term.isEmpty()) page.apps else page.apps.filter { it.matches(term) }
            val fold = term.isEmpty() && tools.size > 8
            if (tools.isNotEmpty()) {
                add(Heading("工具"))
                for (item in if (fold && !expanded) tools.take(7) else tools) add(Entry(item))
                if (fold) add(Folder(expanded, tools.drop(7).take(4)))
            }
            if (apps.isNotEmpty()) {
                add(Heading("应用"))
                for (item in apps) add(Entry(item))
            }
            if (isEmpty()) add(Heading("没有匹配的工具或应用"))
        }
    }
}

/** One binding owns all of its icon work. Recycled cells cannot receive stale results. */
@SuppressLint("ViewConstructor")
internal class MenuTile(context: Context, private val style: MenuStyle, private val slot: Boolean = false) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = this@MenuTile.style.text
        typeface = this@MenuTile.style.medium
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
            .coerceAtMost(context.dp(15).toFloat())
    }
    private val bounds = RectF()
    private val clip = Path()
    private val images = arrayOfNulls<Bitmap>(4)
    private var job: Job? = null
    private var folder = false
    private var collapse = false
    private var label = ""
    private var visibleLabel = ""
    private var badge = ""

    init {
        isFocusable = true
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Button"

    fun reset() {
        job?.cancel()
        job = null
        images.fill(null)
        if (isAttachedToWindow || scaleX != 1f || scaleY != 1f) animate().cancel()
        scaleX = 1f
        scaleY = 1f
    }

    fun bind(
        row: MenuRow, position: Int?, scope: CoroutineScope, cache: MenuCache,
        pinned: Map<String, Bitmap>, click: () -> Unit,
    ) {
        reset()
        folder = row is MenuRow.Folder
        collapse = row is MenuRow.Folder && row.expanded
        val items = when (row) {
            is MenuRow.Entry -> listOf(row.item)
            is MenuRow.Folder -> if (collapse) emptyList() else row.preview
            else -> error("A heading is not a tile")
        }
        label = if (folder) (if (collapse) "收起" else "展开") else items.first().title
        badge = when {
            slot -> "−"
            !folder && position != null && position >= 0 -> (position + 1).toString()
            else -> ""
        }
        contentDescription = when {
            folder || position == null -> label
            position < 0 -> "添加$label"
            else -> "移除$label"
        }
        setOnClickListener { click() }
        updateLabel()
        for ((i, item) in items.withIndex()) images[i] = pinned[item.id] ?: cache.cached(item)
        if (items.indices.any { images[it] == null }) {
            job = scope.launch {
                for ((i, item) in items.withIndex()) {
                    if (images[i] == null) images[i] = cache.icon(item)
                }
                invalidate()
            }
        }
        invalidate()
    }

    override fun setPressed(pressed: Boolean) {
        if (pressed == isPressed) return
        super.setPressed(pressed)
        val scale = if (pressed) .94f else 1f
        animate().scaleX(scale).scaleY(scale).setDuration(if (pressed) 60 else 105).start()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = updateLabel()

    private fun updateLabel() {
        if (!slot && width > 0) visibleLabel = TextUtils.ellipsize(
            label, labelPaint, (width - context.dp(6)).coerceAtLeast(1).toFloat(), TextUtils.TruncateAt.END,
        ).toString()
    }

    private fun image(canvas: Canvas, bitmap: Bitmap?, x: Float, y: Float, side: Float) {
        bounds.set(x, y, x + side, y + side)
        val radius = side * .29f
        paint.color = if (bitmap == null) style.placeholder else Color.WHITE
        if (bitmap == null) {
            canvas.drawRoundRect(bounds, radius, radius, paint)
        } else {
            clip.rewind()
            clip.addRoundRect(bounds, radius, radius, Path.Direction.CW)
            canvas.withClip(clip) { drawBitmap(bitmap, null, bounds, paint) }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val side = minOf(if (slot) 34f * d else 46f * d, width - 6f * d).coerceAtLeast(1f)
        val x = (width - side) / 2f
        val y = if (slot) (height - side) / 2f else 5f * d
        image(canvas, if (folder) null else images[0], x, y, side)
        if (collapse) {
            paint.strokeWidth = 2f * d
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = style.text
            canvas.drawLine(x + side * .32f, y + side * .58f, x + side / 2, y + side * .4f, paint)
            canvas.drawLine(x + side / 2, y + side * .4f, x + side * .68f, y + side * .58f, paint)
        } else if (folder) {
            for (i in 0..3) {
                val left = x + side * (.155f + i % 2 * .37f)
                val top = y + side * (.155f + i / 2 * .37f)
                image(canvas, images[i], left, top, side * .32f)
            }
        }
        if (!slot) {
            val baseline = height - 11f * d - (labelPaint.ascent() + labelPaint.descent()) / 2
            canvas.drawText(visibleLabel, width / 2f, baseline, labelPaint)
        }
        if (badge.isNotEmpty()) {
            val cx = minOf(x + side, width - 9f * d)
            val cy = 9f * d
            paint.color = if (slot) 0xffdc3745.toInt() else 0xff096cff.toInt()
            canvas.drawCircle(cx, cy, 9f * d, paint)
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = style.medium
            paint.textSize = (if (slot) 16f else 11f) * d
            canvas.drawText(badge, cx, cy - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }
}

internal class MenuGrid(
    private val style: MenuStyle,
    private val scope: CoroutineScope,
    private val cache: MenuCache,
    private val pinned: Map<String, Bitmap>,
    private val choose: (Zoom.Item) -> Unit,
    private val toggleFolder: () -> Unit,
) : RecyclerView.Adapter<MenuGrid.Holder>() {
    class Holder(view: View) : RecyclerView.ViewHolder(view)

    private var rows: List<MenuRow> = emptyList()
    private var selection: List<Zoom.Item>? = null

    fun createView(context: Context) = RecyclerView(context, null, 0).apply {
        layoutManager = GridLayoutManager(context, 4).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (rows[position] is MenuRow.Heading) 4 else 1
            }
        }
        itemAnimator = null
        setHasFixedSize(true)
        setPadding(context.dp(6), 0, context.dp(6), context.dp(12))
        clipToPadding = false
        setItemViewCacheSize(8)
        adapter = this@MenuGrid
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(items: List<MenuRow>) {
        rows = items
        notifyDataSetChanged()
    }

    fun select(draft: List<Zoom.Item>?) {
        selection = draft
        notifyItemRangeChanged(0, itemCount, "selection")
    }

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = if (rows[position] is MenuRow.Heading) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context = parent.context
        val view = if (viewType == 0) TextView(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(context.dp(16), 0, context.dp(16), 0)
            textSize = 14f
            typeface = style.medium
            setTextColor(style.text)
            isAccessibilityHeading = true
        } else MenuTile(context, style)
        view.layoutParams = RecyclerView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, context.dp(if (viewType == 0) 36 else 78),
        )
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        if (row is MenuRow.Heading) {
            (holder.itemView as TextView).text = row.title
        } else {
            val index = if (row is MenuRow.Entry) selection?.indexOfFirst { it.id == row.item.id } else null
            (holder.itemView as MenuTile).bind(row, index, scope, cache, pinned) {
                if (row is MenuRow.Entry) choose(row.item) else toggleFolder()
            }
        }
    }

    override fun onViewRecycled(holder: Holder) {
        (holder.itemView as? MenuTile)?.reset()
    }
}
