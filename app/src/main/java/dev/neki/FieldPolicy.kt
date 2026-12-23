package dev.neki

import android.text.InputType
import android.view.inputmethod.EditorInfo

// An editor may opt out of learning or suggestions without being a password field.
internal enum class FieldPolicy(val typing: Boolean, val suggestions: Boolean, val history: Boolean) {
    TEXT(true,true,true),
    LOCAL(true,true,false),
    SILENT(true,false,false),
    RAW(false,false,false);

    companion object {
        fun resolve(type: Int, options: Int): FieldPolicy {
            if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return RAW
            when (type and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_URI -> return RAW
            }
            if (type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return SILENT
            if (options and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return LOCAL
            return TEXT
        }
    }
}
