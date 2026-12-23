package com.android.inputmethod.latin.suggestions;

/** Pure position helpers for Android TV navigation across visible word suggestions. */
public final class SuggestionDpadNavigator {
    private SuggestionDpadNavigator() {}

    public static int findInitialPosition(final boolean[] available) {
        if (available == null || available.length == 0) return -1;
        final int center = available.length / 2;
        if (available[center]) return center;
        for (int distance = 1; distance < available.length; distance++) {
            final int left = center - distance;
            if (left >= 0 && available[left]) return left;
            final int right = center + distance;
            if (right < available.length && available[right]) return right;
        }
        return -1;
    }

    /**
     * Finds the next available visual slot. Array positions follow the script direction,
     * therefore RTL reverses the physical LEFT/RIGHT direction.
     */
    public static int findNextPosition(final int current, final boolean physicalRight,
            final boolean rtl, final boolean[] available) {
        if (available == null || current < 0 || current >= available.length) return current;
        final int step = (physicalRight != rtl) ? 1 : -1;
        for (int i = current + step; i >= 0 && i < available.length; i += step) {
            if (available[i]) return i;
        }
        return current;
    }

    static int rotate(int count,int current,boolean right,boolean rtl) {
        return (current+count+(right!=rtl?1:-1))%count;
    }

    static int slot(int count,int current,int slot) {
        return count<3 ? slot : (current+count+slot-1)%count;
    }
}
