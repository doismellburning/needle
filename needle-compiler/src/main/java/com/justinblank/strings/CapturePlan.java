package com.justinblank.strings;

import java.util.*;

/**
 * A straight-line program, with branches, that computes the spans of capturing groups from the bounds of a match.
 *
 * <p>The program operates on integer positions. Position {@link #MATCH_START} holds the start of the match and
 * {@link #MATCH_END} holds its end; every other position is assigned exactly once by an {@link Shift} or
 * {@link Scan} before it is read. Groups that are not assigned by the program did not participate in the match.
 */
class CapturePlan {

    static final int MATCH_START = 0;
    static final int MATCH_END = 1;

    final int groupCount;
    /** Group names indexed by group number; null entries are unnamed groups. Index 0 is unused. */
    final String[] names;
    /** Indexed by group number; true when the program computes the group's span. Index 0 is unused. */
    final boolean[] resolved;
    final List<Step> steps;
    final int positionCount;

    CapturePlan(int groupCount, String[] names, boolean[] resolved, List<Step> steps, int positionCount) {
        this.groupCount = groupCount;
        this.names = names;
        this.resolved = resolved;
        this.steps = steps;
        this.positionCount = positionCount;
    }

    boolean isResolved(int group) {
        return group == 0 || resolved[group];
    }

    boolean allResolved() {
        for (int i = 1; i <= groupCount; i++) {
            if (!resolved[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Run the plan directly, for testing the analysis independently of bytecode generation.
     *
     * @return an array holding the start and end of each group, with -1 for groups that did not participate or
     * are unresolved
     */
    int[] evaluate(String s, int start, int end) {
        int[] positions = new int[positionCount];
        positions[MATCH_START] = start;
        positions[MATCH_END] = end;
        int[] groups = new int[2 * (groupCount + 1)];
        Arrays.fill(groups, -1);
        groups[0] = start;
        groups[1] = end;
        evaluate(steps, s, positions, groups);
        return groups;
    }

    private static void evaluate(List<Step> steps, String s, int[] positions, int[] groups) {
        for (var step : steps) {
            if (step instanceof Shift) {
                var offset = (Shift) step;
                positions[offset.target] = positions[offset.base] + offset.delta;
            }
            else if (step instanceof Scan) {
                var scan = (Scan) step;
                int index = positions[scan.from];
                int limit = positions[scan.limit];
                if (scan.forward) {
                    while (index < limit && scan.chars.contains(s.charAt(index))) {
                        index++;
                    }
                }
                else {
                    while (index > limit && scan.chars.contains(s.charAt(index - 1))) {
                        index--;
                    }
                }
                positions[scan.target] = index;
            }
            else if (step instanceof SetGroup) {
                var setGroup = (SetGroup) step;
                groups[2 * setGroup.group] = positions[setGroup.start];
                groups[2 * setGroup.group + 1] = positions[setGroup.end];
            }
            else if (step instanceof Branch) {
                var branch = (Branch) step;
                if (branch.condition.test(s, positions)) {
                    evaluate(branch.body, s, positions, groups);
                }
            }
            else {
                throw new IllegalStateException("Unknown step " + step);
            }
        }
    }

    @Override
    public String toString() {
        var sb = new StringBuilder();
        for (var step : steps) {
            sb.append(step).append('\n');
        }
        return sb.toString();
    }

    interface Step {
        /** @return the positions this step reads, including those read by nested steps */
        Set<Integer> uses();
    }

    /** positions[target] = positions[base] + delta */
    static class Shift implements Step {
        final int target;
        final int base;
        final int delta;

        Shift(int target, int base, int delta) {
            this.target = target;
            this.base = base;
            this.delta = delta;
        }

        public Set<Integer> uses() {
            return Set.of(base);
        }

        @Override
        public String toString() {
            return "p" + target + " = p" + base + (delta >= 0 ? " + " + delta : " - " + -delta);
        }
    }

    /**
     * Forwards: positions[target] = the first index i in [positions[from], positions[limit]) where s[i] is not in
     * chars, or positions[limit] if there is none.
     * <p>Backwards: positions[target] = the largest index i in (positions[limit], positions[from]] where s[i - 1] is
     * not in chars, or positions[limit] if there is none.
     */
    static class Scan implements Step {
        final int target;
        final int from;
        final int limit;
        final CharSet chars;
        final boolean forward;

        Scan(int target, int from, int limit, CharSet chars, boolean forward) {
            this.target = target;
            this.from = from;
            this.limit = limit;
            this.chars = chars;
            this.forward = forward;
        }

        public Set<Integer> uses() {
            return Set.of(from, limit);
        }

        @Override
        public String toString() {
            return "p" + target + " = scan" + (forward ? "Forward" : "Backward") + "(p" + from + ", p" + limit + ", " + chars + ")";
        }
    }

    static class SetGroup implements Step {
        final int group;
        final int start;
        final int end;

        SetGroup(int group, int start, int end) {
            this.group = group;
            this.start = start;
            this.end = end;
        }

        public Set<Integer> uses() {
            return Set.of(start, end);
        }

        @Override
        public String toString() {
            return "group" + group + " = (p" + start + ", p" + end + ")";
        }
    }

    static class Branch implements Step {
        final Condition condition;
        final List<Step> body;

        Branch(Condition condition, List<Step> body) {
            this.condition = condition;
            this.body = body;
        }

        public Set<Integer> uses() {
            var uses = new HashSet<>(condition.uses());
            for (var step : body) {
                uses.addAll(step.uses());
            }
            return uses;
        }

        @Override
        public String toString() {
            var sb = new StringBuilder("if (" + condition + ") {\n");
            for (var step : body) {
                for (var line : step.toString().split("\n")) {
                    sb.append("    ").append(line).append('\n');
                }
            }
            return sb.append("}").toString();
        }
    }

    interface Condition {
        boolean test(String s, int[] positions);

        Set<Integer> uses();
    }

    /** min <= positions[end] - positions[start] <= max, where max == -1 means unbounded */
    static class LengthBetween implements Condition {
        final int start;
        final int end;
        final int min;
        final int max;

        LengthBetween(int start, int end, int min, int max) {
            this.start = start;
            this.end = end;
            this.min = min;
            this.max = max;
        }

        public boolean test(String s, int[] positions) {
            int length = positions[end] - positions[start];
            return length >= min && (max == -1 || length <= max);
        }

        public Set<Integer> uses() {
            return Set.of(start, end);
        }

        @Override
        public String toString() {
            return min + " <= p" + end + " - p" + start + (max == -1 ? "" : " <= " + max);
        }
    }

    /** s[positions[position] + offset] is in chars. Only used where that index is known to be in bounds. */
    static class CharAt implements Condition {
        final int position;
        final int offset;
        final CharSet chars;

        CharAt(int position, int offset, CharSet chars) {
            this.position = position;
            this.offset = offset;
            this.chars = chars;
        }

        public boolean test(String s, int[] positions) {
            return chars.contains(s.charAt(positions[position] + offset));
        }

        public Set<Integer> uses() {
            return Set.of(position);
        }

        @Override
        public String toString() {
            return "s[p" + position + (offset == 0 ? "" : " + " + offset) + "] in " + chars;
        }
    }

    /**
     * An immutable set of chars, represented as sorted, disjoint, non-adjacent ranges.
     */
    static class CharSet {
        static final CharSet EMPTY = new CharSet(List.of());

        final List<CharRange> ranges;

        private CharSet(List<CharRange> ranges) {
            this.ranges = ranges;
        }

        static CharSet of(CharRange range) {
            return new CharSet(List.of(range));
        }

        static CharSet ofChar(char c) {
            return of(CharRange.of(c, c));
        }

        static CharSet of(Collection<CharRange> ranges) {
            if (ranges.isEmpty()) {
                return EMPTY;
            }
            return new CharSet(List.copyOf(CharRange.compact(new ArrayList<>(ranges))));
        }

        boolean isEmpty() {
            return ranges.isEmpty();
        }

        CharSet union(CharSet other) {
            if (other.isEmpty()) {
                return this;
            }
            if (isEmpty()) {
                return other;
            }
            var all = new ArrayList<>(ranges);
            all.addAll(other.ranges);
            return of(all);
        }

        boolean intersects(CharSet other) {
            int i = 0;
            int j = 0;
            while (i < ranges.size() && j < other.ranges.size()) {
                var a = ranges.get(i);
                var b = other.ranges.get(j);
                if (a.overlaps(b)) {
                    return true;
                }
                if (a.getEnd() < b.getEnd()) {
                    i++;
                }
                else {
                    j++;
                }
            }
            return false;
        }

        CharSet complement() {
            List<CharRange> complement = new ArrayList<>();
            int next = Character.MIN_VALUE;
            for (var range : ranges) {
                if (range.getStart() > next) {
                    complement.add(CharRange.of((char) next, (char) (range.getStart() - 1)));
                }
                next = range.getEnd() + 1;
            }
            if (next <= Character.MAX_VALUE) {
                complement.add(CharRange.of((char) next, Character.MAX_VALUE));
            }
            return new CharSet(List.copyOf(complement));
        }

        boolean contains(char c) {
            int lo = 0;
            int hi = ranges.size() - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                var range = ranges.get(mid);
                if (c < range.getStart()) {
                    hi = mid - 1;
                }
                else if (c > range.getEnd()) {
                    lo = mid + 1;
                }
                else {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof CharSet && ranges.equals(((CharSet) o).ranges);
        }

        @Override
        public int hashCode() {
            return ranges.hashCode();
        }

        @Override
        public String toString() {
            var sb = new StringBuilder("[");
            for (var range : ranges) {
                sb.append(printable(range.getStart()));
                if (range.getEnd() != range.getStart()) {
                    sb.append('-').append(printable(range.getEnd()));
                }
            }
            return sb.append(']').toString();
        }

        private static String printable(char c) {
            if (c >= 0x21 && c < 0x7F) {
                return String.valueOf(c);
            }
            return String.format("\\u%04x", (int) c);
        }
    }
}
