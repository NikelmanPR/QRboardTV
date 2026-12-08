package com.android.inputmethod.latin;

/** UTF-16 offsets used by InputConnection; step by whole Unicode code points. */
final class QrboardCursorMath {
    private QrboardCursorMath() {}

    static boolean matchesRange(final int anchor, final int active,
            final int selectionStart, final int selectionEnd) {
        return anchor >= 0 && active >= 0
                && Math.min(anchor, active) == Math.min(selectionStart, selectionEnd)
                && Math.max(anchor, active) == Math.max(selectionStart, selectionEnd);
    }

    static int step(final CharSequence text, final int cursor, final boolean right) {
        if (cursor < 0 || cursor > text.length()) return cursor;
        if (right) {
            return cursor == text.length() ? cursor
                    : cursor + Character.charCount(Character.codePointAt(text, cursor));
        }
        return cursor == 0 ? cursor
                : cursor - Character.charCount(Character.codePointBefore(text, cursor));
    }

    static int stepAdjacent(final int cursor, final CharSequence text, final boolean right) {
        if (text == null || text.length() == 0) return cursor;
        final int delta = right ? Character.charCount(Character.codePointAt(text, 0))
                : -Character.charCount(Character.codePointBefore(text, text.length()));
        return Math.max(0, cursor + delta);
    }
}
