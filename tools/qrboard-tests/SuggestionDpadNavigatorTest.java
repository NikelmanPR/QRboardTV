package com.android.inputmethod.latin.suggestions;

public final class SuggestionDpadNavigatorTest {
    private static int checks;
    private static void eq(int actual, int expected) {
        checks++;
        if (actual != expected) throw new AssertionError(actual + " != " + expected);
    }
    public static void main(String[] args) {
        boolean[] all = {true, true, true};
        eq(SuggestionDpadNavigator.findInitialPosition(all), 1);
        eq(SuggestionDpadNavigator.findNextPosition(1, false, false, all), 0);
        eq(SuggestionDpadNavigator.findNextPosition(1, true, false, all), 2);
        eq(SuggestionDpadNavigator.findNextPosition(1, false, true, all), 2);
        eq(SuggestionDpadNavigator.findNextPosition(1, true, true, all), 0);
        boolean[] sparse = {false, true, false, true, false};
        eq(SuggestionDpadNavigator.findInitialPosition(sparse), 1);
        eq(SuggestionDpadNavigator.findNextPosition(1, true, false, sparse), 3);
        eq(SuggestionDpadNavigator.findNextPosition(3, true, false, sparse), 3);
        eq(SuggestionDpadNavigator.findNextPosition(3, false, false, sparse), 1);
        eq(SuggestionDpadNavigator.findInitialPosition(new boolean[] {false, false}), -1);
        eq(SuggestionDpadNavigator.findNextPosition(-1, true, false, all), -1);
        System.out.println("PASS: " + checks + " suggestion D-pad assertions");
    }
}
