package com.govorun.lite.service

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Only EditorInfo is used. Diktovka 27 does not inspect accessibility nodes. */
internal object InputFieldFilter {
    fun isPasswordField(info: EditorInfo?): Boolean {
        info ?: return false
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val klass = info.inputType and InputType.TYPE_MASK_CLASS
        return when (klass) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }
}
