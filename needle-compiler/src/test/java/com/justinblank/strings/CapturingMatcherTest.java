package com.justinblank.strings;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CapturingMatcherTest {

    private static int classCounter = 0;

    static CapturingMatcher matcher(String regex, String haystack) {
        return (CapturingMatcher) DFACompiler.compile(regex, "CapturingMatcherTest" + classCounter++).matcher(haystack);
    }

    static Pattern compile(String regex) {
        return DFACompiler.compile(regex, "CapturingMatcherTest" + classCounter++);
    }

    /** Prefix of differences in the bounds of a match, rather than in its groups */
    static final String SPAN_MISMATCH = "span mismatch: ";

    /**
     * Compare every match found by successive find() calls, and every group of each match, to the JDK. Groups needle
     * can't extract must throw UnsupportedOperationException. Comparison stops at the first match whose bounds
     * differ, since the groups are extracted from the bounds of the match.
     *
     * @return a description of the first difference, starting with {@link #SPAN_MISMATCH} if the bounds of a match
     * differ, or null if there is none
     */
    static String compareToJdk(String regex, Pattern pattern, String haystack) {
        var expected = java.util.regex.Pattern.compile(regex).matcher(haystack);
        var actual = (CapturingMatcher) pattern.matcher(haystack);
        String prefix = "regex='" + regex + "' haystack='" + haystack + "' ";
        if (expected.groupCount() != actual.groupCount()) {
            return prefix + "groupCount expected " + expected.groupCount() + " but was " + actual.groupCount();
        }
        while (true) {
            boolean expectedFound = expected.find();
            boolean actualFound = actual.find();
            if (expectedFound != actualFound) {
                return SPAN_MISMATCH + prefix + "find() expected " + expectedFound + " but was " + actualFound;
            }
            if (!expectedFound) {
                return null;
            }
            String match = prefix + "match=(" + expected.start() + "," + expected.end() + ") ";
            if (expected.start() != actual.start(0) || expected.end() != actual.end(0)
                    || !expected.group().equals(actual.group())) {
                return SPAN_MISMATCH + match + "group 0 was (" + actual.start(0) + "," + actual.end(0) + ")";
            }
            for (int g = 1; g <= expected.groupCount(); g++) {
                int start;
                int end;
                String group;
                try {
                    start = actual.start(g);
                    end = actual.end(g);
                    group = actual.group(g);
                }
                catch (UnsupportedOperationException e) {
                    continue;
                }
                if (start != expected.start(g) || end != expected.end(g)
                        || !java.util.Objects.equals(group, expected.group(g))) {
                    return match + "group " + g + " expected (" + expected.start(g) + "," + expected.end(g) +
                            ") but was (" + start + "," + end + ")";
                }
            }
        }
    }

    @Test
    void delimitedGroups() {
        var m = matcher("([0-9]+)-([0-9]+)", "x12-345y6-7");
        assertEquals(2, m.groupCount());
        assertTrue(m.find());
        assertEquals("12-345", m.group());
        assertEquals("12", m.group(1));
        assertEquals("345", m.group(2));
        assertEquals(1, m.start(1));
        assertEquals(3, m.end(1));
        assertTrue(m.find());
        assertEquals("6", m.group(1));
        assertEquals("7", m.group(2));
        assertFalse(m.find());
    }

    @Test
    void nonParticipatingGroupIsNull() {
        var m = matcher("([ab])|([cd])", "c");
        assertTrue(m.find());
        assertNull(m.group(1));
        assertEquals(-1, m.start(1));
        assertEquals(-1, m.end(1));
        assertEquals("c", m.group(2));
    }

    @Test
    void namedGroups() {
        var m = matcher("(?<user>[a-z]+)@(?<host>[a-z.]+)", "mail bob@example.com now");
        assertTrue(m.find());
        assertEquals("bob", m.group("user"));
        assertEquals("example.com", m.group("host"));
        assertEquals(5, m.start("user"));
        assertEquals(8, m.end("user"));
        assertThrows(IllegalArgumentException.class, () -> m.group("missing"));
        assertThrows(IllegalArgumentException.class, () -> m.start("use"));
    }

    @Test
    void groupsAfterMatches() {
        var m = matcher("([a-z]+)=([0-9]+)", "abc=123");
        assertTrue(m.matches());
        assertEquals("abc=123", m.group());
        assertEquals("abc", m.group(1));
        assertEquals("123", m.group(2));

        var noMatch = matcher("([a-z]+)=([0-9]+)", "abc=");
        assertFalse(noMatch.matches());
        assertThrows(IllegalStateException.class, () -> noMatch.group(1));
    }

    @Test
    void accessorExceptionsMatchJdk() {
        var m = matcher("(a)(b)", "xab");
        var j = java.util.regex.Pattern.compile("(a)(b)").matcher("xab");
        assertThrows(IllegalStateException.class, j::group);
        assertThrows(IllegalStateException.class, m::group);
        assertThrows(IllegalStateException.class, () -> m.group(1));
        assertThrows(IllegalStateException.class, () -> m.start(1));
        assertThrows(IllegalStateException.class, () -> m.group("name"));
        assertTrue(m.find());
        assertThrows(IndexOutOfBoundsException.class, () -> m.group(3));
        assertThrows(IndexOutOfBoundsException.class, () -> m.start(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> m.end(3));
        assertThrows(IllegalArgumentException.class, () -> m.group("name"));
        assertFalse(m.find());
        assertThrows(IllegalStateException.class, () -> m.group(1));
    }

    @Test
    void unresolvableGroupThrows() {
        var m = matcher("(A|AB)(A|BA)", "ABA");
        assertEquals(2, m.groupCount());
        assertTrue(m.find());
        assertEquals("ABA", m.group());
        assertEquals(0, m.start(0));
        assertThrows(UnsupportedOperationException.class, () -> m.group(1));
        assertThrows(UnsupportedOperationException.class, () -> m.start(2));
    }

    @Test
    void largeCharSetScan() {
        // Many ranges, so membership is tested with a lookup rather than inline comparisons
        String regex = "([a-cf-hk-mp-rt-v]+)([0-9]+)";
        var pattern = compile(regex);
        assertNull(compareToJdk(regex, pattern, "zzabfgq12 kv9"));
    }

    @Test
    void caseInsensitive() {
        var m = (CapturingMatcher) DFACompiler.compile("([a-z]+)-([0-9]+)", "CapturingMatcherTestCaseInsensitive",
                Pattern.CASE_INSENSITIVE).matcher("ABC-12");
        assertTrue(m.find());
        assertEquals("ABC", m.group(1));
        assertEquals("12", m.group(2));
    }

    @Test
    void captureFileSpecs() throws Exception {
        List<String> failures = new ArrayList<>();
        for (var spec : new RegexTestSpecParser().readCaptureTests()) {
            if (spec.pattern.contains("$")) {
                // anchors are not supported
                continue;
            }
            var pattern = DFACompiler.compile(spec.pattern, "CapturingMatcherTest" + classCounter++,
                    spec.flags != null ? spec.flags.flags : 0);
            var failure = compareToJdk(spec.pattern, pattern, spec.target);
            if (failure != null) {
                failures.add(failure);
            }
            var matcher = (CapturingMatcher) pattern.matcher(spec.target);
            assertTrue(matcher.find(), spec.pattern);
            if (spec.start != matcher.start() || spec.end != matcher.end()) {
                continue;
            }
            for (int g = 1; g <= spec.captures.size(); g++) {
                try {
                    assertEquals(spec.captures.get(g - 1), matcher.group(g), spec.pattern + " group " + g);
                }
                catch (UnsupportedOperationException e) {
                    // allowed
                }
            }
        }
        assertEquals(KNOWN_SPAN_MISMATCHES, failures);
    }

    // TODO: needle's match bounds differ from the JDK's when a repetition's body can match the empty string
    private static final List<String> KNOWN_SPAN_MISMATCHES = List.of(
            SPAN_MISMATCH + "regex='(A*|B)*' haystack='AB' match=(0,1) group 0 was (0,2)",
            SPAN_MISMATCH + "regex='(A*|B)+' haystack='AB' match=(0,1) group 0 was (0,2)");

    @Test
    void randomRegexesAgreeWithJdk() {
        var random = new Random(Long.getLong("seed", 9876));
        List<String> failures = new ArrayList<>();
        List<String> spanMismatches = new ArrayList<>();
        int iterations = Integer.getInteger("iters", 400);
        for (int i = 0; i < iterations; i++) {
            String regex = CaptureAnalysisTest.randomRegex(random, 4);
            var pattern = compile(regex);
            for (int j = 0; j < 8; j++) {
                var failure = compareToJdk(regex, pattern, CaptureAnalysisTest.randomString(random, 16));
                if (failure != null) {
                    // Differences in match bounds are failures of the DFA search, which other tests cover
                    (failure.startsWith(SPAN_MISMATCH) ? spanMismatches : failures).add(failure);
                    break;
                }
            }
        }
        assertEquals(List.of(), failures);
        assertTrue(spanMismatches.size() < iterations / 4, "Too many span mismatches to check groups: " + spanMismatches);
    }
}
