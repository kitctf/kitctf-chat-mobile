package com.example.mattermost

import android.content.ClipData
import android.content.Context
import android.net.Uri
import android.os.Build
import android.graphics.Canvas
import android.graphics.Rect
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ContentInfoCompat
import androidx.core.view.ViewCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.widget.TextViewCompat

/**
 * The field a message is written in. It is Android's own text view, which underlines misspelled words and offers
 * corrections when one is tapped; Compose's text fields do neither.
 *
 * [value] replaces what the view holds only when the text differs, so the view keeps its cursor and underlines while
 * someone types. While [locked], typing changes nothing, but the keyboard stays open.
 */
@Composable
internal fun MessageField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    locked: Boolean,
    onView: (MessageEditText) -> Unit,
    // Pictures and videos pasted, or put in by the keyboard; their sources are valid only for a moment.
    onContent: (List<Uri>) -> Unit,
    modifier: Modifier = Modifier,
    // Less when a button sits to the left, which brings its own space.
    startPadding: Dp = 16.dp,
) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyLarge
    val density = LocalDensity.current
    val dark = isSystemInDarkTheme()
    Box(modifier) {
        // Drawn here and not as the view's hint, which would wrap a long channel name onto a second line.
        if (value.text.isEmpty()) Text(
            placeholder,
            Modifier.padding(start = startPadding, end = 12.dp, top = 13.5.dp, bottom = 12.5.dp).clearAndSetSemantics {},
            color = colors.onSurfaceVariant,
            style = style,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // A new view when the theme changes, as the cursor and the corrections popup take theirs from it.
        key(dark) {
            AndroidView(
                factory = { context ->
                    val theme = if (dark) R.style.MessageField_Dark else R.style.MessageField_Light
                    MessageEditText(ContextThemeWrapper(context, theme)).also(onView)
                },
                modifier = Modifier.fillMaxWidth(),
                update = { view ->
                    view.setTextColor(colors.onSurface.toArgb())
                    view.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSize.value)
                    view.letterSpacing = style.letterSpacing.value / style.fontSize.value
                    with(density) {
                        TextViewCompat.setLineHeight(view, style.lineHeight.roundToPx())
                        // A little more above than below: the line's extra height sits above the letters, which then look too high.
                        view.setPadding(startPadding.roundToPx(), 14.5.dp.roundToPx(), 12.dp.roundToPx(), 11.5.dp.roundToPx())
                        view.minHeight = 48.dp.roundToPx()
                    }
                    view.placeholder = placeholder
                    view.locked = locked
                    view.onValueChange = onValueChange
                    view.onContent = onContent
                    view.show(value)
                },
            )
        }
    }
}

internal class MessageEditText(context: Context) : EditText(context) {
    var placeholder = ""
    var locked = false
    var onValueChange: ((TextFieldValue) -> Unit)? = null
    var onContent: ((List<Uri>) -> Unit)? = null

    /** Set while the app changes the text, which is neither typing to report nor to hold back. */
    private var showing = false

    init {
        background = null
        gravity = Gravity.TOP or Gravity.START
        includeFontPadding = false
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN
        maxLines = 6
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        filters = arrayOf(InputFilter { _, _, _, dest, start, end ->
            if (locked && !showing) dest.subSequence(start, end) else null
        })
        // Paste, and what the keyboard offers as pictures, clips and stickers. Text goes on to the field as before.
        ViewCompat.setOnReceiveContentListener(this, MEDIA_TYPES) { _, payload ->
            val split = payload.partition { item -> item.uri != null }
            split.first?.let { found -> onContent?.invoke((0 until found.clip.itemCount).mapNotNull { found.clip.getItemAt(it).uri }) }
            split.second
        }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = report()
        })
    }

    // Before Android 12 the view doesn't tell the keyboard what it takes, nor pass on what the keyboard sends.
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val connection = super.onCreateInputConnection(outAttrs) ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return connection
        EditorInfoCompat.setContentMimeTypes(outAttrs, MEDIA_TYPES)
        return InputConnectionCompat.createWrapper(connection, outAttrs) { info, flags, extras ->
            if (flags and InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION != 0) {
                try {
                    info.requestPermission()
                } catch (e: Exception) {
                    return@createWrapper false
                }
            }
            val clip = ClipData(info.description, ClipData.Item(info.contentUri))
            val payload = ContentInfoCompat.Builder(clip, ContentInfoCompat.SOURCE_INPUT_METHOD)
                .setLinkUri(info.linkUri).setExtras(extras).build()
            ViewCompat.performReceiveContent(this, payload) == null
        }
    }

    fun show(value: TextFieldValue) {
        if (text.toString() == value.text) return
        showing = true
        text.replace(0, text.length, value.text)
        setSelection(value.selection.start.coerceIn(0, text.length), value.selection.end.coerceIn(0, text.length))
        showing = false
    }

    /** Takes the cursor and opens the keyboard, once the window has focus again if a sheet over it is closing. */
    fun type() {
        requestFocus()
        if (hasWindowFocus()) showKeyboard() else viewTreeObserver.addOnWindowFocusChangeListener(
            object : ViewTreeObserver.OnWindowFocusChangeListener {
                override fun onWindowFocusChanged(hasFocus: Boolean) {
                    if (!hasFocus) return
                    viewTreeObserver.removeOnWindowFocusChangeListener(this)
                    post { showKeyboard() }
                }
            },
        )
    }

    /** Hides the keyboard and keeps the cursor, which the keyboard's emoji panel inserts at. */
    fun hideKeyboard() {
        keyboard.hideSoftInputFromWindow(windowToken, 0)
    }

    private fun showKeyboard() {
        requestFocus()
        keyboard.showSoftInput(this, 0)
    }

    private val keyboard: InputMethodManager get() = context.getSystemService(InputMethodManager::class.java)

    // A view that loses focus, also by leaving the screen, would leave the keyboard open over whatever comes next.
    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        if (!focused) keyboard.hideSoftInputFromWindow(windowToken, 0)
    }

    /** Set when the cursor moved, until a frame has made sure that it shows. */
    private var followCursor = false

    /**
     * Past six lines the field scrolls inside itself. Two things go wrong with that offset. Deleting text shortens it,
     * but the view keeps the offset it had and shows the text pushed up with empty space below. And while typing
     * quickly, with a new line after each line, the offset trails the cursor by a line until the next change. Both are
     * put right here, before drawing: the offset is pulled back into range, and brought to the cursor after it moved.
     */
    override fun onDraw(canvas: Canvas) {
        val layout = layout
        if (layout != null) {
            val visible = height - compoundPaddingTop - compoundPaddingBottom
            val most = (layout.height - visible).coerceAtLeast(0)
            var target = scrollY.coerceAtMost(most)
            if (followCursor && !isLayoutRequested && selectionEnd >= 0) {
                followCursor = false
                val line = layout.getLineForOffset(selectionEnd)
                val top = layout.getLineTop(line)
                val bottom = layout.getLineBottom(line)
                if (bottom > target + visible) target = bottom - visible else if (top < target) target = top
                target = target.coerceIn(0, most)
            }
            if (target != scrollY) {
                val before = scrollY
                scrollTo(scrollX, target)
                // This frame is already set up for the old offset.
                canvas.translate(0f, (before - target).toFloat())
            }
        }
        super.onDraw(canvas)
    }

    private fun report() {
        if (showing) return
        onValueChange?.invoke(TextFieldValue(text.toString(), TextRange(selectionStart, selectionEnd)))
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        followCursor = true
        report()
    }

    // Text only: a message carries no styles, so none should show while writing it.
    override fun onTextContextMenuItem(id: Int): Boolean =
        super.onTextContextMenuItem(if (id == android.R.id.paste) android.R.id.pasteAsPlainText else id)

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (android.os.Build.VERSION.SDK_INT >= 26) info.hintText = placeholder
    }
}

/** What can be pasted or sent by the keyboard into the field as an attachment. */
private val MEDIA_TYPES = arrayOf("image/*", "video/*")
