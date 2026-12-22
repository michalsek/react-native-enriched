package com.swmansion.enriched.textinput

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BlendMode
import android.graphics.BlendModeColorFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.Spannable
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.util.AttributeSet
import android.util.Log
import android.util.Patterns
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.ViewCompat
import com.facebook.react.bridge.ReactContext
import com.facebook.react.bridge.ReadableArray
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.common.ReactConstants
import com.facebook.react.uimanager.PixelUtil
import com.facebook.react.uimanager.StateWrapper
import com.facebook.react.uimanager.UIManagerHelper
import com.facebook.react.views.text.ReactTypefaceUtils.applyStyles
import com.facebook.react.views.text.ReactTypefaceUtils.parseFontStyle
import com.facebook.react.views.text.ReactTypefaceUtils.parseFontWeight
import com.swmansion.enriched.common.EnrichedConstants
import com.swmansion.enriched.common.EnrichedSpanFlags
import com.swmansion.enriched.common.GumboNormalizer
import com.swmansion.enriched.common.SpaceKerning
import com.swmansion.enriched.common.SpaceKerningTable
import com.swmansion.enriched.common.TrailingLetterSpacing
import com.swmansion.enriched.common.dropFinalParagraphTerminator
import com.swmansion.enriched.common.parser.EnrichedParser
import com.swmansion.enriched.common.pixelFromSpOrDp
import com.swmansion.enriched.common.spans.EnrichedSpaceKerningSpan
import com.swmansion.enriched.textinput.events.MentionHandler
import com.swmansion.enriched.textinput.events.OnChangeCaretRectEvent
import com.swmansion.enriched.textinput.events.OnChangeContentSizeEvent
import com.swmansion.enriched.textinput.events.OnContextMenuItemPressEvent
import com.swmansion.enriched.textinput.events.OnInputBlurEvent
import com.swmansion.enriched.textinput.events.OnInputFocusEvent
import com.swmansion.enriched.textinput.events.OnRequestHtmlResultEvent
import com.swmansion.enriched.textinput.events.OnRequestStyleHeightsResultEvent
import com.swmansion.enriched.textinput.events.OnSubmitEditingEvent
import com.swmansion.enriched.textinput.spans.EnrichedInputH1Span
import com.swmansion.enriched.textinput.spans.EnrichedInputH2Span
import com.swmansion.enriched.textinput.spans.EnrichedInputH3Span
import com.swmansion.enriched.textinput.spans.EnrichedInputH4Span
import com.swmansion.enriched.textinput.spans.EnrichedInputH5Span
import com.swmansion.enriched.textinput.spans.EnrichedInputH6Span
import com.swmansion.enriched.textinput.spans.EnrichedInputImageSpan
import com.swmansion.enriched.textinput.spans.EnrichedLineHeightSpan
import com.swmansion.enriched.textinput.spans.EnrichedSpans
import com.swmansion.enriched.textinput.spans.interfaces.EnrichedInputSpan
import com.swmansion.enriched.textinput.styles.AlignmentStyles
import com.swmansion.enriched.textinput.styles.CustomStyles
import com.swmansion.enriched.textinput.styles.HtmlStyle
import com.swmansion.enriched.textinput.styles.InlineStyles
import com.swmansion.enriched.textinput.styles.ListStyles
import com.swmansion.enriched.textinput.styles.ParagraphStyles
import com.swmansion.enriched.textinput.styles.ParametrizedStyles
import com.swmansion.enriched.textinput.utils.EnrichedEditableFactory
import com.swmansion.enriched.textinput.utils.EnrichedSelection
import com.swmansion.enriched.textinput.utils.EnrichedSpanState
import com.swmansion.enriched.textinput.utils.ParagraphMarginSpacers
import com.swmansion.enriched.textinput.utils.RichContentReceiver
import com.swmansion.enriched.textinput.utils.ShortcutsHandler
import com.swmansion.enriched.textinput.utils.composedCharacterAlignedRange
import com.swmansion.enriched.textinput.utils.mergeSpannables
import com.swmansion.enriched.textinput.utils.setCheckboxClickListener
import com.swmansion.enriched.textinput.watchers.EnrichedSpanWatcher
import com.swmansion.enriched.textinput.watchers.EnrichedTextWatcher
import org.json.JSONArray
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException
import kotlin.math.ceil

class EnrichedTextInputView :
  AppCompatEditText,
  TextView.OnEditorActionListener {
  var stateWrapper: StateWrapper? = null
  val selection: EnrichedSelection? = EnrichedSelection(this)
  val spanState: EnrichedSpanState? = EnrichedSpanState(this)
  val inlineStyles: InlineStyles? = InlineStyles(this)
  val paragraphStyles: ParagraphStyles? = ParagraphStyles(this)
  val listStyles: ListStyles? = ListStyles(this)
  val shortcutsHandler: ShortcutsHandler? = ShortcutsHandler(this)
  val parametrizedStyles: ParametrizedStyles? = ParametrizedStyles(this)
  val alignmentStyles: AlignmentStyles? = AlignmentStyles(this)
  val customStyles: CustomStyles? = CustomStyles(this)
  var isDuringTransaction: Boolean = false
  var isRemovingMany: Boolean = false
  var isSettingValue: Boolean = false
  var isNormalizingParagraphMarginSpacers: Boolean = false
  private var trailingLetterSpacingInset: Int = 0
  var scrollEnabled: Boolean = true
  var allowFontScaling: Boolean = EnrichedConstants.ALLOW_FONT_SCALING_DEFAULT
    set(value) {
      if (field != value) {
        field = value
        // Invalidate the spannable factory so that it is recreated with the new allowFontScaling value
        cachedSpannableFactory = null
        val raw = fontSizeRaw
        if (raw != null) {
          setFontSize(raw) // re-invokes invalidateStyles internally
        } else {
          htmlStyle.invalidateStyles()
        }
        applyLineSpacing()
        reApplyHtmlStyleForSpans(htmlStyle, htmlStyle) // force re-apply
        spaceKerningDirty = true
      }
    }

  val mentionHandler: MentionHandler? = MentionHandler(this)
  var htmlStyle: HtmlStyle = HtmlStyle(this, null)
    set(value) {
      if (field != value) {
        val prev = field
        field = value
        reApplyHtmlStyleForSpans(prev, value)
        spaceKerningDirty = true
      }
    }

  var linkRegex: Pattern? = Patterns.WEB_URL
  var spanWatcher: EnrichedSpanWatcher? = null
  var layoutManager: EnrichedTextInputViewLayoutManager = EnrichedTextInputViewLayoutManager(this)

  var shouldEmitHtml: Boolean = false
  var shouldEmitOnChangeText: Boolean = false
  var shouldEmitContentSize: Boolean = false
    set(value) {
      field = value
      if (value) invalidate()
    }
  private var recentlyEmittedContentWidth: Int = -1
  private var recentlyEmittedContentHeight: Int = -1
  var shouldEmitCaretRect: Boolean = false
    set(value) {
      field = value
      recentlyEmittedCaretRect = null
      if (value) invalidate()
    }
  private var recentlyEmittedCaretRect: Rect? = null
  var experimentalSynchronousEvents: Boolean = false
  var useHtmlNormalizer: Boolean = false

  // Pair: (trigger, style)
  var textShortcuts: List<Pair<String, String>> = emptyList()

  private var fontSizeRaw: Float? = null
  var fontSize: Float? = null
  private var lineHeight: Float? = null
  var submitBehavior: String? = null
  private var autoFocus = false
  private var typefaceDirty = false
  private var didAttachToWindow = false
  private var detectScrollMovement = false
  private var fontFamily: String? = null
  private var fontStyle: Int = ReactConstants.UNSET
  private var fontWeight: Int = ReactConstants.UNSET
  private var defaultValue: CharSequence? = null
  private var defaultValueDirty: Boolean = false
  private var spaceKerningJson: String? = null
  private var spaceKerning: SpaceKerningTable? = null
  private var spaceKerningDirty = false

  private var inputMethodManager: InputMethodManager? = null

  private var cachedSpannableFactory: EnrichedTextInputSpannableFactory? = null
  private val spannableFactory: EnrichedTextInputSpannableFactory
    get() =
      cachedSpannableFactory
        ?: EnrichedTextInputSpannableFactory(context.assets, allowFontScaling).also { cachedSpannableFactory = it }

  private var contextMenuItems: List<Pair<Int, String>> = emptyList()

  constructor(context: Context) : super(context) {
    prepareComponent()
  }

  constructor(context: Context, attrs: AttributeSet) : super(context, attrs) {
    prepareComponent()
  }

  constructor(context: Context, attrs: AttributeSet, defStyleAttr: Int) : super(
    context,
    attrs,
    defStyleAttr,
  ) {
    prepareComponent()
  }

  override fun scrollTo(
    x: Int,
    y: Int,
  ) {
    // Android's internal cursor tracker gets confused by ALIGN_CENTER + LeadingMarginSpan
    // and attempts to scroll the text horizontally.
    // We lock the horizontal scroll to 0 to prevent the view from shifting.
    super.scrollTo(0, y)
  }

  override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
    var inputConnection = super.onCreateInputConnection(outAttrs)

    if (shouldSubmitOnReturn()) {
      // Remove the "No Enter Action" flag if it exists
      outAttrs.imeOptions = outAttrs.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION.inv()

      // Force the key to be "Done" (or whatever label you set) instead of "Return"
      // This ensures onEditorAction gets called instead of just inserting \n
      if (outAttrs.imeOptions and EditorInfo.IME_MASK_ACTION == EditorInfo.IME_ACTION_UNSPECIFIED) {
        outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_ACTION_DONE
      }
    }

    if (inputConnection != null) {
      inputConnection =
        EnrichedTextInputConnectionWrapper(
          inputConnection,
          context as ReactContext,
          this,
          experimentalSynchronousEvents,
        )
    }

    return inputConnection
  }

  init {
    inputMethodManager = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    ViewCompat.setOnReceiveContentListener(
      this,
      RichContentReceiver.MIME_TYPES,
      RichContentReceiver(this, context as ReactContext),
    )
  }

  private fun prepareComponent() {
    isSingleLine = false
    isHorizontalScrollBarEnabled = false
    isVerticalScrollBarEnabled = true
    gravity = Gravity.TOP or Gravity.START
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE

    breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
    hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
    includeFontPadding = false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      useBoundsForWidth = false
    }

    setPadding(0, 0, 0, 0)
    setBackgroundColor(Color.TRANSPARENT)

    // Ensure that every time new editable is created, it has EnrichedSpanWatcher attached
    val spanWatcher = EnrichedSpanWatcher(this)
    this.spanWatcher = spanWatcher

    setEditableFactory(EnrichedEditableFactory(spanWatcher))
    addTextChangedListener(EnrichedTextWatcher(this))

    // Handle checkbox list item clicks
    this.setCheckboxClickListener()

    setOnEditorActionListener(this)
    setReturnKeyLabel(DEFAULT_IME_ACTION_LABEL)
  }

  // Similar implementation to: https://github.com/facebook/react-native/blob/c1f5445f4a59d0035389725e47da58eb3d2c267c/packages/react-native/ReactAndroid/src/main/java/com/facebook/react/views/textinput/ReactTextInputManager.kt#L940
  override fun onEditorAction(
    v: TextView?,
    actionId: Int,
    event: KeyEvent?,
  ): Boolean {
    // Check if it's a valid keyboard action (Done, Next, etc.) or the Enter key (IME_NULL)
    val isAction = (actionId and EditorInfo.IME_MASK_ACTION) != 0 || actionId == EditorInfo.IME_NULL

    if (isAction) {
      val shouldSubmit = shouldSubmitOnReturn()
      val shouldBlur = shouldBlurOnReturn()

      if (shouldSubmit) {
        emitSubmitEditing()
      }

      if (shouldBlur) {
        clearFocus()
      }

      if (shouldSubmit || shouldBlur) {
        return true
      }
    }

    // Return false to let the system handle default behavior (like inserting \n)
    return false
  }

  private fun emitSubmitEditing() {
    val context = context as ReactContext
    val surfaceId = UIManagerHelper.getSurfaceId(context)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, id)
    dispatcher?.dispatchEvent(
      OnSubmitEditingEvent(
        surfaceId,
        id,
        text?.let { ParagraphMarginSpacers.publicText(it) },
        experimentalSynchronousEvents,
      ),
    )
  }

  // https://github.com/facebook/react-native/blob/36df97f500aa0aa8031098caf7526db358b6ddc1/packages/react-native/ReactAndroid/src/main/java/com/facebook/react/views/textinput/ReactEditText.kt#L295C1-L296C1
  override fun onTouchEvent(ev: MotionEvent): Boolean {
    when (ev.action) {
      MotionEvent.ACTION_DOWN -> {
        detectScrollMovement = true
        // Disallow parent views to intercept touch events, until we can detect if we should be
        // capturing these touches or not.
        this.parent.requestDisallowInterceptTouchEvent(true)
      }

      MotionEvent.ACTION_MOVE -> {
        if (detectScrollMovement) {
          if (!canScrollVertically(-1) &&
            !canScrollVertically(1) &&
            !canScrollHorizontally(-1) &&
            !canScrollHorizontally(1)
          ) {
            // We cannot scroll, let parent views take care of these touches.
            this.parent.requestDisallowInterceptTouchEvent(false)
          }
          detectScrollMovement = false
        }
      }
    }

    return super.onTouchEvent(ev)
  }

  override fun canScrollVertically(direction: Int): Boolean = scrollEnabled

  override fun canScrollHorizontally(direction: Int): Boolean = scrollEnabled

  override fun onSelectionChanged(
    selStart: Int,
    selEnd: Int,
  ) {
    val currentText = text
    if (currentText != null && BaseInputConnection.getComposingSpanStart(currentText) == -1) {
      val (alignedStart, alignedEnd) = currentText.composedCharacterAlignedRange(selStart, selEnd)
      if (alignedStart != minOf(selStart, selEnd) || alignedEnd != maxOf(selStart, selEnd)) {
        setSelection(alignedStart, alignedEnd)
        return
      }
    }

    super.onSelectionChanged(selStart, selEnd)
    selection?.onSelection(selStart, selEnd)
  }

  override fun clearFocus() {
    super.clearFocus()
    inputMethodManager?.hideSoftInputFromWindow(windowToken, 0)
  }

  override fun onFocusChanged(
    focused: Boolean,
    direction: Int,
    previouslyFocusedRect: Rect?,
  ) {
    super.onFocusChanged(focused, direction, previouslyFocusedRect)
    val context = context as ReactContext
    val surfaceId = UIManagerHelper.getSurfaceId(context)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, id)

    if (focused) {
      dispatcher?.dispatchEvent(OnInputFocusEvent(surfaceId, id, experimentalSynchronousEvents))
    } else {
      dispatcher?.dispatchEvent(OnInputBlurEvent(surfaceId, id, experimentalSynchronousEvents))
    }
  }

  override fun onTextContextMenuItem(id: Int): Boolean {
    when (id) {
      android.R.id.copy -> {
        handleCustomCopy()
        return true
      }

      android.R.id.pasteAsPlainText -> {
        handlePasteAsPlainText()
        return true
      }
    }
    return super.onTextContextMenuItem(id)
  }

  private fun handlePasteAsPlainText() {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = clipboard.primaryClip ?: return
    if (clip.itemCount == 0) return

    val item = clip.getItemAt(0)
    val plainText = item.coerceToText(context).toString()
    val plainTextItem = ClipData.Item(plainText)

    handleTextPaste(plainTextItem)
  }

  private fun handleCustomCopy() {
    val start = selectionStart
    val end = selectionEnd
    val spannable = text as Spannable

    if (start < end) {
      val selectedText = ParagraphMarginSpacers.publicText(spannable, start, end)
      val selectedHtml = EnrichedParser.toHtml(selectedText)

      val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
      val clip = ClipData.newHtmlText(EnrichedConstants.CLIPBOARD_TAG, selectedText, selectedHtml)
      clipboard.setPrimaryClip(clip)
    }
  }

  fun handleTextPaste(item: ClipData.Item) {
    val currentText = text as Spannable
    val start = selectionStart.coerceAtLeast(0)
    val end = selectionEnd.coerceAtLeast(0)
    val lengthBefore = currentText.length

    val pastedSpannable: Spannable =
      when {
        item.htmlText != null -> {
          val parsed = parseText(item.htmlText)
          (parsed as? Spannable) ?: return
        }

        item.text != null -> {
          SpannableString(item.text.toString())
        }

        else -> {
          return
        }
      }

    val finalText = currentText.mergeSpannables(start, end, pastedSpannable, htmlStyle)
    setValue(finalText, false)

    // replacement-safe: oldLength - removed + inserted
    val insertedLength = finalText.length - (lengthBefore - (end - start))
    val pasteEnd = (start + insertedLength).coerceIn(0, finalText.length)
    setSelection(ParagraphMarginSpacers.coerceIndex(text ?: finalText, pasteEnd))

    // Update links and mentions in the newly pasted range
    val editable = text as? Editable ?: return
    parametrizedStyles?.afterTextChanged(editable, start.coerceAtMost(pasteEnd), pasteEnd)
  }

  fun requestFocusProgrammatically() {
    requestFocus()
    inputMethodManager?.showSoftInput(this, 0)
    val start = selection?.start ?: text?.length ?: 0
    setSelection(start, selection?.end ?: start)
  }

  private fun normalizeHtmlIfNeeded(text: CharSequence): CharSequence {
    if (!useHtmlNormalizer) return text
    val normalized = GumboNormalizer.normalizeHtml(text.toString()) ?: return text

    return try {
      val parsed = EnrichedParser.fromHtml(normalized, htmlStyle, spannableFactory, linkRegex)
      ParagraphMarginSpacers.normalized(parsed.trimEnd('\n'))
    } catch (e: Exception) {
      Log.e(TAG, "Error parsing normalized HTML: ${e.message}")
      text
    }
  }

  private fun parseText(text: CharSequence): CharSequence {
    val isInternalHtml = text.startsWith("<html>") && text.endsWith("</html>")

    if (isInternalHtml) {
      try {
        val parsed = EnrichedParser.fromHtml(text.toString(), htmlStyle, spannableFactory, linkRegex)
        return ParagraphMarginSpacers.normalized(dropFinalParagraphTerminator(parsed))
      } catch (e: Exception) {
        Log.e(TAG, "Error parsing HTML: ${e.message}")
        return normalizeHtmlIfNeeded(text)
      }
    }

    return normalizeHtmlIfNeeded(text)
  }

  fun setValue(
    value: CharSequence?,
    shouldParseHtml: Boolean = true,
  ) {
    if (value == null) return

    isSettingValue = true
    try {
      val previousStart = selectionStart
      val previousEnd = selectionEnd

      runAsATransaction {
        val parsedText = if (shouldParseHtml) parseText(value) else value
        val newText =
          if (spaceKerning != null) {
            (parsedText as? Spannable ?: SpannableStringBuilder(parsedText)).also {
              SpaceKerning.update(it, spaceKerning, fontFamily, paint)
            }
          } else {
            parsedText
          }
        setText(newText)
        normalizeParagraphMarginSpacers()
        applyLineSpacing()

        observeAsyncImages()

        val textLength = text?.length ?: 0
        val start = ParagraphMarginSpacers.coerceIndex(text ?: "", previousStart.coerceIn(0, textLength))
        val end = ParagraphMarginSpacers.coerceIndex(text ?: "", previousEnd.coerceIn(start, textLength))
        val isBeforeAnchor =
          start == end &&
            start < textLength &&
            text?.get(start) == EnrichedConstants.ZWS &&
            (start == 0 || text?.get(start - 1) == '\n')
        if (isBeforeAnchor) setSelection(start + 1) else setSelection(start, end)
      }
    } finally {
      isSettingValue = false
    }
    layoutManager.invalidateLayout()
  }

  fun setCustomSelection(
    visibleStart: Int,
    visibleEnd: Int,
  ) {
    val actualStart = getActualIndex(visibleStart)
    val actualEnd = getActualIndex(visibleEnd)

    setSelection(actualStart, actualEnd)
  }

  // Helper: Walks through the string skipping ZWSPs to find the Nth visible character
  private fun getActualIndex(visibleIndex: Int): Int {
    val currentText = text as Spannable
    return ParagraphMarginSpacers.actualIndexForPublicIndex(currentText, visibleIndex)
  }

  /**
   * Finds all async images in the current text and sets up listeners
   * to redraw the text layout when they finish downloading.
   */
  private fun observeAsyncImages() {
    val liveText = text ?: return

    val spans = liveText.getSpans(0, liveText.length, EnrichedInputImageSpan::class.java)

    for (span in spans) {
      span.observeAsyncDrawableLoaded(liveText)
    }
  }

  fun setAutoFocus(autoFocus: Boolean) {
    this.autoFocus = autoFocus
  }

  fun setPlaceholder(placeholder: String?) {
    if (placeholder == null) return

    hint = placeholder
  }

  fun setPlaceholderTextColor(colorInt: Int?) {
    if (colorInt == null) return

    setHintTextColor(colorInt)
  }

  fun setSelectionColor(colorInt: Int?) {
    if (colorInt == null) return

    highlightColor = colorInt
  }

  fun setCursorColor(colorInt: Int?) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val cursorDrawable = textCursorDrawable ?: return

      if (colorInt != null) {
        cursorDrawable.colorFilter = BlendModeColorFilter(colorInt, BlendMode.SRC_IN)
      } else {
        cursorDrawable.clearColorFilter()
      }

      textCursorDrawable = cursorDrawable
    }
  }

  fun setReturnKeyLabel(returnKeyLabel: String?) {
    setImeActionLabel(returnKeyLabel, EditorInfo.IME_ACTION_UNSPECIFIED)
  }

  fun setColor(colorInt: Int?) {
    if (colorInt == null) {
      setTextColor(Color.BLACK)
      return
    }

    setTextColor(colorInt)
  }

  fun setFontSize(size: Float) {
    if (size == 0f) return
    fontSizeRaw = size

    val sizeInt = ceil(pixelFromSpOrDp(size, allowFontScaling))
    fontSize = sizeInt
    setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeInt)
    spaceKerningDirty = true

    // This ensured that newly created spans will take the new font size into account
    htmlStyle.invalidateStyles()
    layoutManager.invalidateLayout()
    forceScrollToSelection()
  }

  fun setLineHeight(height: Float) {
    lineHeight = if (height <= 0f) null else height
    applyLineSpacing()
    layoutManager.invalidateLayout()
    forceScrollToSelection()
  }

  private fun applyLineSpacing() {
    val spannable = text as? Spannable ?: return
    spannable
      .getSpans(0, spannable.length, EnrichedLineHeightSpan::class.java)
      .forEach { spannable.removeSpan(it) }

    val lh = lineHeight ?: return
    spannable.setSpan(
      EnrichedLineHeightSpan(lh, allowFontScaling),
      0,
      spannable.length,
      Spannable.SPAN_INCLUSIVE_INCLUSIVE,
    )
  }

  fun setFontFamily(family: String?) {
    if (family != fontFamily) {
      fontFamily = family
      typefaceDirty = true
      spaceKerningDirty = true
    }
  }

  fun setSpaceKerning(json: String?) {
    if (json == spaceKerningJson) return

    spaceKerningJson = json
    spaceKerning = SpaceKerningTable.fromJson(json)
    spaceKerningDirty = true
  }

  fun updateSpaceKerning(
    start: Int = 0,
    end: Int = text?.length ?: 0,
  ) {
    val editable = text ?: return
    if (spaceKerning == null && editable.getSpans(0, editable.length, EnrichedSpaceKerningSpan::class.java).isEmpty()) return

    SpaceKerning.update(editable, spaceKerning, fontFamily, paint, start, end)
  }

  fun setFontWeight(weight: String?) {
    val fontWeight = parseFontWeight(weight)

    if (fontWeight != fontStyle) {
      this.fontWeight = fontWeight
      typefaceDirty = true
    }
  }

  fun setFontStyle(style: String?) {
    val fontStyle = parseFontStyle(style)

    if (fontStyle != this.fontStyle) {
      this.fontStyle = fontStyle
      typefaceDirty = true
    }
  }

  fun setAutoCorrect(autoCorrect: Boolean) {
    val flagsToUnset = InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

    val flagsToSet =
      when (autoCorrect) {
        true -> InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        false -> InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
      }

    this.inputType = (this.inputType and flagsToUnset.inv()) or flagsToSet
  }

  fun setAutoCapitalize(flagName: String?) {
    val flag =
      when (flagName) {
        "none" -> InputType.TYPE_NULL
        "sentences" -> InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        "words" -> InputType.TYPE_TEXT_FLAG_CAP_WORDS
        "characters" -> InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        else -> InputType.TYPE_NULL
      }

    inputType = (
      inputType and
        InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS.inv() and
        InputType.TYPE_TEXT_FLAG_CAP_WORDS.inv() and
        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES.inv()
    ) or if (flag == InputType.TYPE_NULL) 0 else flag
  }

  fun setLinkRegex(config: ReadableMap?) {
    val patternStr = config?.getString("pattern")
    if (patternStr == null) {
      linkRegex = Patterns.WEB_URL
      return
    }

    if (config.getBoolean("isDefault")) {
      linkRegex = Patterns.WEB_URL
      return
    }

    if (config.getBoolean("isDisabled")) {
      linkRegex = null
      return
    }

    var flags = 0
    if (config.getBoolean("caseInsensitive")) flags = flags or Pattern.CASE_INSENSITIVE
    if (config.getBoolean("dotAll")) flags = flags or Pattern.DOTALL

    try {
      linkRegex = Pattern.compile("(?s).*?($patternStr).*", flags)
    } catch (_: PatternSyntaxException) {
      Log.w(TAG, "Invalid link regex pattern: $patternStr")
      linkRegex = Patterns.WEB_URL
    }
  }

  fun setContextMenuItems(items: ReadableArray?) {
    if (items == null) {
      contextMenuItems = emptyList()
      return
    }

    val result = mutableListOf<Pair<Int, String>>()
    for (i in 0 until items.size()) {
      val item = items.getMap(i) ?: continue
      val text = item.getString("text") ?: continue
      result.add(Pair(i, text))
    }

    contextMenuItems = result
  }

  override fun startActionMode(
    callback: ActionMode.Callback?,
    type: Int,
  ): ActionMode? {
    if (contextMenuItems.isEmpty()) {
      return super.startActionMode(callback, type)
    }

    val wrappedCallback =
      object : ActionMode.Callback2() {
        override fun onCreateActionMode(
          mode: ActionMode,
          menu: Menu,
        ): Boolean {
          val result = callback?.onCreateActionMode(mode, menu) ?: false
          for ((index, text) in contextMenuItems) {
            menu.add(Menu.NONE, CONTEXT_MENU_ITEM_ID + index, Menu.NONE, text)
          }

          return result
        }

        override fun onPrepareActionMode(
          mode: ActionMode,
          menu: Menu,
        ) = callback?.onPrepareActionMode(mode, menu) ?: false

        override fun onActionItemClicked(
          mode: ActionMode,
          menuItem: MenuItem,
        ): Boolean {
          val itemId = menuItem.itemId
          if (itemId < CONTEXT_MENU_ITEM_ID) {
            return callback?.onActionItemClicked(mode, menuItem) ?: false
          }

          val selStart = selection?.start ?: 0
          val selEnd = selection?.end ?: 0
          val itemText = contextMenuItems.getOrNull(itemId - CONTEXT_MENU_ITEM_ID)?.second ?: return false
          emitContextMenuItemPressEvent(itemText)
          mode.finish()
          post {
            // Ensures selection is not lost after the action mode is finished
            if (selStart in 0..selEnd) {
              setSelection(selStart, selEnd)
            }
          }
          return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
          callback?.onDestroyActionMode(mode)
        }
      }

    return super.startActionMode(wrappedCallback, type)
  }

  private fun emitContextMenuItemPressEvent(itemText: String) {
    val start = selection?.start ?: return
    val end = selection.end
    val styleState = spanState?.getStyleStatePayload() ?: return
    val currentText = text ?: return
    val selectedText =
      ParagraphMarginSpacers
        .publicText(currentText, start, end)
        .toString()
        .replace(EnrichedConstants.ZWS_STRING, "")

    val visibleStart = ParagraphMarginSpacers.publicIndexBefore(currentText, start)
    val visibleEnd = ParagraphMarginSpacers.publicIndexBefore(currentText, end)

    val reactContext = context as ReactContext
    val surfaceId = UIManagerHelper.getSurfaceId(reactContext)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id)
    dispatcher?.dispatchEvent(
      OnContextMenuItemPressEvent(
        surfaceId,
        id,
        itemText,
        selectedText,
        visibleStart,
        visibleEnd,
        styleState,
        experimentalSynchronousEvents,
      ),
    )
  }

  // https://github.com/facebook/react-native/blob/36df97f500aa0aa8031098caf7526db358b6ddc1/packages/react-native/ReactAndroid/src/main/java/com/facebook/react/views/textinput/ReactEditText.kt#L283C2-L284C1
  // After the text changes inside an EditText, TextView checks if a layout() has been requested.
  // If it has, it will not scroll the text to the end of the new text inserted, but wait for the
  // next layout() to be called. However, we do not perform a layout() after a requestLayout(), so
  // we need to override isLayoutRequested to force EditText to scroll to the end of the new text
  // immediately.
  override fun isLayoutRequested(): Boolean = false

  override fun getCompoundPaddingRight(): Int = super.getCompoundPaddingRight() + trailingLetterSpacingInset

  fun updateTrailingLetterSpacingInset() {
    val inset = TrailingLetterSpacing.insetPx(text)
    if (inset == trailingLetterSpacingInset) return

    trailingLetterSpacingInset = inset
    breakStrategy = breakStrategy
  }

  fun afterUpdateTransaction() {
    updateTypeface()
    updateDefaultValue()
    updateSpaceKerningIfDirty()
    updateTrailingLetterSpacingInset()
  }

  private fun updateSpaceKerningIfDirty() {
    if (!spaceKerningDirty) return

    spaceKerningDirty = false
    updateSpaceKerning()
    layoutManager.invalidateLayout()
  }

  fun setDefaultValue(value: CharSequence?) {
    defaultValue = value
    defaultValueDirty = true
  }

  fun setVerticalAlignment(value: String?) {
    val verticalGravity =
      when (value) {
        "center" -> Gravity.CENTER_VERTICAL
        "bottom" -> Gravity.BOTTOM
        else -> Gravity.TOP
      }
    gravity = verticalGravity or Gravity.START
  }

  fun shouldBlurOnReturn(): Boolean = submitBehavior == "blurAndSubmit"

  fun shouldSubmitOnReturn(): Boolean = submitBehavior == "submit" || submitBehavior == "blurAndSubmit"

  private fun updateDefaultValue() {
    if (!defaultValueDirty) return

    defaultValueDirty = false
    setValue(defaultValue ?: "")
  }

  private fun updateTypeface() {
    if (!typefaceDirty) return
    typefaceDirty = false

    val newTypeface = applyStyles(typeface, fontStyle, fontWeight, fontFamily, context.assets)
    typeface = newTypeface
    paint.typeface = newTypeface

    layoutManager.invalidateLayout()
  }

  internal fun toggleStyle(name: String) {
    when (name) {
      EnrichedSpans.BOLD -> inlineStyles?.toggleStyle(EnrichedSpans.BOLD)
      EnrichedSpans.ITALIC -> inlineStyles?.toggleStyle(EnrichedSpans.ITALIC)
      EnrichedSpans.UNDERLINE -> inlineStyles?.toggleStyle(EnrichedSpans.UNDERLINE)
      EnrichedSpans.STRIKETHROUGH -> inlineStyles?.toggleStyle(EnrichedSpans.STRIKETHROUGH)
      EnrichedSpans.INLINE_CODE -> inlineStyles?.toggleStyle(EnrichedSpans.INLINE_CODE)
      EnrichedSpans.H1 -> paragraphStyles?.toggleStyle(EnrichedSpans.H1)
      EnrichedSpans.H2 -> paragraphStyles?.toggleStyle(EnrichedSpans.H2)
      EnrichedSpans.H3 -> paragraphStyles?.toggleStyle(EnrichedSpans.H3)
      EnrichedSpans.H4 -> paragraphStyles?.toggleStyle(EnrichedSpans.H4)
      EnrichedSpans.H5 -> paragraphStyles?.toggleStyle(EnrichedSpans.H5)
      EnrichedSpans.H6 -> paragraphStyles?.toggleStyle(EnrichedSpans.H6)
      EnrichedSpans.CODE_BLOCK -> paragraphStyles?.toggleStyle(EnrichedSpans.CODE_BLOCK)
      EnrichedSpans.BLOCK_QUOTE -> paragraphStyles?.toggleStyle(EnrichedSpans.BLOCK_QUOTE)
      EnrichedSpans.ORDERED_LIST -> listStyles?.toggleStyle(EnrichedSpans.ORDERED_LIST)
      EnrichedSpans.UNORDERED_LIST -> listStyles?.toggleStyle(EnrichedSpans.UNORDERED_LIST)
      EnrichedSpans.CHECKBOX_LIST -> listStyles?.toggleStyle(EnrichedSpans.CHECKBOX_LIST)
      else -> Log.w(TAG, "Unknown style: $name")
    }

    layoutManager.invalidateLayout()
  }

  private fun removeStyle(
    name: String,
    start: Int,
    end: Int,
  ): Boolean {
    val removed =
      when (name) {
        EnrichedSpans.BOLD -> inlineStyles?.removeStyle(EnrichedSpans.BOLD, start, end)
        EnrichedSpans.ITALIC -> inlineStyles?.removeStyle(EnrichedSpans.ITALIC, start, end)
        EnrichedSpans.UNDERLINE -> inlineStyles?.removeStyle(EnrichedSpans.UNDERLINE, start, end)
        EnrichedSpans.STRIKETHROUGH -> inlineStyles?.removeStyle(EnrichedSpans.STRIKETHROUGH, start, end)
        EnrichedSpans.INLINE_CODE -> inlineStyles?.removeStyle(EnrichedSpans.INLINE_CODE, start, end)
        EnrichedSpans.H1 -> paragraphStyles?.removeStyle(EnrichedSpans.H1, start, end)
        EnrichedSpans.H2 -> paragraphStyles?.removeStyle(EnrichedSpans.H2, start, end)
        EnrichedSpans.H3 -> paragraphStyles?.removeStyle(EnrichedSpans.H3, start, end)
        EnrichedSpans.H4 -> paragraphStyles?.removeStyle(EnrichedSpans.H4, start, end)
        EnrichedSpans.H5 -> paragraphStyles?.removeStyle(EnrichedSpans.H5, start, end)
        EnrichedSpans.H6 -> paragraphStyles?.removeStyle(EnrichedSpans.H6, start, end)
        EnrichedSpans.CODE_BLOCK -> paragraphStyles?.removeStyle(EnrichedSpans.CODE_BLOCK, start, end)
        EnrichedSpans.BLOCK_QUOTE -> paragraphStyles?.removeStyle(EnrichedSpans.BLOCK_QUOTE, start, end)
        EnrichedSpans.ORDERED_LIST -> listStyles?.removeStyle(EnrichedSpans.ORDERED_LIST, start, end)
        EnrichedSpans.UNORDERED_LIST -> listStyles?.removeStyle(EnrichedSpans.UNORDERED_LIST, start, end)
        EnrichedSpans.CHECKBOX_LIST -> listStyles?.removeStyle(EnrichedSpans.CHECKBOX_LIST, start, end)
        EnrichedSpans.LINK -> parametrizedStyles?.removeStyle(EnrichedSpans.LINK, start, end)
        EnrichedSpans.IMAGE -> parametrizedStyles?.removeStyle(EnrichedSpans.IMAGE, start, end)
        EnrichedSpans.MENTION -> parametrizedStyles?.removeStyle(EnrichedSpans.MENTION, start, end)
        else -> false
      }

    return removed == true
  }

  private fun getTargetRange(name: String): Pair<Int, Int> {
    val result =
      when (name) {
        EnrichedSpans.BOLD -> inlineStyles?.getStyleRange()
        EnrichedSpans.ITALIC -> inlineStyles?.getStyleRange()
        EnrichedSpans.UNDERLINE -> inlineStyles?.getStyleRange()
        EnrichedSpans.STRIKETHROUGH -> inlineStyles?.getStyleRange()
        EnrichedSpans.INLINE_CODE -> inlineStyles?.getStyleRange()
        EnrichedSpans.H1 -> paragraphStyles?.getStyleRange()
        EnrichedSpans.H2 -> paragraphStyles?.getStyleRange()
        EnrichedSpans.H3 -> paragraphStyles?.getStyleRange()
        EnrichedSpans.H4 -> paragraphStyles?.getStyleRange()
        EnrichedSpans.H5 -> paragraphStyles?.getStyleRange()
        EnrichedSpans.H6 -> paragraphStyles?.getStyleRange()
        EnrichedSpans.CODE_BLOCK -> paragraphStyles?.getStyleRange()
        EnrichedSpans.BLOCK_QUOTE -> paragraphStyles?.getStyleRange()
        EnrichedSpans.ORDERED_LIST -> listStyles?.getStyleRange()
        EnrichedSpans.UNORDERED_LIST -> listStyles?.getStyleRange()
        EnrichedSpans.CHECKBOX_LIST -> listStyles?.getStyleRange()
        EnrichedSpans.LINK -> parametrizedStyles?.getStyleRange()
        EnrichedSpans.IMAGE -> parametrizedStyles?.getStyleRange()
        EnrichedSpans.MENTION -> parametrizedStyles?.getStyleRange()
        else -> Pair(0, 0)
      }

    return result ?: Pair(0, 0)
  }

  private fun verifyStyle(name: String): Boolean {
    val mergingConfig = EnrichedSpans.getMergingConfigForStyle(name, htmlStyle) ?: return true
    val conflictingStyles = mergingConfig.conflictingStyles
    val blockingStyles = mergingConfig.blockingStyles
    val isEnabling = spanState?.getStart(name) == null
    if (!isEnabling) return true

    for (style in blockingStyles) {
      if (spanState?.getStart(style) != null) {
        spanState.setStart(name, null)
        return false
      }
    }

    for (style in conflictingStyles) {
      val start = selection?.start ?: 0
      val end = selection?.end ?: 0
      val lengthBefore = text?.length ?: 0

      runAsATransaction {
        val targetRange = getTargetRange(name)
        val removed = removeStyle(style, targetRange.first, targetRange.second)
        if (removed) {
          spanState?.setStart(style, null)
        }
      }

      val lengthAfter = text?.length ?: 0
      val charactersRemoved = lengthBefore - lengthAfter
      val finalEnd =
        if (charactersRemoved > 0) {
          (end - charactersRemoved).coerceAtLeast(0)
        } else {
          end
        }

      val finalStart = start.coerceAtLeast(0).coerceAtMost(finalEnd)
      selection?.onSelection(finalStart, finalEnd)
    }

    return true
  }

  fun verifyAndToggleStyle(name: String) {
    val isValid = verifyStyle(name)
    if (!isValid) return

    val (rangeStart, rangeEnd) = getTargetRange(name)

    runAsATransaction {
      toggleStyle(name)
    }

    parametrizedStyles?.onStyleToggled(name, rangeStart, rangeEnd)
  }

  fun toggleCheckboxListItem(checked: Boolean) {
    val isValid = verifyStyle(EnrichedSpans.CHECKBOX_LIST)
    if (!isValid) return

    listStyles?.toggleCheckboxListStyle(checked)
  }

  fun addLink(
    start: Int,
    end: Int,
    text: String,
    url: String,
  ) {
    val isValid = verifyStyle(EnrichedSpans.LINK)
    if (!isValid) return

    val (linkStart, linkEnd) = getComposedCharacterAlignedActualRange(start, end) ?: return
    parametrizedStyles?.setLinkSpan(linkStart, linkEnd, text, url)
  }

  fun removeLink(
    start: Int,
    end: Int,
  ) {
    val (linkStart, linkEnd) = getComposedCharacterAlignedActualRange(start, end) ?: return
    parametrizedStyles?.removeLinkSpans(linkStart, linkEnd)
  }

  private fun getComposedCharacterAlignedActualRange(
    start: Int,
    end: Int,
  ): Pair<Int, Int>? = this.text?.composedCharacterAlignedRange(getActualIndex(start), getActualIndex(end))

  fun addImage(
    src: String,
    width: Float,
    height: Float,
  ) {
    val isValid = verifyStyle(EnrichedSpans.IMAGE)
    if (!isValid) return

    parametrizedStyles?.setImageSpan(src, width, height)
    layoutManager.invalidateLayout()
  }

  fun startMention(indicator: String) {
    val isValid = verifyStyle(EnrichedSpans.MENTION)
    if (!isValid) return

    parametrizedStyles?.startMention(indicator)
  }

  fun addMention(
    indicator: String,
    text: String,
    attributes: Map<String, String>,
  ) {
    val isValid = verifyStyle(EnrichedSpans.MENTION)
    if (!isValid) return

    parametrizedStyles?.setMentionSpan(text, indicator, attributes)
  }

  fun setTextAlignment(alignment: String) {
    runAsATransaction {
      alignmentStyles?.setAlignment(alignment)
    }
    selection?.validateStyles()
  }

  fun setStyle(
    styleJSON: String,
    collapsedSelectionMode: String,
  ) {
    val isValid = verifyStyle(EnrichedSpans.CUSTOM_STYLE)
    if (!isValid) return

    runAsATransaction {
      customStyles?.setStyle(styleJSON, collapsedSelectionMode)
    }
    updateSpaceKerning(selectionStart, selectionEnd)
    updateTrailingLetterSpacingInset()
    layoutManager.invalidateLayout()
  }

  fun requestHTML(requestId: Int) {
    val html =
      try {
        EnrichedParser.toHtmlWithDefault(text?.let { ParagraphMarginSpacers.publicText(it) })
      } catch (_: Exception) {
        null
      }

    val reactContext = context as ReactContext
    val surfaceId = UIManagerHelper.getSurfaceId(reactContext)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id)
    dispatcher?.dispatchEvent(OnRequestHtmlResultEvent(surfaceId, id, requestId, html, experimentalSynchronousEvents))
  }

  fun requestStyleHeights(
    requestId: Int,
    stylesJSON: String,
    collapsedSelectionMode: String,
  ) {
    val styles = runCatching { JSONArray(stylesJSON) }.getOrDefault(JSONArray())
    val contentWidth = (width - paddingLeft - paddingRight).toFloat()
    val heights =
      (0 until styles.length()).mapNotNull { index ->
        val styledText = customStyles?.getStyledCopy(styles.getJSONObject(index), collapsedSelectionMode) ?: return@mapNotNull null
        if (spaceKerning != null) SpaceKerning.update(styledText, spaceKerning, fontFamily, paint)
        MeasurementStore.measureHeight(contentWidth, styledText, paint).toDouble()
      }

    val reactContext = context as ReactContext
    val surfaceId = UIManagerHelper.getSurfaceId(reactContext)
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id)
    dispatcher?.dispatchEvent(OnRequestStyleHeightsResultEvent(surfaceId, id, requestId, heights, experimentalSynchronousEvents))
  }

  fun mergeParagraphsJoinedAtMarginSpacers(
    index: Int,
    removesParagraphBreak: Boolean,
  ): Int {
    if (isNormalizingParagraphMarginSpacers) return index
    val editable = text ?: return index

    isNormalizingParagraphMarginSpacers = true
    try {
      return ParagraphMarginSpacers.mergeParagraphsJoinedAt(editable, index, removesParagraphBreak)
    } finally {
      isNormalizingParagraphMarginSpacers = false
    }
  }

  fun normalizeParagraphMarginSpacers() {
    if (isNormalizingParagraphMarginSpacers) return
    val editable = text ?: return

    isNormalizingParagraphMarginSpacers = true
    try {
      ParagraphMarginSpacers.normalize(editable)
    } finally {
      isNormalizingParagraphMarginSpacers = false
    }
  }

  // Sometimes setting up style triggers many changes in sequence
  // Eg. removing conflicting styles -> changing text -> applying spans
  // In such scenario we want to prevent from handling side effects (eg. onTextChanged)
  fun runAsATransaction(block: () -> Unit) {
    try {
      isDuringTransaction = true
      block()
    } finally {
      isDuringTransaction = false
    }
  }

  override fun onDraw(canvas: Canvas) {
    super.onDraw(canvas)
    tryEmittingContentSize()
    tryEmittingCaretRect()
  }

  private fun tryEmittingCaretRect() {
    if (!shouldEmitCaretRect) return

    val textLayout = layout ?: return
    val caretOffset = selectionEnd
    if (caretOffset < 0) return

    val line = textLayout.getLineForOffset(caretOffset)
    val left = totalPaddingLeft + textLayout.getPrimaryHorizontal(caretOffset).toInt() - scrollX
    val top = totalPaddingTop + textLayout.getLineTop(line) - scrollY
    val bottom = totalPaddingTop + textLayout.getLineBottom(line) - scrollY
    val caretRect = Rect(left, top, left + PixelUtil.toPixelFromDIP(CARET_WIDTH_DP).toInt(), bottom)

    if (caretRect == recentlyEmittedCaretRect) return

    val reactContext = context as? ReactContext ?: return
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id) ?: return
    val surfaceId = UIManagerHelper.getSurfaceId(reactContext)

    recentlyEmittedCaretRect = caretRect
    dispatcher.dispatchEvent(
      OnChangeCaretRectEvent(
        surfaceId,
        id,
        PixelUtil.toDIPFromPixel(caretRect.left.toFloat()).toDouble(),
        PixelUtil.toDIPFromPixel(caretRect.top.toFloat()).toDouble(),
        PixelUtil.toDIPFromPixel(caretRect.width().toFloat()).toDouble(),
        PixelUtil.toDIPFromPixel(caretRect.height().toFloat()).toDouble(),
        experimentalSynchronousEvents,
      ),
    )
  }

  private fun tryEmittingContentSize() {
    if (!shouldEmitContentSize) return

    val textLayout = layout ?: return
    val contentWidth = textLayout.width
    val contentHeight = textLayout.height

    if (contentWidth == recentlyEmittedContentWidth && contentHeight == recentlyEmittedContentHeight) return

    val reactContext = context as? ReactContext ?: return
    val dispatcher = UIManagerHelper.getEventDispatcherForReactTag(reactContext, id) ?: return
    val surfaceId = UIManagerHelper.getSurfaceId(reactContext)

    recentlyEmittedContentWidth = contentWidth
    recentlyEmittedContentHeight = contentHeight
    dispatcher.dispatchEvent(
      OnChangeContentSizeEvent(
        surfaceId,
        id,
        PixelUtil.toDIPFromPixel(contentWidth.toFloat()).toDouble(),
        PixelUtil.toDIPFromPixel(contentHeight.toFloat()).toDouble(),
        experimentalSynchronousEvents,
      ),
    )
  }

  private fun forceScrollToSelection() {
    val textLayout = layout ?: return
    val cursorOffset = selectionStart
    if (cursorOffset <= 0) return

    val selectedLineIndex = textLayout.getLineForOffset(cursorOffset)
    val selectedLineTop = textLayout.getLineTop(selectedLineIndex)
    val selectedLineBottom = textLayout.getLineBottom(selectedLineIndex)
    val visibleTextHeight = height - paddingTop - paddingBottom

    if (visibleTextHeight <= 0) return

    val visibleTop = scrollY
    val visibleBottom = scrollY + visibleTextHeight
    var targetScrollY = scrollY

    if (selectedLineTop < visibleTop) {
      targetScrollY = selectedLineTop
    } else if (selectedLineBottom > visibleBottom) {
      targetScrollY = selectedLineBottom - visibleTextHeight
    }

    val maxScrollY = (textLayout.height - visibleTextHeight).coerceAtLeast(0)
    targetScrollY = targetScrollY.coerceIn(0, maxScrollY)
    scrollTo(scrollX, targetScrollY)
  }

  private fun isHeadingBold(
    style: HtmlStyle,
    span: EnrichedInputSpan,
  ): Boolean =
    when (span) {
      is EnrichedInputH1Span -> style.h1Bold
      is EnrichedInputH2Span -> style.h2Bold
      is EnrichedInputH3Span -> style.h3Bold
      is EnrichedInputH4Span -> style.h4Bold
      is EnrichedInputH5Span -> style.h5Bold
      is EnrichedInputH6Span -> style.h6Bold
      else -> false
    }

  private fun shouldRemoveBoldFromHeading(
    span: EnrichedInputSpan,
    prevStyle: HtmlStyle,
    nextStyle: HtmlStyle,
  ): Boolean {
    val wasBold = isHeadingBold(prevStyle, span)
    val isNowBold = isHeadingBold(nextStyle, span)

    return !wasBold && isNowBold
  }

  private fun reApplyHtmlStyleForSpans(
    previousHtmlStyle: HtmlStyle,
    nextHtmlStyle: HtmlStyle,
  ) {
    val spannable = text as? Spannable ?: return
    if (spannable.isEmpty()) return

    var shouldEmitStateChange = false

    runAsATransaction {
      val spans = spannable.getSpans(0, spannable.length, EnrichedInputSpan::class.java)
      for (span in spans) {
        if (!span.dependsOnHtmlStyle) continue

        val start = spannable.getSpanStart(span)
        val end = spannable.getSpanEnd(span)
        val flags = spannable.getSpanFlags(span)

        if (start == -1 || end == -1) continue

        // Check if we need to remove explicit bold spans
        if (shouldRemoveBoldFromHeading(span, previousHtmlStyle, nextHtmlStyle)) {
          val isRemoved = removeStyle(EnrichedSpans.BOLD, start, end)
          if (isRemoved) shouldEmitStateChange = true
        }

        spannable.removeSpan(span)
        val newSpan = span.rebuildWithStyle(htmlStyle)
        spannable.setSpan(newSpan, start, end, EnrichedSpanFlags.forSpan(newSpan, flags))
      }

      if (shouldEmitStateChange) {
        selection?.validateStyles()
      }
    }
    normalizeParagraphMarginSpacers()
    layoutManager.invalidateLayout()
    forceScrollToSelection()
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()

    // https://github.com/facebook/react-native/blob/36df97f500aa0aa8031098caf7526db358b6ddc1/packages/react-native/ReactAndroid/src/main/java/com/facebook/react/views/textinput/ReactEditText.kt#L946
    // setTextIsSelectable internally calls setText(), which fires afterTextChanged that should be marked as a transaction to avoid unwanted side effects
    runAsATransaction { super.setTextIsSelectable(true) }

    if (autoFocus && !didAttachToWindow) {
      requestFocusProgrammatically()
    }

    didAttachToWindow = true
  }

  companion object {
    const val TAG = "EnrichedTextInputView"
    private const val CONTEXT_MENU_ITEM_ID = 10000
    const val DEFAULT_IME_ACTION_LABEL = "DONE"
    private const val CARET_WIDTH_DP = 2f
  }
}
