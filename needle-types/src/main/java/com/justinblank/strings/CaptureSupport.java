package com.justinblank.strings;

/**
 * Runtime support for generated {@link CapturingMatcher} implementations. Not intended for direct use.
 */
public final class CaptureSupport {

    private CaptureSupport() {
    }

    /**
     * Throw if group cannot be accessed.
     *
     * @param matchStart the start of the most recent match, or -1 if there is none
     * @param unresolved a string with '1' at index g if group g cannot be extracted
     */
    public static void checkGroup(int matchStart, int group, int groupCount, String unresolved) {
        if (matchStart == -1) {
            throw new IllegalStateException("No match found");
        }
        if (group < 0 || group > groupCount) {
            throw new IndexOutOfBoundsException("No group " + group);
        }
        if (unresolved.charAt(group) == '1') {
            throw new UnsupportedOperationException("Extracting group " + group + " is not supported for this pattern");
        }
    }

    /**
     * @param names the group names, each preceded by ',', with an empty name for unnamed groups
     * @return the index of the named group
     */
    public static int groupIndex(int matchStart, String names, String name) {
        if (matchStart == -1) {
            throw new IllegalStateException("No match found");
        }
        if (name == null) {
            throw new NullPointerException("Group name");
        }
        int group = 0;
        int index = 0;
        while (index < names.length()) {
            group++;
            int next = names.indexOf(',', index + 1);
            if (next == -1) {
                next = names.length();
            }
            if (next - index - 1 == name.length() && names.startsWith(name, index + 1) && !name.isEmpty()) {
                return group;
            }
            index = next;
        }
        throw new IllegalArgumentException("No group with name <" + name + ">");
    }

    /**
     * @return the substring from start to end, or null if start is -1
     */
    public static String substring(String s, int start, int end) {
        if (start == -1) {
            return null;
        }
        return s.substring(start, end);
    }

    /**
     * @param ranges sorted, disjoint inclusive ranges, as consecutive start and end chars
     * @return whether c is in one of the ranges
     */
    public static boolean inRanges(char c, char[] ranges) {
        int lo = 0;
        int hi = ranges.length / 2 - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (c < ranges[2 * mid]) {
                hi = mid - 1;
            }
            else if (c > ranges[2 * mid + 1]) {
                lo = mid + 1;
            }
            else {
                return true;
            }
        }
        return false;
    }
}
