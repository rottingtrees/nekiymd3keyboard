package dev.neki

import android.content.*
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.*
import androidx.savedstate.*

import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import android.os.SystemClock
import kotlinx.coroutines.*
import android.util.JsonReader

class Keyboard : InputMethodService(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    override val viewModelStore = ViewModelStore()
    private val controller = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = controller.savedStateRegistry
    val history by lazy { ClipStore.history(applicationContext) }
    private val stamps by lazy { getSharedPreferences("clipboard-state",MODE_PRIVATE) }
    private var pendingShot: Pair<Clip,Long>? = null
    private var showingShot = false
    private var showingCode = false
    private val shots by lazy {
        ScreenshotWatcher(this,lifecycleScope) { clip,time ->
            pendingShot = clip to time
            offerShot()
        }
    }
    var previewImage by mutableStateOf("")
        private set
    private var copiedImage = ""
    private val pendingImages = mutableSetOf<Pair<Long,android.net.Uri>>()
    private val importedImages = mutableSetOf<android.net.Uri>()
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java)!! }
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { capture(changed = true) }
    private var recording = false
    private var policy = FieldPolicy.RAW
    private var dictionary by mutableStateOf(LocalDictionary(emptyList()))
    val allowHistory get() = active && policy.history
    // The pointer handler must survive a dictionary finishing its load mid-press.
    val allowsTypingAssistance get() = active && policy.typing
    private val inputWords get() = if (policy.history) dictionary else dictionary.builtIn
    private var prefs by mutableStateOf<Preferences?>(null)
    private var profile = Profile.NORMAL
    private val handler = Handler(Looper.getMainLooper())
    private var deletion by mutableStateOf<WordDeletion?>(null)
    internal val canRestoreWords get() = deletion != null
    private val expireDeletion = DeferredWork(handler) { deletion = null }
    private val readContext = DeferredWork(handler) { reconcile() }
    private val startLookup = DeferredWork(handler) { lookupWords() }
    private var recordedAt = 0L
    private val buffer = EditorBuffer()
    private val selections = SelectionUpdates(::selectionChanged)
    private val cadence = TypingCadence()
    private var contextRead: Job? = null
    private var lookup: Job? = null
    private var hintVersion = -1L
    private var correctionVersion = -1L
    private var learnedJob: Job? = null
    private var skipCorrection = false
    private var glideVersion = -1L
    // Main thread only. Never persist a rejection or carry it to another editor.
    private val rejected = LinkedHashMap<String,String>()
    private var learning = false
    private var typedWord = ""
    private var learningState: Preferences = emptyPreferences()
    private var previousTyped: LearningContext? = null
    private var modelJob: Job? = null
    private var languages = listOf(Language.RU,Language.EN)
    var layout by mutableStateOf(LetterLayout(Language.RU))
        private set
    private var opposite: LetterLayout? = null
    private var paired: LetterLayout? = null

    fun nextLanguage() {
        val config = prefs ?: return
        val target = languages[(languages.indexOf(layout.language)+1)%languages.size]
        if (target == layout.language) return
        select(config,target)
        if (config[rememberLanguage] == false) return
        lifecycleScope.launch {
            try {
                store.edit { state ->
                    if (state[rememberLanguage] != false && config[languageOrder] == state[languageOrder]) {
                        state[lastLanguage] = target.code
                    }
                }
            } catch (_: IOException) {
                // The active layout is already usable if the preference cannot be saved.
            }
        }
    }

    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        val code = newSubtype?.locale?.substringBefore('_') ?: return
        val target = languages.find { it.code == code } ?: return
        // Android may send the system locale while binding a new IME. Only
        // an explicit switch on the keyboard should change the saved layout.
        if (active) select(prefs ?: return,target)
    }

    private fun updatePersonalWords() {
        dictionary.personal = prefs?.get(personalWords).orEmpty().filter(layout.language::accepts).toSet()
    }

    // Learning writes can arrive after each space. Never parse hundreds of entries
    // on the IME thread, and do not apply a result after switching dictionaries.
    private fun updateLearnedWords() {
        learnedJob?.cancel()
        val target = dictionary
        if (!target.ready) return
        if (!learning) {
            target.learned = emptySet()
            target.learnedNext = emptyMap()
            target.swipeChoices = emptyMap()
            target.typedChoices = emptyMap()
            hints = Hints()
            updateHints()
            return
        }
        val lang = layout.language
        val state = learningState
        learnedJob = lifecycleScope.launch {
            val (words,pairs,choices) = withContext(Dispatchers.Default) {
                val words = learnedEntries(state[lang.countsKey()].orEmpty()).filterTo(linkedSetOf(),lang::accepts)
                val pairs = continuationIndex(lang,state[learnedPairs].orEmpty(),state[learnedPhrases].orEmpty(),
                    state[learnedLongPhrases].orEmpty(),state[learnedFiveWords].orEmpty())
                val choices = nextWords(state[learnedSwipeChoices].orEmpty(),lang)
                val typed = nextWords(state[learnedTypedChoices].orEmpty(),lang)
                if (words.toList() == target.learned.toList() && pairs == target.learnedNext &&
                    choices == target.swipeChoices && typed == target.typedChoices) null else Triple(words,pairs,choices to typed)
            } ?: return@launch
            if (target !== dictionary || !learning) return@launch
            target.learned = words
            target.learnedNext = pairs
            target.swipeChoices = choices.first
            target.typedChoices = choices.second
            updateHints()
        }
    }

    private fun select(config: Preferences,lang: Language) {
        val selected = config.layoutFor(lang)
        val other = when (lang) {
            Language.RU -> Language.EN
            Language.EN -> Language.RU
            else -> null
        }?.takeIf { it in languages && config[fixLayout] == true }?.let { config.layoutFor(it) }
        val secondary = if (config[dualHints] == true)
            pairedLanguage(lang,languages)?.let { config.layoutFor(it) } else null
        if (selected == layout && other == opposite && secondary == paired && modelJob != null) return
        paired = secondary
        layout = selected
        opposite = other
        modelJob?.cancel()
        learnedJob?.cancel()
        lookup?.cancel()
        startLookup.cancel()
        correctionVersion = -1L
        resetEdits()
        hints = Hints()
        dictionary = LocalDictionary(emptyList())
        modelJob = lifecycleScope.launch {
            val loaded = withContext(Dispatchers.Default) {
                val index = wordIndex(applicationContext,selected)
                ensureActive()
                val second = secondary?.let { wordIndex(applicationContext,it) }
                ensureActive()
                LocalDictionary(index,second).apply {
                    if (other != null) conversion = LayoutConversion(selected,other,
                        wordIndex(applicationContext,other).rank.keys)
                }
            }
            dictionary = loaded
            // Retry a failed asset read on the next field, without blocking typing.
            if (!loaded.ready) modelJob = null
            updatePersonalWords()
            updateLearnedWords()
            if (learning) updateHints()
        }
    }
    private var lastGlide: GlideEdit? = null
    private var pending: Correction? = null
    private var pendingMacro: MacroUndo? = null
    private var autoSpacePending = false
    private var lastSpace = -1000L
    private var active = false
    private var previewExpiry: Job? = null
    private var previewTimestamp = 0L
    private var dismissedTimestamp = 0L
    var pastePreview by mutableStateOf("")
        private set
    var capitalize by mutableStateOf(false)
        private set
    private var macros by mutableStateOf(MacroCatalog(emptyList()))
    internal val availableMacros get() = if (active && policy.suggestions) macros.items else emptyList()
    internal val supportsMacros get() = active && policy.suggestions
    internal var offers by mutableStateOf(emptyList<InlineOffer>())
        private set
    var hints by mutableStateOf(Hints())
        private set
    var session by mutableIntStateOf(0)
        private set
    internal var pad: Pad? = null
        private set
    var actionLabel = "↵"

    override fun onCreate() {
        super.onCreate()
        controller.performAttach()
        controller.performRestore(null)
        lifecycle.currentState = Lifecycle.State.CREATED
        lifecycleScope.launch {
            learningStore.data.collect { state ->
                learningState = state
                learning = state[learningEnabled] == true
                updateLearnedWords()
                if (!learning) {
                    typedWord = ""
                    previousTyped = null
                }
            }
        }
        lifecycleScope.launch {
            store.data.collect { raw ->
                // Saving the last language must not replace KeyHost while another
                // finger is already typing on the new layout.
                val config = if (raw[lastLanguage] == null) raw else raw.toMutablePreferences().apply {
                    remove(lastLanguage)
                }.toPreferences()
                if (prefs == config) return@collect
                val changed = prefs?.get(clipImages) != config[clipImages] || prefs?.enabled(10) != config.enabled(10) || recording != config.enabled(7)
                val old = prefs
                if (old?.get(macroData) != config[macroData]) {
                    macros = withContext(Dispatchers.Default) {
                        MacroCatalog(Macro.decode(config[macroData]))
                    }
                }
                prefs = config
                val order = Language.enabled(config[languageOrder])
                val target = when {
                    old == null -> initialLanguage(order,raw[lastLanguage],config[rememberLanguage] != false)
                    order != languages -> order.first()
                    else -> layout.language
                }
                languages = order
                select(config,target)
                if (old?.get(personalWords) != config[personalWords]) updatePersonalWords()
                val previous = profile
                profile = config.profile()
                if (previous != profile && active) requestRefreshRate()
                if (old?.pauseIdleBackground != config.pauseIdleBackground) resetBackgroundTimer()
                if (recording != config.enabled(7)) {
                    recording = config.enabled(7)
                    if (recording) clipboard.addPrimaryClipChangedListener(listener)
                    else clipboard.removePrimaryClipChangedListener(listener)
                }
                if (old == null || old[screenshotsSince] != config[screenshotsSince] ||
                    old.enabled(7) != recording) {
                    pendingShot = null
                    if (showingShot) dismissPaste()
                    shots.update(config[screenshotsSince].takeIf { recording })
                }
                if (changed) capture()
                updateHints()
            }
        }
    }

    private fun safeClip(): ClipData? {
        if (active && !policy.history) return null
        return runCatching {
            val data = clipboard.primaryClip ?: return null
            data.takeUnless {
                it.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true ||
                    it.description.timestamp == stamps.getLong("private",Long.MIN_VALUE)
            }
        }.getOrNull()
    }

    private fun clipText(data: ClipData) =
        (0 until data.itemCount).mapNotNull { data.getItemAt(it).text }.joinToString("\n")

    private fun capture(changed: Boolean = false) {
        previewExpiry?.cancel()
        pastePreview = ""
        previewImage = ""
        if (!recording) return
        if (active && !policy.history) {
            // Remember only the event time, so reopening a regular field cannot import this clip.
            if (changed) {
                val time = runCatching { clipboard.primaryClipDescription?.timestamp }.getOrNull() ?: return
                stamps.edit().putLong("private",time).apply()
                copiedImage = ""
            }
            return
        }
        if (changed && stamps.getLong("private",Long.MIN_VALUE) == 0L)
            stamps.edit().remove("private").apply()
        val data = safeClip() ?: return
        val timestamp = data.description.timestamp
        val text = clipText(data)
        // Classify before scheduling any history write, including for clips with attachments.
        if (text.length > 4096) {
            lifecycleScope.launch {
                val sensitive = withContext(Dispatchers.Default) { clipboardCode(text) != null }
                if (!sensitive && recording && safeClip()?.description?.timestamp == timestamp)
                    captureContent(data,text,timestamp)
            }
            return
        }
        val code = clipboardCode(text)
        if (code != null) {
            recordedAt = timestamp
            copiedImage = ""
            if (code.isNotEmpty()) offerClip(timestamp,"Вставить код","",code = true)
            return
        }
        captureContent(data,text,timestamp)
    }

    private fun captureContent(data: ClipData,text: String,timestamp: Long) {
        val enabled = prefs?.get(clipImages) == true
        val images = if (enabled) (0 until data.itemCount).mapNotNull {
            data.getItemAt(it).uri?.takeIf { uri -> uri.scheme == "content" && uri.authority != "$packageName.clips" }
        }.distinct() else emptyList()
        val fresh = timestamp != recordedAt || timestamp == 0L
        if (fresh) {
            recordedAt = timestamp
            copiedImage = ""
            importedImages.clear()
        }
        // Grants can expire as soon as the clipboard changes. Start copying
        // before saving a caption and track the two independently.
        val advertised = data.description.hasMimeType("image/*")
        if (timestamp == 0L || stamps.getLong("imageSaved",0L) != timestamp) for (uri in images) {
            val key = timestamp to uri
            if (uri in importedImages || !pendingImages.add(key)) continue
            lifecycleScope.launch {
                try {
                    val saved = keepImage(uri,false,advertised) { recording && (!active || policy.history) } ?: return@launch
                    if (recordedAt == timestamp) {
                        importedImages.add(uri)
                        if (importedImages.size == images.size) stamps.edit().putLong("imageSaved",timestamp).apply()
                        if (copiedImage.isEmpty()) {
                            copiedImage = saved.image
                            if (text.isEmpty() && safeClip()?.description?.timestamp == timestamp)
                                offerClip(timestamp,"Фото",saved.image)
                        }
                    }
                } finally { pendingImages.remove(key) }
            }
        }
        if (fresh && text.isNotEmpty() && (timestamp == 0L || timestamp != stamps.getLong("saved",0L))) {
            lifecycleScope.launch {
                try {
                    val stored = withContext(Dispatchers.IO) { history.save(text) != 0L }
                    if (recordedAt == timestamp && stored) stamps.edit().putLong("saved",timestamp).apply()
                } catch (_: android.database.sqlite.SQLiteException) {
                    if (recordedAt == timestamp) recordedAt = 0L
                    if (active) android.widget.Toast.makeText(this@Keyboard,
                        "Не удалось сохранить текст в истории",android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        if (text.isNotBlank()) offerClip(timestamp,text.take(56).replace('\n',' '),"")
        else if (images.isNotEmpty() && copiedImage.isNotEmpty()) offerClip(timestamp,"Фото",copiedImage)
    }

    private fun offerShot() {
        val (clip,time) = pendingShot ?: return
        if (!active || !policy.history || !recording || prefs?.get(screenshotsSince) == null) return
        pendingShot = null
        if (time/1000 < recordedAt/1000 || !canReadScreenshots()) return
        offerClip(time,"Снимок экрана",clip.image,true)
    }

    private fun offerClip(timestamp: Long,label: String,image: String,shot: Boolean = false,code: Boolean = false) {
        if (!active || !policy.history || !recording || prefs?.enabled(10) != true) return
        if (System.currentTimeMillis() - timestamp !in 0L..119999L || (!shot && timestamp == dismissedTimestamp)) return
        showingShot = shot
        showingCode = code
        previewTimestamp = timestamp
        previewImage = image
        pastePreview = label
        previewExpiry?.cancel()
        previewExpiry = lifecycleScope.launch {
            delay((prefs?.get(clipPreviewSeconds) ?: 1)*1000L)
            dismissPaste()
        }
    }

    fun dismissPaste() {
        if (!showingShot) dismissedTimestamp = previewTimestamp
        showingShot = false
        pastePreview = ""
        previewImage = ""
        previewExpiry?.cancel()
    }

    fun paste() {
        val image = previewImage
        val shot = showingShot
        val code = showingCode
        dismissPaste()
        if (!policy.history || !recording) return
        if (shot) {
            if (image.isNotEmpty()) insertImage(image)
            return
        }
        val data = safeClip() ?: return
        if (data.description.timestamp != previewTimestamp) return
        if (image.isNotEmpty()) insertImage(image)
        else {
            val text = clipText(data)
            if (code) clipboardCode(text)?.takeIf { it.isNotEmpty() }?.let { send(it) }
            else if (text.isNotEmpty()) send(text)
        }
    }

    override fun onCreateInputView(): View {
        floatingBounds = null
        window?.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        window?.window?.decorView?.apply {
            setViewTreeLifecycleOwner(this@Keyboard)
            setViewTreeViewModelStoreOwner(this@Keyboard)
            setViewTreeSavedStateRegistryOwner(this@Keyboard)
        }
        return ComposeView(this).apply {
            setContent { prefs?.let { p -> NekiTheme(p) { Board(this@Keyboard,p) } } }
        }
    }

    private var floatingBounds: android.graphics.Rect? = null

    internal fun setFloatingBounds(bounds: androidx.compose.ui.geometry.Rect?) {
        val rect = bounds?.let { android.graphics.Rect(it.left.toInt(),it.top.toInt(),
            kotlin.math.ceil(it.right).toInt(),kotlin.math.ceil(it.bottom).toInt()) }
        if (rect == floatingBounds) return
        floatingBounds = rect
        window?.window?.decorView?.requestLayout()
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val rect = floatingBounds ?: return
        val decor = window?.window?.decorView ?: return
        // A floating IME should neither resize the editor nor consume touches outside its bounds.
        outInsets.contentTopInsets = decor.height
        outInsets.visibleTopInsets = decor.height
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(rect)
    }

    internal fun <T> boardSetting(key: Preferences.Key<T>,value: T) {
        lifecycleScope.launch { store.edit { it[key] = value } }
    }

    internal fun savePosition(keys: BoardMode,position: androidx.compose.ui.geometry.Offset) {
        lifecycleScope.launch {
            store.edit {
                it[keys.x] = (position.x*100+.5f).toInt()
                it[keys.y] = (position.y*100+.5f).toInt()
            }
        }
    }

    internal fun resizeFloating(keys: BoardMode,direction: Int) {
        lifecycleScope.launch {
            store.edit {
                it[keys.width] = ((it[keys.width] ?: keys.defaultWidth)+direction*5).coerceIn(keys.widthRange)
                it[keys.row] = ((it[keys.row] ?: keys.defaultRow)+direction*3).coerceIn(30,64)
            }
        }
    }

    private fun InputConnection.currentWord(): WordRange? {
        val around = slice(EditorBuffer.LIMIT,EditorBuffer.LIMIT) ?: return null
        if (buffer.cursor >= 0 && buffer.cursor != around.position) return null
        return wordAtCursor(around.left,around.right,around.position)
    }

    internal fun selectWord() {
        if (!allowsTypingAssistance) return
        val ic = currentInputConnection ?: return
        val word = ic.currentWord() ?: return
        resetEdits()
        ic.setSelection(word.start,word.end)
    }

    internal fun selectLine() {
        if (!allowsTypingAssistance) return
        val ic = currentInputConnection ?: return
        val around = ic.slice(LINE_WINDOW,LINE_WINDOW) ?: return
        if (buffer.cursor >= 0 && buffer.cursor != around.position) return
        val line = lineAtCursor(around.left,around.right,around.position) ?: return
        resetEdits()
        ic.setSelection(line.start,line.end)
    }

    internal fun navigate(code: Int,selecting: Boolean,byWord: Boolean = false) {
        val ic = currentInputConnection ?: return
        resetEdits()
        // For compound words use the same boundaries as the selection button.
        // Leave extending an existing selection and gaps to the editor.
        if (byWord && !selecting && policy.typing && buffer.cursor >= 0) {
            val word = ic.currentWord()
            if (word != null) {
                val target = if (code == KeyEvent.KEYCODE_DPAD_LEFT) word.start else word.end
                if (target != buffer.cursor && ic.setSelection(target,target)) return
            }
        }
        if (!selecting && !byWord) sendDownUpKeyEvents(code) else {
            val now = SystemClock.uptimeMillis()
            fun key(action: Int,key: Int,meta: Int) {
                ic.sendKeyEvent(KeyEvent(now,SystemClock.uptimeMillis(),action,key,0,meta,
                    android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD))
            }
            val shift = if (selecting) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
            val ctrl = if (byWord) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0
            if (selecting) key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SHIFT_LEFT,shift)
            if (byWord) key(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_CTRL_LEFT,shift or ctrl)
            key(KeyEvent.ACTION_DOWN,code,shift or ctrl)
            key(KeyEvent.ACTION_UP,code,shift or ctrl)
            if (byWord) key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_CTRL_LEFT,shift)
            if (selecting) key(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SHIFT_LEFT,0)
        }
    }

    internal fun editorAction(id: Int) {
        resetEdits()
        if (currentInputConnection?.performContextMenuAction(id) != true) {
            android.widget.Toast.makeText(this,"Действие недоступно в этом поле",android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    override fun onEvaluateFullscreenMode() = false

    // The drawing layer observes this state without rebuilding the key layout.
    private val paused = mutableStateOf(false)
    internal val backgroundPaused: State<Boolean> get() = paused
    private val backgroundTimeout = DeferredWork(handler) { paused.value = true }

    private fun resetBackgroundTimer() {
        paused.value = false
        if (active && prefs?.pauseIdleBackground == true) backgroundTimeout.schedule(REFRESH_IDLE_MS)
        else backgroundTimeout.cancel()
    }

    // Keep one deadline through a burst. Do not query display modes on
    // every pointer sample or leave an elevated rate on an idle IME window.
    private val refreshTimeout = DeferredWork(handler) { setRefreshRate(0f) }
    private var displayReady = false
    private var fastRate = 0f

    private fun setRefreshRate(rate: Float) {
        val target = window?.window ?: return
        val attrs = target.attributes
        if (attrs.preferredRefreshRate != rate) {
            attrs.preferredRefreshRate = rate
            target.attributes = attrs
        }
    }

    @Suppress("DEPRECATION")
    private fun requestRefreshRate() {
        refreshTimeout.cancel()
        val display = if (active && profile == Profile.FAST) window?.window?.decorView?.display else null
        displayReady = display != null
        fastRate = 0f
        if (display != null) {
            val current = display.mode
            for (mode in display.supportedModes) {
                if (mode.physicalWidth == current.physicalWidth && mode.physicalHeight == current.physicalHeight &&
                    mode.refreshRate > 60.5f) fastRate = maxOf(fastRate,mode.refreshRate)
            }
        }
        setRefreshRate(fastRate)
        if (fastRate > 0f) refreshTimeout.schedule(REFRESH_IDLE_MS)
    }

    internal fun onBoardMotion(event: android.view.MotionEvent) {
        if (!active) return
        if (profile == Profile.SAVER) {
            // Board only installs the motion observer for a visible animated background.
            paused.value = false
            backgroundTimeout.schedule(REFRESH_IDLE_MS)
            return
        }
        if (profile != Profile.FAST) return
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            // The input window can be unattached at onStartInputView.
            if (!displayReady) return requestRefreshRate()
            if (fastRate > 0f) setRefreshRate(fastRate)
        }
        if (fastRate > 0f) refreshTimeout.schedule(REFRESH_IDLE_MS)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info,restarting)
        // A restart can arrive without onFinishInputView. Never display the
        // previous field's suggestions while waiting for a fresh lookup.
        hints = Hints()
        hintVersion = -1L
        rejected.clear()
        selections.discardPending()
        lifecycle.currentState = Lifecycle.State.RESUMED
        contextRead?.cancel()
        pad = Pad.forInput(info.inputType)
        policy = FieldPolicy.resolve(info.inputType,info.imeOptions)
        actionLabel = if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) "↵"
            else when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_SEARCH -> "⌕"
                EditorInfo.IME_ACTION_SEND -> "➤"
                EditorInfo.IME_ACTION_NEXT -> "⇥"
                EditorInfo.IME_ACTION_DONE -> "✓"
                else -> "↵"
            }
        cadence.reset()
        active = true
        resetBackgroundTimer()
        if (modelJob == null) prefs?.let { select(it,layout.language) }
        requestRefreshRate()
        val collapsed = info.initialSelStart == info.initialSelEnd
        val initial = when {
            !collapsed || !policy.typing -> null
            info.initialSelStart == 0 -> ""
            Build.VERSION.SDK_INT >= 30 -> info.getInitialTextBeforeCursor(EditorBuffer.LIMIT,0)?.toString()
            else -> null
        }
        buffer.reset(if (collapsed) info.initialSelStart else -1, initial)
        resetEdits()
        session++
        updateHints()
        syncContext(0)
        capture()
        shots.update(prefs?.get(screenshotsSince).takeIf { recording })
        offerShot()
        if ((prefs?.get(clipExpiry) ?: 0) > 0) lifecycleScope.launch { expireClips() }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        selections.discardPending()
        lifecycle.currentState = Lifecycle.State.CREATED
        active = false
        backgroundTimeout.cancel()
        requestRefreshRate()
        offers = emptyList()
        policy = FieldPolicy.RAW
        pastePreview = ""
        previewImage = ""
        previewExpiry?.cancel()
        resetEdits()
        readContext.cancel()
        startLookup.cancel()
        contextRead?.cancel()
        lookup?.cancel()
        buffer.reset(-1,null)
        hints = Hints()
        capitalize = false
        rejected.clear()
        super.onFinishInputView(finishingInput)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            indexes.trimToSize(1)
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            indexes.evictAll()
            // Release cache references only. Visible keyboards may still be drawing these assets.
            Pictures.releaseCache()
            FontLibrary.releaseCache()
            // Never interrupt an active composition or gesture. When the
            // keyboard is hidden, reload the current model on the next field.
            if (!active) {
                modelJob?.cancel()
                modelJob = null
                learnedJob?.cancel()
                dictionary = LocalDictionary(emptyList())
                correctionVersion = -1L
            }
        }
    }

    override fun onDestroy() {
        shots.stop()
        clipboard.removePrimaryClipChangedListener(listener)
        lifecycle.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onUpdateSelection(a: Int,b: Int,c: Int,d: Int,e: Int,f: Int) {
        super.onUpdateSelection(a,b,c,d,e,f)
        selections.report(c,d)
    }

    private fun selectionChanged(c: Int,d: Int) {
        if (!active || !policy.typing || buffer.acknowledge(c,d)) return
        resetEdits()
        cadence.reset()
        buffer.reset(if (c == d) c else -1, if (c == 0 && d == 0) "" else null)
        updateHints()
        if (c == d) syncContext(0) else {
            readContext.cancel()
            contextRead?.cancel()
        }
    }

    // Remote editor reads can block for seconds. Reconcile after a burst of
    // typing, and discard a reply if the field or cursor changed meanwhile.
    private fun syncContext(wait: Long = profile.syncWait) {
        if (active && policy.typing) readContext.schedule(wait)
        else readContext.cancel()
    }

    private fun reconcile() {
        contextRead?.cancel()
        if (!active || !policy.typing) return
        val ic = currentInputConnection ?: return
        val version = buffer.version
        val readTail = policy.suggestions && buffer.cursor >= 0 && prefs?.enabled(12) == true
        contextRead = lifecycleScope.launch {
            val (text,after) = withContext(Dispatchers.IO) {
                if (readTail && Build.VERSION.SDK_INT >= 31) {
                    ic.getSurroundingText(EditorBuffer.LIMIT,65,0)?.let { around ->
                        val at = around.selectionStart
                        if (at != around.selectionEnd || at !in 0..around.text.length) return@withContext null
                        return@withContext around.text.subSequence(0,at).toString() to
                            around.text.subSequence(at,around.text.length).toString()
                    }
                }
                val before = ic.getTextBeforeCursor(EditorBuffer.LIMIT,0)?.toString() ?: return@withContext null
                before to if (readTail) ic.getTextAfterCursor(65,0)?.toString().orEmpty() else ""
            } ?: return@launch
            if (version != buffer.version || !active || !policy.typing || currentInputConnection !== ic) return@launch
            if (text != buffer.before || wordTail(text,after) != buffer.tail) {
                autoSpacePending = false
                buffer.reset(buffer.cursor,text,after)
                if (lastGlide?.matches(text,buffer.cursor) != true) lastGlide = null
                if (pending?.matches(text) != true) pending = null
                updateHints()
            }
        }
    }

    private fun updateHints(wait: Long = profile.hintWait) {
        lookup?.cancel()
        lookup = null
        correctionVersion = -1L
        val text = buffer.before.takeIf { active && policy.typing }
        val config = prefs
        capitalize = autoCapital(text,config?.enabled(8) == true)
        offers = if (policy.suggestions && buffer.tail.isEmpty() && !text.isNullOrEmpty()) macros.offers(text) else emptyList()
        if (policy.suggestions && buffer.tail.isNotEmpty() && config?.enabled(12) == true) {
            hints = Hints()
            startLookup.schedule(wait)
            return
        }
        if (offers.isNotEmpty() || !policy.suggestions || text.isNullOrEmpty() ||
            (config?.enabled(12) != true && !mathCandidate(text))) {
            startLookup.cancel()
            if (hints.words.isNotEmpty() || hints.nextWord) hints = Hints()
            return
        }
        // The dictionary ignores prefixes over 64 letters. Avoid dispatching work
        // for each additional character of an identifier or pasted token.
        if (tooLongForHints(text)) {
            startLookup.cancel()
            if (hints.words.isNotEmpty() || hints.nextWord) hints = Hints()
            return
        }
        startLookup.schedule(wait)
    }

    private fun mathCandidate(text: String) = prefs?.get(calculate) != false &&
        mathEnding(text)

    private fun lookupWords() {
        if (!active || !policy.suggestions) return
        val before = buffer.before ?: return
        val inside = buffer.tail.isNotEmpty()
        val text = if (inside) before + buffer.tail else before
        val version = buffer.version
        cadence.lookupStarted(SystemClock.uptimeMillis())
        val words = inputWords
        val predict = prefs?.enabled(13) == true
        val autoCorrect = !skipCorrection && version != glideVersion && prefs?.enabled(6) == true
        val level = prefs?.get(correctionLevel) ?: 1
        lookup = lifecycleScope.launch {
            val math = !inside && mathCandidate(text)
            val dictionaryEnabled = prefs?.enabled(12) == true
            val phrasesEnabled = dictionaryEnabled && layout.language == Language.RU && !skipCorrection
            val (answer,result) = withContext(Dispatchers.Default) {
                val calculation = if (math) calculation(text) else null
                val answer = calculation ?: if (phrasesEnabled) phraseSuggestion(text)?.let {
                    InlineOffer(it.original,it.replacement,tail = it.separator,punctuation = it)
                } else null
                answer to if (dictionaryEnabled && (answer == null || answer.tail.isNotEmpty())) words.suggest(text,predict,autoCorrect,level) else Hints()
            }
            if (version == buffer.version && active && policy.suggestions) {
                hintVersion = version
                if (!inside && dictionaryEnabled && autoCorrect && (answer == null || answer.tail.isNotEmpty())) correctionVersion = version
                if (answer != null) offers = listOf(answer)
                val fix = result.correction
                val phrase = answer?.punctuation
                val visible = if (phrase != null && phrase.replacement in result.words)
                    result.copy(words = result.words - phrase.replacement) else result
                hints = if (fix != null && (phrase != null ||
                    declined(text.takeLastWhile(Char::isLetter),fix))) visible.copy(correction = null) else visible
            }
            lookup = null
        }
    }

    private fun edited(removed: Int, inserted: String) {
        if (!policy.typing || !active) return
        buffer.edit(removed,inserted)
        if (removed == 0 && inserted.length == 1 && inserted[0].isLetter()) {
            cadence.record(SystemClock.uptimeMillis())
        } else cadence.reset()
        updateHints(cadence.hintDelay(profile.hintWait,profile.burstInterval))
        syncContext()
    }

    internal fun dismissDeletion() {
        deletion = null
        expireDeletion.cancel()
    }

    internal fun restoreWords() {
        val edit = deletion ?: return
        dismissDeletion()
        if (!allowHistory) return
        val around = currentInputConnection?.slice(ERASE_ANCHOR,ERASE_ANCHOR) ?: return
        if (edit.matches(around.left,around.right,around.position)) send(edit.removed)
    }

    fun resetEdits() {
        if (deletion != null) dismissDeletion()
        livePreview?.close()
        livePreview = null
        autoSpacePending = false
        typedWord = ""
        previousTyped = null
        lastSpace = -1000L
        pending = null
        pendingMacro = null
        lastGlide = null
        skipCorrection = false
    }

    fun moveCursor(steps: Int) {
        resetEdits()
        val direction = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(kotlin.math.abs(steps)) { sendDownUpKeyEvents(direction) }
        if (policy.typing) {
            buffer.reset(-1,null)
            updateHints()
            syncContext(50)
        }
    }

    private data class EditorSlice(val left: String, val right: String, val position: Int)

    // Read the actual surrounding text before replacements. An application can
    // change the selection or apply an input filter after the last IME update.
    private fun InputConnection.slice(left: Int, right: Int): EditorSlice? {
        if (Build.VERSION.SDK_INT >= 31) {
            getSurroundingText(left,right,0)?.let { around ->
                val start = around.selectionStart
                if (start != around.selectionEnd || start !in 0..around.text.length) return null
                val position = if (around.offset >= 0) around.offset + start else buffer.cursor
                val text = around.text
                return EditorSlice(text.subSequence(maxOf(0,start-left),start).toString(),
                    text.subSequence(start,minOf(text.length,start+right)).toString(),position)
            }
            // Some custom editors implement only the older cursor APIs on Android 12+.
            if (buffer.cursor < 0) return null
        }
        if (!getSelectedText(0).isNullOrEmpty()) return null
        val prefix = if (left == 0) "" else getTextBeforeCursor(left,0)?.takeLast(left)?.toString() ?: return null
        val suffix = if (right == 0) "" else getTextAfterCursor(right,0)?.take(right)?.toString() ?: return null
        return EditorSlice(prefix,suffix,buffer.cursor)
    }

    private fun replaceSuffix(expected: String, value: String, command: Boolean = false): Boolean {
        if (!policy.typing || !active) return false
        val ic = currentInputConnection ?: return false
        val read = if (command) expected.length + 1 else expected.length
        val (left,right,position) = ic.slice(read,1) ?: return false
        if (buffer.cursor >= 0 && position >= 0 && position != buffer.cursor) return false
        if (command) {
            if (!matchesCommand(left,right.firstOrNull(),position,expected)) return false
        } else if (left != expected || right.firstOrNull()?.isLetterOrDigit() == true) return false
        return writeReplacement(ic,expected.length,0,value)
    }

    private fun writeReplacement(ic: InputConnection,left: Int,right: Int,value: String): Boolean {
        return selections.writing {
            ic.beginBatchEdit()
            val success = try {
                (left + right == 0 || ic.deleteSurroundingText(left,right)) && commitChunks(ic,value) == value.length
            } finally { ic.endBatchEdit() }
            if (success) edited(left,value) else syncContext(0)
            success
        }
    }

    var previewWord by mutableStateOf("")
        private set
    private var livePreview: GlidePreview? = null

    internal fun beginGlidePreview(capital: Boolean, caps: Boolean): GlidePreview? {
        if (!active || !policy.suggestions || prefs?.get(liveGlide) == false) return null
        livePreview?.close()
        val words = inputWords
        val keys = layout
        val context = buffer.before.orEmpty()
        val automatic = prefs?.enabled(8) == true
        return GlidePreview(lifecycleScope,decode = { trace ->
            val guess = if (words.ready) words.glide(trace,!keys.language.latin,context).firstOrNull()
                else Glide.traceLetters(trace,keys)
            guess?.let { glideCase(it,capital,caps,automatic) }
        },display = { previewWord = it }).also { livePreview = it }
    }

    // Search is an independent editor. Its only context is the local query.
    // No InputConnection, preview, learning or undo state is touched here.
    internal fun glideQuery(trace: List<Knot>, query: String, capital: Boolean, caps: Boolean): String? {
        if (!active) return null
        val decoded = if (dictionary.ready) inputWords.glide(trace,!layout.language.latin,query).firstOrNull() else null
        // Queries also contain names and abbreviations absent from the dictionary.
        val guess = decoded ?: Glide.traceLetters(trace,layout)
        return guess?.let { glideCase(it,capital,caps,false) }
    }

    // The local editor reads the same dictionary and preferences but has no
    // application edit, history or calculator side effects.
    private fun localJoin(prefix: String,part: String): Boolean {
        if (layout.language != Language.RU || prefs?.enabled(6) != true || prefs?.get(correctionLevel) == 0) return false
        val base = RussianParticles.separated(prefix,part) ?: return false
        return !declined("$base $part","$base-$part")
    }

    internal fun typeOriginal(draft: TranslationDraft,value: String): TranslationDraft {
        if (!allowHistory) return draft
        return draft.type(value,SystemClock.uptimeMillis(),prefs?.enabled(9) == true,::spacingEnabled) { before ->
            if (prefs?.enabled(6) != true) return@type null
            val word = before.takeLastWhile(Char::isLetter)
            if (!canCorrect(before,word)) return@type null
            val prefix = before.dropLast(word.length)
            if (localJoin(prefix,word)) return@type prefix.dropLast(1)+"-"+word
            inputWords.automaticCorrection(word,prefs?.get(correctionLevel) ?: 1,before)
                ?.takeUnless { declined(word,it) }?.let { prefix+it }
        }
    }

    internal fun swipeOriginal(draft: TranslationDraft,trace: List<Knot>,capital: Boolean,caps: Boolean): TranslationDraft? {
        if (!allowHistory) return null
        val decoded = glideQuery(trace,draft.before,capital,caps) ?: return null
        val word = glideCase(decoded,capital,caps,prefs?.enabled(8) == true)
        return draft.swipe(word,prefs?.get(glideSpace) != false,::spacingEnabled,::localJoin)
    }

    fun glide(trace: List<Knot>, capital: Boolean, caps: Boolean): Boolean {
        if (!allowsTypingAssistance) return false
        val words = if (!dictionary.ready) {
            listOfNotNull(Glide.traceLetters(trace,layout))
        } else if (policy.suggestions) {
            inputWords.glide(trace,!layout.language.latin,buffer.before.orEmpty())
        } else listOfNotNull(dictionary.publicGlide(trace,!layout.language.latin))
        val choices = words.map { glideCase(it,capital,caps,prefs?.enabled(8) == true) }
        val word = choices.firstOrNull() ?: return false
        val last = buffer.before?.lastOrNull()
        val space = last != null && (last.isLetterOrDigit() || last in "»)" ||
            (last in punctuationMarks && spacingEnabled(last)))
        val anchor = buffer.before.orEmpty().takeLast(12)
        val trailing = prefs?.get(glideSpace) != false
        val priorAutoSpace = autoSpacePending && last == ' '
        val separator = if (trailing) " " else ""
        if (joinParticle(buffer.before.orEmpty(),word,separator,swipe = true)) {
            autoSpacePending = trailing
            glideVersion = buffer.version
            return true
        }
        val inserted = (if (space) " $word" else word) + separator
        if (!send(inserted)) return false
        // A swipe is already a whole word. Space and punctuation must not
        // run a second, independent spelling correction on that choice.
        glideVersion = buffer.version
        autoSpacePending = trailing
        lastGlide = GlideEdit(inserted,anchor,buffer.cursor,priorAutoSpace)
        if (prefs?.enabled(12) == true && choices.size > 1) {
            startLookup.cancel()
            hintVersion = buffer.version
            hints = Hints(choices)
            // Give the user time to pick a different swipe match before predicting.
            if (trailing && prefs?.enabled(13) == true) startLookup.schedule(1800L)
        }
        return true
    }

    fun replace(word: String) {
        if (!active || !policy.suggestions || word !in hints.words) return
        val before = buffer.before ?: return
        val swipe = lastGlide?.takeIf {
            !hints.nextWord && hintVersion == glideVersion && buffer.version == glideVersion &&
                it.matches(before,buffer.cursor)
        }
        val prefix = swipe?.replacementSuffix ?: buffer.prefixForHint(word,hintVersion,hints.nextWord) { text ->
            // A typo can still have the same correction after another letter arrives.
            word in inputWords.suggest(text,prefs?.enabled(13) == true,
                prefs?.enabled(6) == true,prefs?.get(correctionLevel) ?: 1).words
        } ?: return
        val tail = buffer.tail
        val ic = currentInputConnection ?: return
        val around = ic.slice(prefix.length+1,tail.length+1) ?: return
        if (buffer.cursor >= 0 && buffer.cursor != around.position || !around.left.endsWith(prefix)) return
        if (tail.isNotEmpty()) {
            // Check both halves again. The host may have edited the word since lookup.
            if (hintVersion != buffer.version || wordTail(around.left,around.right) != tail ||
                around.left.takeLastWhile(Char::isLetter) != prefix) {
                syncContext(0)
                return
            }
        } else if (around.right.firstOrNull()?.isLetterOrDigit() == true) {
            syncContext(0)
            return
        }
        val replacement = if (swipe != null) {
            if (prefix.endsWith(' ')) "$word " else word
        } else if (tail.isEmpty() && around.right.isEmpty()) "$word " else word
        val left = previousTyped
        val chosen = prefix == typedWord || swipe != null
        resetEdits()
        if (writeReplacement(ic,prefix.length,tail.length,replacement)) {
            autoSpacePending = replacement.endsWith(' ')
            if (swipe == null && (prefix.isNotEmpty() || tail.isNotEmpty()) && prefix + tail != word) {
                pending = Correction(prefix + tail,word,before.dropLast(prefix.length).takeLast(32),
                    separator = replacement.removePrefix(word))
            }
            lastGlide = swipe?.alternative(prefix,replacement)
            if (lastGlide != null) glideVersion = buffer.version
            val original = swipe?.replacementSuffix?.trimEnd()
            if (chosen && autoSpacePending) {
                val typed = if (swipe == null && dictionary.typedEdit(prefix,word)) prefix else null
                rememberCompletion(left,word,original,typed)
            } else if (original != null) saveLearning { state,lang ->
                state[learnedSwipeChoices] = learnChoice(state[learnedSwipeChoices].orEmpty(),lang,original,word)
            }
        }
    }

    private fun eraseLastGlide(swipe: GlideEdit): Boolean {
        if (!active || !policy.typing || prefs?.get(eraseGlide) == false ||
            !swipe.matches(buffer.before.orEmpty(),buffer.cursor)) return false
        val ic = currentInputConnection ?: return false
        val length = swipe.suffix.length
        if (Build.VERSION.SDK_INT >= 31) {
            val around = ic.getSurroundingText(length,0,0) ?: return false
            if (around.selectionStart != around.selectionEnd) return false
            val cursor = if (around.offset < 0) -1 else around.offset + around.selectionStart
            if (!swipe.matches(around.text.take(around.selectionStart).toString(),cursor)) return false
        } else if (!ic.getSelectedText(0).isNullOrEmpty() ||
            ic.getTextBeforeCursor(length,0)?.toString() != swipe.suffix) return false
        if (!ic.deleteSurroundingText(swipe.inserted.length,0)) return false
        edited(swipe.inserted.length,"")
        autoSpacePending = swipe.priorAutoSpace
        return true
    }

    private fun undoMacro(edit: MacroUndo): Boolean {
        if (!active || !policy.suggestions) return false
        val ic = currentInputConnection ?: return false
        val (left,right,position) = ic.slice(edit.beforeLength,edit.afterLength) ?: return false
        if (!edit.matches(left,right,position)) return false
        ic.beginBatchEdit()
        try {
            if (!ic.deleteSurroundingText(edit.caret,edit.afterLength)) return false
            // Once the replacement has been removed, never issue a second Backspace,
            // even if an editor filter refuses to restore the typed command.
            if (ic.commitText(edit.command,1)) {
                edited(edit.caret,edit.command)
                skipCorrection = true
            } else syncContext(0)
            return true
        } finally { ic.endBatchEdit() }
    }

    fun backspace(): Unit = selections.writing {
        val macro = pendingMacro
        val swipe = lastGlide
        val undo = pending
        resetEdits()
        val before = buffer.before
        if (macro != null && undoMacro(macro)) return@writing
        if (swipe != null && eraseLastGlide(swipe)) return@writing
        if (undo != null && undo.matches(before.orEmpty()) &&
            replaceSuffix(undo.committed,undo.original)) {
            // Only confirmed manual input can contribute to long-term learning.
            if (undo.original.all(Char::isLetter) || undo.original.replace(' ','-') == undo.replacement) {
                rejected[undo.original.lowercase()] = undo.replacement.lowercase()
                if (rejected.size > 32) rejected.remove(rejected.keys.first())
                if (undo.manuallyTyped) saveLearning { state,lang ->
                    state[learnedRejections] = learnRejection(state[learnedRejections].orEmpty(),lang,
                        undo.original,undo.replacement)
                }
            }
            skipCorrection = true
            return@writing
        }
        // Key events may be delivered after the following commitText. Keep both edits
        // on the InputConnection edit queue when the previous unit is a plain letter.
        if (policy.typing && buffer.simpleBackspace() &&
            currentInputConnection?.deleteSurroundingText(1,0) == true) {
            edited(1,"")
            return@writing
        }
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        if (policy.typing) {
            if (!before.isNullOrEmpty()) {
                edited(Character.charCount(before.codePointBefore(before.length)), "")
            } else {
                buffer.reset(-1, null)
                updateHints()
                syncContext(50)
            }
        }
    }

    private fun spacingEnabled(mark: Char): Boolean {
        val index = punctuationMarks.indexOf(mark)
        return index >= 0 && prefs?.enabled(14 + index) == true
    }

    private fun declined(original: String, replacement: String) =
        (rejected.isNotEmpty() && rejected[original.lowercase()]?.equals(replacement,true) == true) ||
            (learning && allowHistory && rejectedTwice(learningState[learnedRejections].orEmpty(),
                layout.language,original,replacement))

    // Replace the complete pair only after checking it against the live editor.
    // A single Backspace restores the user's spelling, including the space.
    private fun joinParticle(prefix: String, part: String, separator: String, swipe: Boolean): Boolean {
        if (layout.language != Language.RU || !policy.suggestions || skipCorrection ||
            prefs?.enabled(6) != true || prefs?.get(correctionLevel) == 0) return false
        val base = RussianParticles.separated(prefix,part) ?: return false
        val original = "$base $part"
        val joined = "$base-$part"
        if (declined(original,joined)) return false
        val expected = if (swipe) "$base " else original
        val manual = !swipe && learning && allowHistory && typedWord == part && previousTyped?.last == base
        if (!replaceSuffix(expected,joined + separator)) return false
        resetEdits()
        pending = Correction(original,joined,prefix.dropLast(base.length+1).takeLast(32),separator,manual)
        return true
    }

    private fun correctAtBoundary(before: String, current: String, separator: String): Boolean {
        if (!policy.suggestions || skipCorrection || glideVersion == buffer.version || prefs?.enabled(6) != true || !canCorrect(before,current)) return false
        if (current.length in 2..6 && before.getOrNull(before.length-current.length-1) == ' ' &&
            joinParticle(before.dropLast(current.length),current,separator,swipe = false)) return true
        // Reuse the background result, including a negative result. Any edit, change
        // of dictionary, learning state or preferences invalidates it via updateHints.
        val fixed = (if (correctionVersion == buffer.version) hints.correction
            else inputWords.automaticCorrection(current,prefs?.get(correctionLevel) ?: 1,before)) ?: return false
        if (declined(current,fixed) || !replaceSuffix(current,fixed + separator)) return false
        val manual = learning && allowHistory && current == typedWord
        resetEdits()
        pending = Correction(current,fixed,before.dropLast(current.length).takeLast(32),separator,manual)
        return true
    }

    fun typePunctuation(mark: Char) {
        val before = buffer.before
        if (!active || !policy.typing || before == null) {
            send(mark.toString())
            return
        }
        // Only remove a space that this IME just inserted, never a manual one.
        val join = autoSpacePending && before.endsWith(' ')
        if (mark in closingMarks && !join) {
            send(mark.toString())
            return
        }
        val stem = if (join) before.dropLast(1) else before
        val value = if (mark in closingMarks) "$mark " else punctuationText(stem,mark,spacingEnabled(mark))
        if (join && replaceSuffix(" ",value)) {
            resetEdits()
        } else if (join || !correctAtBoundary(before,before.takeLastWhile(Char::isLetter),value)) {
            if (!send(value)) return
        }
        autoSpacePending = value.endsWith(' ')
    }

    internal fun applyKeyboardTheme(look: Preferences) {
        lifecycleScope.launch {
            try {
                store.edit { ThemeFiles.apply(it,look) }
            } catch (_: IOException) {
                android.widget.Toast.makeText(this@Keyboard,"Не удалось сохранить тему",android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    internal fun insertMacro(macro: Macro): Boolean {
        if (macro !in availableMacros) return false
        return expandMacro(macro,"")
    }

    internal fun accept(offer: InlineOffer): Boolean {
        if (!active || !policy.suggestions || offer !in offers) return false
        offer.macro?.let { return expandMacro(it,offer.suffix) }
        val phrase = offer.punctuation
        if (phrase != null) {
            if (hintVersion != buffer.version) return false
            val ic = currentInputConnection ?: return false
            val tail = buffer.tail
            val count = phrase.original.length - tail.length
            if (count < 0) return false
            val around = ic.slice(phrase.before.length + count,tail.length+1) ?: return false
            if (buffer.cursor >= 0 && around.position != buffer.cursor) return false
            val edit = phrase.atCaret(around.left,around.right,tail) ?: return false
            if (!writeReplacement(ic,count,tail.length,edit.committed)) return false
            resetEdits()
            pending = edit
            autoSpacePending = edit.separator == " "
            return true
        }
        if (!replaceSuffix(offer.suffix,offer.label + offer.tail)) return false
        resetEdits()
        return true
    }

    private fun expandMacro(macro: Macro,suffix: String): Boolean {
        val expanded = macro.expand { safeClip()?.let(::clipText) }
        if (expanded == null) {
            android.widget.Toast.makeText(this,"Нет доступного текста в буфере",android.widget.Toast.LENGTH_SHORT).show()
            return false
        }
        val position = buffer.cursor
        val before = buffer.before.orEmpty()
        val ic = currentInputConnection ?: return false
        if (expanded.cursor != null && position < suffix.length) return false
        if (expanded.cursor != null) ic.beginBatchEdit()
        try {
            if (suffix.isEmpty()) {
                if (!send(expanded.text)) return false
            } else if (!replaceSuffix(suffix,expanded.text,command = true)) return false
            resetEdits()
            var caret = expanded.text.length
            expanded.cursor?.let { offset ->
                val target = position - suffix.length + offset
                if (ic.setSelection(target,target)) {
                    caret = offset
                    val prefix = before.dropLast(suffix.length) + expanded.text.take(offset)
                    buffer.reset(target,prefix)
                    updateHints()
                    syncContext(0)
                }
            }
            if (suffix.isNotEmpty() && "{clipboard}" !in macro.body) {
                val anchor = before.dropLast(suffix.length).takeLast(16)
                pendingMacro = MacroUndo(suffix,anchor,expanded.text,caret,buffer.cursor)
            }
            return true
        } finally {
            if (expanded.cursor != null) ic.endBatchEdit()
        }
    }

    fun typeSpace() {
        val automatic = offers.firstOrNull { it.macro?.auto == true && it.macro.command.equals(it.suffix,true) }
        if (!skipCorrection && pendingMacro == null && automatic != null) {
            if (!accept(automatic)) send(" ")
            return
        }
        val before = buffer.before
        if (autoSpacePending && before?.endsWith(" ") == true) {
            autoSpacePending = false
            return
        }
        lastGlide = null
        if (before == null || !policy.typing) {
            send(" ")
            return
        }
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastSpace
        if (prefs?.enabled(9) == true && doubleSpace(before,elapsed) && replaceSuffix(" ",". ")) {
            resetEdits()
            return
        }
        if (!skipCorrection && policy.suggestions && prefs?.get(calculateOnSpace) != false &&
            prefs?.get(calculate) != false && offers.none { it.macro != null }) {
            val result = calculationOnSpace(before,offers.firstOrNull())
            if (result != null && replaceSuffix(result.original,result.committed)) {
                resetEdits()
                pending = result
                return
            }
        }
        val current = if ((learning && allowHistory) || (policy.suggestions && prefs?.enabled(6) == true)) before.takeLastWhile(Char::isLetter) else ""
        if (correctAtBoundary(before,current," ")) return
        val learn = learning && allowHistory && current.isNotEmpty() && current == typedWord && canCorrect(before,current)
        val left = previousTyped
        if (send(" ") && learn) rememberCompletion(left,current)
        lastSpace = now
    }

    private fun rememberCompletion(left: LearningContext?, word: String, swipeOriginal: String? = null,
                                   typedOriginal: String? = null) {
        if (!learning || !allowHistory || word.length !in 1..32 || !layout.language.accepts(word)) return
        previousTyped = left?.advance(word) ?: LearningContext(word)
        saveLearning { state,lang ->
            if (typedOriginal != null) {
                state[learnedTypedChoices] = learnChoice(state[learnedTypedChoices].orEmpty(),lang,typedOriginal,word)
            }
            if (swipeOriginal != null) {
                state[learnedSwipeChoices] = learnChoice(state[learnedSwipeChoices].orEmpty(),lang,swipeOriginal,word)
            }
            val key = lang.countsKey()
            state[key] = learnWord(state[key].orEmpty(),word)
            if (left != null) {
                state[learnedPairs] = learnPair(state[learnedPairs].orEmpty(),lang,left.last,word)
                if (left.previous != null) {
                    state[learnedPhrases] = learnPhrase(state[learnedPhrases].orEmpty(),lang,left,word)
                    if (left.third != null) {
                        state[learnedLongPhrases] = learnLongPhrase(state[learnedLongPhrases].orEmpty(),lang,left,word)
                        if (left.fourth != null) {
                            state[learnedFiveWords] = learnFiveWords(state[learnedFiveWords].orEmpty(),lang,left,word)
                        }
                    }
                }
            }
        }
    }

    private fun saveLearning(update: (MutablePreferences,Language) -> Unit) {
        if (!learning || !allowHistory) return
        val lang = layout.language
        lifecycleScope.launch {
            try {
                learningStore.edit { state ->
                    if (state[learningEnabled] == true) update(state,lang)
                }
            } catch (_: IOException) {
                // Typing is already committed. Retry learning on the next use.
            }
        }
    }

    fun typeLetter(value: String) {
        val before = buffer.before
        val suffix = typedWord
        val tracking = learning && allowHistory && before != null && buffer.cursor >= 0 &&
            (if (suffix.isEmpty()) before.isEmpty() && buffer.cursor == 0 ||
                before.lastOrNull()?.let { it.isWhitespace() || it in "«“(\"" } == true
            else before.endsWith(suffix)) && suffix.length < 32
        val left = previousTyped
        if (send(value) && tracking) {
            typedWord = suffix + value
            previousTyped = left
        }
    }

    fun send(value: String): Boolean {
        val ic = currentInputConnection ?: return false
        resetEdits()
        return selections.writing {
            val written = if (value.length <= 32000) commitChunks(ic,value) else {
                // Keep intermediate selections and hundreds of line wraps out of the editor's UI.
                ic.beginBatchEdit()
                try { commitChunks(ic,value) } finally { ic.endBatchEdit() }
            }
            if (written > 0) edited(0, if (written == value.length) value else value.substring(0,written))
            written == value.length
        }
    }

    private fun commitChunks(ic: InputConnection,value: String): Int =
        value.commitParts { ic.commitText(it,1) }

    fun eraseWord(words: Int) {
        if (words <= 0 || !active) return
        resetEdits()
        val ic = currentInputConnection ?: return
        if (!policy.typing) return backspace()
        val right = if (allowHistory) ERASE_ANCHOR else 0
        var around = ic.slice(EditorBuffer.LIMIT,right)
        if (around == null) {
            // A failed context read is not permission to delete a single character.
            if (!ic.getSelectedText(0).isNullOrEmpty()) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            return
        }
        var count = wordEraseLength(around.left,words)
        if (incompleteErase(around.left,around.position,count,EditorBuffer.LIMIT)) {
            val longer = ic.slice(4096,right) ?: return
            if (longer.position != around.position || !longer.left.endsWith(around.left) ||
                longer.right != around.right) return
            around = longer
            count = wordEraseLength(around.left,words)
            if (incompleteErase(around.left,around.position,count,4096)) return
        }
        if (count == 0) return
        val undo = if (allowHistory && around.position >= around.left.length)
            WordDeletion(around.left,around.right,around.position,count) else null
        selections.writing {
            if (ic.deleteSurroundingText(count,0)) {
                edited(count,"")
                if (undo != null) {
                    deletion = undo
                    expireDeletion.schedule(10_000L)
                }
            }
        }
    }

    private companion object {
        private const val REFRESH_IDLE_MS = 3000L
        private val indexes = android.util.LruCache<LetterLayout,WordIndex>(3)

        @Synchronized
        fun wordIndex(ctx: Context,layout: LetterLayout): WordIndex {
            indexes.get(layout)?.let { return it }
            val lang = layout.language
            val words = try {
                if (lang == Language.RU || lang == Language.EN) {
                    commonWords(lang,readCommon(ctx,lang))
                } else ctx.assets.open("lexicons/${lang.code}.txt").bufferedReader().use { it.readLines() }
            } catch (failure: IOException) {
                // Failed reads must not take down the IME or poison the shared cache.
                android.util.Log.w("Neki","Cannot open bundled ${lang.code} dictionary",failure)
                return WordIndex(emptyList(),layout)
            }
            val predictions = if (lang == Language.RU || lang == Language.EN) try {
                ctx.assets.open("predictions/${lang.code}.txt").bufferedReader().useLines { readPredictions(it) }
            } catch (failure: IOException) {
                android.util.Log.w("Neki","Cannot load predictions for ${lang.code}",failure)
                emptyMap()
            } else emptyMap()
            return WordIndex(words,layout,predictions).also { indexes.put(layout,it) }
        }

        // A single file contains two independent lists and their attribution.
        // Stop at the requested one instead of retaining the whole JSON tree.
        private fun readCommon(ctx: Context,lang: Language): String {
            JsonReader(ctx.assets.open("words.json").bufferedReader()).use { reader ->
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() == lang.code) return reader.nextString()
                    reader.skipValue()
                }
            }
            throw IOException("Missing built-in language ${lang.code}")
        }
    }
}
