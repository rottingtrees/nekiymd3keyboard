package dev.neki

import android.content.*
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.*
import androidx.room.Room
import androidx.savedstate.*

import android.os.SystemClock
import kotlinx.coroutines.*
import org.json.JSONObject

class Keyboard : InputMethodService(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    override val viewModelStore = ViewModelStore()
    private val controller = SavedStateRegistryController.create(this)
    override val savedStateRegistry get() = controller.savedStateRegistry
    private val db by lazy { Room.databaseBuilder(applicationContext, DatabaseFile::class.java, "history.db").build() }
    val history by lazy { db.history() }
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java)!! }
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { capture() }
    private var recording = false
    private var privateField = true
    private var dictionary = LocalDictionary(emptyList())
    private var prefs by mutableStateOf<androidx.datastore.preferences.core.Preferences?>(null)
    private var pending: Correction? = null
    private var lastSpace = -1000L
    private var active = false
    private var previewExpiry: Job? = null
    private var previewTimestamp = 0L
    private var dismissedTimestamp = 0L
    var pastePreview by mutableStateOf("")
        private set
    var capitalize by mutableStateOf(false)
        private set
    var suggestions by mutableStateOf(emptyList<String>())
        private set
    var session by mutableIntStateOf(0)
        private set
    var russian by mutableStateOf(true)
    var numeric = false
    var actionLabel = "↵"

    override fun onCreate() {
        super.onCreate()
        controller.performAttach()
        controller.performRestore(null)
        lifecycle.currentState = Lifecycle.State.CREATED
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val data = JSONObject(assets.open("words.json").bufferedReader().use { it.readText() })
                val priority = listOf("привет", "приветствую", "спасибо", "пожалуйста", "хорошо",
                    "клавиатура", "сегодня", "завтра", "hello", "thanks", "please", "keyboard")
                LocalDictionary((priority + data.getString("ru").split(' ') +
                    data.getString("en").split(' ')).distinct())
            }
            loaded.personal = dictionary.personal
            dictionary = loaded
            refresh()
        }
        lifecycleScope.launch {
            store.data.collect { config ->
                val changed = prefs?.enabled(10) != config.enabled(10) || recording != config.enabled(7)
                prefs = config
                dictionary.personal = config[personalWords].orEmpty()
                if (recording != config.enabled(7)) {
                    recording = config.enabled(7)
                    if (recording) clipboard.addPrimaryClipChangedListener(listener)
                    else clipboard.removePrimaryClipChangedListener(listener)
                }
                if (changed) capture()
                refresh()
            }
        }
    }

    private fun safeClip(): ClipData? {
        val data = runCatching { clipboard.primaryClip }.getOrNull() ?: return null
        return data.takeUnless { it.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true }
    }

    private fun clipText(data: ClipData) =
        (0 until data.itemCount).mapNotNull { data.getItemAt(it).text }.joinToString("\n")

    private fun capture() {
        previewExpiry?.cancel()
        pastePreview = ""
        if (!recording) return
        val data = safeClip() ?: return
        val text = clipText(data)
        if (text.isEmpty()) return
        lifecycleScope.launch { history.save(text) }
        if (!active || privateField || prefs?.enabled(10) != true) return
        val timestamp = data.description.timestamp
        val age = System.currentTimeMillis() - timestamp
        if (age !in 0L..119999L || timestamp == dismissedTimestamp) return
        previewTimestamp = timestamp
        pastePreview = text.take(56).replace('\n', ' ')
        previewExpiry = lifecycleScope.launch {
            delay(120000L - age)
            pastePreview = ""
        }
    }

    fun dismissPaste() {
        dismissedTimestamp = previewTimestamp
        pastePreview = ""
        previewExpiry?.cancel()
    }

    fun paste() {
        dismissPaste()
        if (privateField || !recording) return
        val data = safeClip() ?: return
        if (data.description.timestamp == previewTimestamp) send(clipText(data))
    }

    override fun onCreateInputView(): View {
        window?.window?.decorView?.apply {
            setViewTreeLifecycleOwner(this@Keyboard)
            setViewTreeViewModelStoreOwner(this@Keyboard)
            setViewTreeSavedStateRegistryOwner(this@Keyboard)
        }
        return ComposeView(this).apply {
            setContent { Neki { p -> key(session) { Board(this@Keyboard,p) } } }
        }
    }

    override fun onEvaluateFullscreenMode() = false

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info,restarting)
        lifecycle.currentState = Lifecycle.State.RESUMED
        val kind = info.inputType and InputType.TYPE_MASK_CLASS
        numeric = kind == InputType.TYPE_CLASS_NUMBER || kind == InputType.TYPE_CLASS_PHONE
        privateField = kind != InputType.TYPE_CLASS_TEXT ||
            (info.inputType and InputType.TYPE_MASK_VARIATION) in listOf(
                InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_URI) ||
            info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 ||
            info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        actionLabel = if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) "↵"
            else when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_SEARCH -> "⌕"
                EditorInfo.IME_ACTION_SEND -> "➤"
                EditorInfo.IME_ACTION_NEXT -> "⇥"
                EditorInfo.IME_ACTION_DONE -> "✓"
                else -> "↵"
            }
        active = true
        resetEdits()
        session++
        refresh()
        capture()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        lifecycle.currentState = Lifecycle.State.CREATED
        active = false
        pastePreview = ""
        previewExpiry?.cancel()
        resetEdits()
        suggestions = emptyList()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        clipboard.removePrimaryClipChangedListener(listener)
        lifecycle.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
        db.close()
        super.onDestroy()
    }

    override fun onUpdateSelection(a: Int,b: Int,c: Int,d: Int,e: Int,f: Int) {
        super.onUpdateSelection(a,b,c,d,e,f)
        refresh()
    }

    private fun contextBefore(): String? {
        if (!active || privateField) return null
        return currentInputConnection?.getTextBeforeCursor(96,0)?.toString()
    }

    private fun prefix(context: String) = context.takeLastWhile { it.isLetter() }

    private fun refresh() {
        val before = contextBefore()
        capitalize = before != null && sentenceStart(before)
        suggestions = if (before == null) emptyList() else dictionary.complete(prefix(before))
        if (before == null || pending?.matches(before) != true) pending = null
    }

    fun resetEdits() {
        lastSpace = -1000L
        pending = null
    }

    private fun replaceSuffix(count: Int, value: String): Boolean {
        val ic = currentInputConnection ?: return false
        ic.beginBatchEdit()
        return try {
            ic.deleteSurroundingText(count,0) && ic.commitText(value,1)
        } finally { ic.endBatchEdit() }
    }

    fun replace(word: String) {
        val before = contextBefore() ?: return
        val current = prefix(before)
        if (current.isEmpty() || word !in dictionary.complete(current)) return
        resetEdits()
        replaceSuffix(current.length, word + " ")
        refresh()
    }

    fun backspace() {
        val undo = pending
        resetEdits()
        if (undo != null && undo.matches(contextBefore().orEmpty()) &&
            currentInputConnection?.getSelectedText(0).isNullOrEmpty()) {
            replaceSuffix(undo.replacement.length + 1, undo.original)
            refresh()
        } else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    fun typeSpace() {
        val before = contextBefore()
        if (before == null || !currentInputConnection?.getSelectedText(0).isNullOrEmpty()) {
            send(" ")
            return
        }
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastSpace
        resetEdits()
        val current = prefix(before)
        val fixed = if (prefs?.enabled(6) == true) dictionary.correct(current) else null
        when {
            prefs?.enabled(9) == true && doubleSpace(before,elapsed) -> {
                replaceSuffix(1,". ")
                refresh()
                return
            }
            fixed != null -> {
                if (replaceSuffix(current.length,fixed + " ")) {
                    pending = Correction(current, fixed, before.dropLast(current.length).takeLast(32))
                }
                refresh()
            }
            else -> send(" ")
        }
        lastSpace = now
    }

    fun send(value: String) {
        val ic = currentInputConnection ?: return
        resetEdits()
        var start = 0
        while (start < value.length) {
            var end = minOf(value.length, start + 32000)
            if (end < value.length && value[end-1].isHighSurrogate()) end--
            if (!ic.commitText(value.substring(start,end),1)) break
            start = end
        }
        refresh()
    }

    fun eraseWord() {
        resetEdits()
        val ic = currentInputConnection ?: return
        if (privateField || !ic.getSelectedText(0).isNullOrEmpty()) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            return
        }
        val before = ic.getTextBeforeCursor(4096,0)?.toString().orEmpty()
        val kept = before.trimEnd().dropLastWhile { !it.isWhitespace() }
        ic.deleteSurroundingText(before.length - kept.length,0)
        refresh()
    }
}
