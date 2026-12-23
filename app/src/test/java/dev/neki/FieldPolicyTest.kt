package dev.neki

import android.text.InputType.*
import android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
import org.junit.Assert.*
import org.junit.Test

class FieldPolicyTest {
    private val chat = TYPE_CLASS_TEXT or TYPE_TEXT_VARIATION_SHORT_MESSAGE or TYPE_TEXT_FLAG_MULTI_LINE

    @Test fun normalChatSupportsLearning() {
        assertEquals(FieldPolicy.TEXT,FieldPolicy.resolve(chat,0))
    }

    @Test fun noLearningStillAllowsTypingAndBuiltInSuggestions() {
        val mode = FieldPolicy.resolve(chat,IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertTrue(mode.typing && mode.suggestions)
        assertFalse(mode.history)
    }

    @Test fun noSuggestionsStillAllowsTyping() {
        for (flags in listOf(0,IME_FLAG_NO_PERSONALIZED_LEARNING)) {
            val mode = FieldPolicy.resolve(chat or TYPE_TEXT_FLAG_NO_SUGGESTIONS,flags)
            assertTrue(mode.typing)
            assertFalse(mode.suggestions || mode.history)
        }
    }

    @Test fun privateFlagsNeverEnableSpecialFields() {
        val types = listOf(TYPE_TEXT_VARIATION_PASSWORD,TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            TYPE_TEXT_VARIATION_WEB_PASSWORD,TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,TYPE_TEXT_VARIATION_URI).map { TYPE_CLASS_TEXT or it } +
            listOf(TYPE_CLASS_NUMBER,TYPE_CLASS_NUMBER or TYPE_NUMBER_VARIATION_PASSWORD,TYPE_CLASS_PHONE,TYPE_NULL)
        for (type in types) assertEquals(FieldPolicy.RAW,
            FieldPolicy.resolve(type or TYPE_TEXT_FLAG_NO_SUGGESTIONS,IME_FLAG_NO_PERSONALIZED_LEARNING))
    }

    @Test fun privateDictionaryUsesNoPersonalOrLearnedData() {
        val full = LocalDictionary(listOf("hello"))
        full.personal = setOf("привет")
        full.learned = setOf("пример")
        full.learnedNext = mapOf("hello" to listOf("private"))
        val local = full.builtIn
        assertTrue(local.personal.isEmpty() && local.learned.isEmpty() && local.learnedNext.isEmpty())
        assertTrue("hello" in local.complete("hel"))
    }
}
