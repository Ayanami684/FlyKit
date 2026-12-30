package io.github.aiexile.flykit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.view.WindowInsets
import androidx.core.view.isVisible
import androidx.core.view.doOnPreDraw
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@SuppressLint("ViewConstructor", "SetTextI18n")
internal class MoreMenuContent(
    context: Context,
    private val zoom: Zoom,
    private var snapshot: Zoom.Config,
    private val finish: (String?) -> Unit,
) : FrameLayout(context) {
    private val scope = MainScope()
    private val style = MenuStyle(context, snapshot.wheelStyle)
    private val cache = zoom.menuCache
    private val slots get() = snapshot.apps.filterNot { it.pkg == BuildConfig.APPLICATION_ID }
    private val pinned = slots.associate { it.pkg to it.icon }
    private var saving = false
    private var draft: List<Zoom.Item>? = null
    private var expanded = false
    private var query = ""
    private var editor: EditText? = null
    private val header = FrameLayout(context)
    private val close = action("关闭") { cancel() }
    private val edit = action("编辑") { edit() }
    private val settings = action("FlyKit 设置  ›") { finish(Zoom.OPEN_SETTINGS) }.apply {
        contentDescription = "打开 FlyKit 设置"
        setTextColor(style.accent)
        setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, TypedValue.COMPLEX_UNIT_DIP)
    }
    private val count = text("", 17f).apply {
        typeface = Typeface.DEFAULT_BOLD
        isVisible = false
    }
    private val selected = LinearLayout(context)
    private val search = LinearLayout(context)
    private val prompt = text("搜索工具或应用", 15f).apply {
        setTextColor(style.secondary)
        gravity = Gravity.CENTER_VERTICAL
    }
    private val clear = text("×", 22f).apply {
        contentDescription = "清空搜索"
        isVisible = false
        setOnClickListener { editor?.text?.clear() }
    }
    private val grid = MenuGrid(style, scope, cache, pinned, ::choose, ::toggleFolder)
    private val list = grid.createView(context)
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val sourceIcon = if (style.fluid) snapshot.apps.lastOrNull { it.pkg == BuildConfig.APPLICATION_ID }
        ?.let { entry ->
            ImageView(context).apply {
                setImageBitmap(entry.icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                alpha = 0f
            }
        } else null

    init {
        isFocusableInTouchMode = true
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        setOnClickListener { hideKeyboard() }
        header.addView(close, LayoutParams(context.dp(60), MATCH_PARENT, Gravity.START))
        header.addView(settings, LayoutParams(context.dp(112), MATCH_PARENT, Gravity.CENTER))
        header.addView(count, LayoutParams(context.dp(112), MATCH_PARENT, Gravity.CENTER))
        header.addView(edit, LayoutParams(context.dp(60), MATCH_PARENT, Gravity.END))
        column.addView(header, row(40))
        selected.gravity = Gravity.CENTER_VERTICAL
        selected.isVisible = false
        column.addView(selected, row(48, 6))
        search.background = pill(style.field)
        search.gravity = Gravity.CENTER_VERTICAL
        search.setOnClickListener { startSearch() }
        search.addView(Magnifier(context, style.secondary), LinearLayout.LayoutParams(context.dp(40), MATCH_PARENT))
        search.addView(prompt, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        search.addView(clear, LinearLayout.LayoutParams(context.dp(40), MATCH_PARENT))
        column.addView(search, row(40, 10))
        column.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = context.dp(4) })
        sourceIcon?.let { addView(it, MATCH_PARENT, MATCH_PARENT) }
        addView(column, MATCH_PARENT, MATCH_PARENT)
        if (cache.page != null) filter() else {
            grid.submit(listOf(MenuRow.Heading("正在读取应用…")))
            scope.launch {
                if (cache.load() == null) grid.submit(listOf(MenuRow.Heading("无法读取应用"))) else filter()
            }
        }
    }

    private fun row(height: Int, top: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, context.dp(height)).apply {
        marginStart = context.dp(16)
        marginEnd = context.dp(16)
        topMargin = context.dp(top)
    }

    private fun text(label: String, size: Float) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        typeface = style.medium
        textSize = size
        setTextColor(style.text)
        isSingleLine = true
        includeFontPadding = false
    }

    private fun pill(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = context.dp(24).toFloat()
    }

    private fun action(label: String, click: () -> Unit) = text(label, 14f).apply {
        background = RippleDrawable(ColorStateList.valueOf(style.placeholder), pill(style.chip), null)
        setOnClickListener { click() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Leave a scrollable results area when the IME shortens a landscape window.
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val compact = height < context.dp(270)
        header.isVisible = !compact || editor?.hasFocus() != true
        selected.isVisible = draft != null && !compact
        val inset = if (compact) 4 else 18
        column.setPadding(0, context.dp(inset), 0, 0)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    // These properties belong to the window transition. Edit and folder
    // animations keep ownership of the individual rows' translations.
    fun reveal(expansion: Float) {
        fun phase(start: Float, end: Float): Float {
            val t = ((expansion - start) / (end - start)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }
        val top = phase(.12f, .66f)
        val content = phase(.24f, .94f)
        sourceIcon?.alpha = 1 - phase(.035f, .23f)
        column.alpha = top
        column.translationY = context.dp(15) * (1 - top)
        list.scaleX = .93f + .07f * content
        list.scaleY = list.scaleX
    }

    private fun toggleFolder() {
        val page = cache.page ?: return
        if (query.isNotBlank()) return
        expanded = !expanded
        grid.animateFolder(list, page, expanded)
    }

    private fun filter() {
        val page = cache.page ?: return
        grid.submit(if (!expanded && query.isBlank()) page.collapsed else MenuRow.rows(page, query, expanded))
        (list.layoutManager as GridLayoutManager).scrollToPositionWithOffset(0, 0)
    }

    // Keep the IME, spell checker and text editor off the initial display path.
    private fun startSearch() {
        val field = editor ?: EditText(context).apply {
            hint = prompt.text
            setHintTextColor(style.secondary)
            setTextColor(style.text)
            textSize = 15f
            typeface = style.medium
            gravity = Gravity.CENTER_VERTICAL
            background = null
            setPadding(0, 0, 0, 0)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            doAfterTextChanged {
                query = it.toString()
                clear.isVisible = query.isNotEmpty()
                filter()
            }
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) { hideKeyboard(); true } else false
            }
            setOnFocusChangeListener { _, _ -> this@MoreMenuContent.requestLayout() }
            search.removeView(prompt)
            search.addView(this, 1, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            editor = this
        }
        field.requestFocus()
        field.post {
            if (field.isAttachedToWindow && field.hasFocus()) field.windowInsetsController?.show(WindowInsets.Type.ime())
        }
    }

    private fun hideKeyboard() {
        if (editor?.hasFocus() == true) {
            windowInsetsController?.hide(WindowInsets.Type.ime())
            requestFocus()
        }
    }

    fun back() {
        if (editor?.hasFocus() == true || query.isNotEmpty()) {
            editor?.text?.clear()
            hideKeyboard()
        } else cancel()
    }

    private fun cancel() {
        if (saving) return
        if (draft == null) finish(null) else updateDraft(null)
    }

    private fun edit() {
        if (saving) return
        val items = draft
        hideKeyboard()
        if (items == null) {
            updateDraft(slots.map { Zoom.Item(it.pkg, it.title, null) })
        } else if (items.isNotEmpty()) {
            val ids = items.map { it.id }
            if (ids.joinToString(",") == snapshot.stored) return updateDraft(null)
            saving = true
            close.isEnabled = false
            edit.isEnabled = false
            edit.text = "保存中"
            zoom.saveShortcuts(snapshot, ids.toTypedArray()) { saved ->
                scope.launch {
                    saving = false
                    close.isEnabled = true
                    if (saved != null) snapshot = saved
                    updateDraft(if (saved == null) items else null)
                }
            }
        }
    }

    private fun choose(item: Zoom.Item) {
        if (saving) return
        val items = draft
        when {
            items == null -> finish(item.id)
            items.any { it.id == item.id } -> updateDraft(items.filterNot { it.id == item.id })
            items.size < Swipe.MAX -> updateDraft(items + item)
            else -> Toast.makeText(context, "最多选择 ${Swipe.MAX} 项，请先移除一项", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateDraft(items: List<Zoom.Item>?) {
        if ((draft == null) != (items == null) && style.fluid && isLaidOut && isAttachedToWindow &&
            ValueAnimator.areAnimatorsEnabled()) {
            animateEdit(items != null)
        }
        draft = items
        close.text = if (items == null) "关闭" else "取消"
        edit.text = if (items == null) "编辑" else "完成"
        edit.isEnabled = items?.isEmpty() != true
        edit.alpha = if (edit.isEnabled) 1f else .4f
        edit.setTextColor(if (items == null) style.text else style.accent)
        settings.isVisible = items == null
        count.isVisible = items != null
        if (items != null) count.text = "轮盘 ${items.size}/${Swipe.MAX}"
        for (i in 0 until selected.childCount) (selected.getChildAt(i) as? MenuTile)?.reset()
        selected.removeAllViews()
        selected.isVisible = items != null
        if (items != null) repeat(Swipe.MAX) { index ->
            val item = items.getOrNull(index)
            val slot = if (item == null) text("+", 19f).apply {
                setTextColor(style.secondary)
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            } else MenuTile(context, style, true).apply {
                bind(MenuRow.Entry(item), index, scope, cache, pinned) { choose(item) }
            }
            selected.addView(slot, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        }
        grid.select(items)
        requestLayout()
    }

    // Lay out the new rows once. Carry the current visual position across a rapid reversal.
    private fun animateEdit(entering: Boolean) {
        val beforeSearch = search.y
        val beforeList = list.y
        val title = if (entering) count else settings
        doOnPreDraw {
            if ((draft != null) != entering) return@doOnPreDraw
            fun settle(view: View, offset: Float, alpha: Float = 1f) {
                view.animate().cancel()
                view.translationY = offset
                view.alpha = alpha
                view.animate().translationY(0f).alpha(1f).setInterpolator(style.settle)
                    .setDuration(if (entering) 245 else 195).start()
            }
            settle(search, beforeSearch - search.top)
            settle(list, beforeList - list.top)
            settle(title, context.dp(4).toFloat(), 0f)
            if (entering && selected.isVisible) settle(selected, -context.dp(9).toFloat(), 0f)
        }
    }

    fun dispose() {
        grid.endMotion()
        scope.cancel()
        hideKeyboard()
        list.stopScroll()
        list.adapter = null
    }
}

@SuppressLint("ViewConstructor")
private class Magnifier(context: Context, tint: Int) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        strokeWidth = 1.5f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val x = width / 2f
        val y = height / 2f
        canvas.drawCircle(x, y - d, 6f * d, stroke)
        canvas.drawLine(x + 4.3f * d, y + 3.3f * d, x + 10f * d, y + 9f * d, stroke)
    }
}
