package com.android.inputmethod.latin;

public final class QrboardCursorMathTest {
    private static int checks;
    private static void eq(int actual, int expected) {
        checks++;
        if (actual != expected) throw new AssertionError(actual + " != " + expected);
    }
    private static void yes(boolean condition) {
        checks++;
        if (!condition) throw new AssertionError("Range mismatch");
    }
    public static void main(String[] args) {
        String text = "ABCDEFG";
        int anchor = 6, active = 6;
        for (int i = 5; i >= 0; i--) {
            active = QrboardCursorMath.step(text, active, false);
            eq(active, i);
            yes(QrboardCursorMath.matchesRange(anchor, active, i, 6));
            yes(QrboardCursorMath.matchesRange(anchor, active, 6, i));
        }
        eq(QrboardCursorMath.step(text, active, false), 0);
        for (int i = 1; i <= 7; i++) {
            active = QrboardCursorMath.step(text, active, true);
            eq(active, i);
            yes(QrboardCursorMath.matchesRange(anchor, active, Math.min(i,6), Math.max(i,6)));
        }
        eq(QrboardCursorMath.step(text, active, true), 7);
        yes(!QrboardCursorMath.matchesRange(6, 1, 0, 6));
        yes(!QrboardCursorMath.matchesRange(-1, -1, -1, -1));
        String unicode = "A\uD83D\uDE00\u0411";
        eq(QrboardCursorMath.step(unicode, 1, true), 3);
        eq(QrboardCursorMath.step(unicode, 3, false), 1);
        eq(QrboardCursorMath.stepAdjacent(3, "\uD83D\uDE00", false), 1);
        eq(QrboardCursorMath.stepAdjacent(1, "\uD83D\uDE00", true), 3);
        eq(QrboardCursorMath.stepAdjacent(0, "", false), 0);
        eq(QrboardCursorMath.stepAdjacent(5, null, true), 5);
        int caret = QrboardCursorMath.step(text, 4, false);
        String inserted = text.substring(0,caret) + "X" + text.substring(caret);
        yes(inserted.equals("ABCXDEFG"));
        System.out.println("PASS: " + checks + " cursor/range assertions");
    }
}
