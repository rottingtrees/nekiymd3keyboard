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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

interface Dictionary {
    fun complete(prefix: String): List<String>
    fun correct(word: String): String?
}

class LocalDictionary : Dictionary {
    private val words = ("привет спасибо пожалуйста сегодня завтра хорошо пока когда почему " +
        "как дела можно приветствую доброе утро день вечер отлично сейчас будет скоро " +
        "hello help happy have how home good morning night thanks thank tomorrow today please world welcome").split(" ")
    private val fixes = mapOf("превет" to "привет", "привте" to "привет", "спасбо" to "спасибо",
        "севодня" to "сегодня", "teh" to "the", "helo" to "hello", "thnaks" to "thanks")
    override fun correct(word: String) = fixes[word.lowercase()]?.let {
        if (word.first().isUpperCase()) it.replaceFirstChar { ch -> ch.uppercase() } else it
    }
    override fun complete(prefix: String) = if (prefix.isEmpty()) emptyList() else
        (listOfNotNull(correct(prefix)) + words.filter { it.startsWith(prefix, true) &&
            !it.equals(prefix,true) }).distinct().take(3)
}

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
    private val dictionary: Dictionary = LocalDictionary()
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
            store.data.map { it.enabled(7) }.distinctUntilChanged().collectLatest {
                recording = it
                if (it) {
                    clipboard.addPrimaryClipChangedListener(listener)
                    capture()
                } else clipboard.removePrimaryClipChangedListener(listener)
            }
        }
    }

    private fun capture() {
        if (!recording) return
        val data = runCatching { clipboard.primaryClip }.getOrNull() ?: return
        if (data.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) return
        val text = (0 until data.itemCount).mapNotNull { data.getItemAt(it).text }.joinToString("\n")
        if (text.isNotEmpty()) lifecycleScope.launch { history.save(text) }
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
            (info.inputType and InputType.TYPE_MASK_VARIATION) in listOf(128,144,224) ||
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
        session++
        refresh()
        capture()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        lifecycle.currentState = Lifecycle.State.CREATED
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

    private fun prefix() = if (privateField) "" else
        currentInputConnection?.getTextBeforeCursor(80,0)?.toString().orEmpty().takeLastWhile { it.isLetter() }

    private fun refresh() { suggestions = dictionary.complete(prefix()) }

    fun replace(word: String) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(prefix().length,0)
            ic.commitText(word + " ",1)
        } finally { ic.endBatchEdit() }
        refresh()
    }

    fun send(value: String, auto: Boolean = false) {
        val ic = currentInputConnection ?: return
        if (auto && value == " ") dictionary.correct(prefix())?.let { replace(it); return }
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
