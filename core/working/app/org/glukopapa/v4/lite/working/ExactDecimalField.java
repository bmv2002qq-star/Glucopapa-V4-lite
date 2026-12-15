package org.glukopapa.v4.lite.working;

import android.text.InputType;
import android.widget.EditText;

/** Keep the complete input for the form parser; the keyboard is a presentation hint only. */
final class ExactDecimalField {
    private ExactDecimalField() {}

    static void configure(EditText field) {
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setRawInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    }
}
