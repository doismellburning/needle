package com.justinblank.strings;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class CaptureAnalysisTest {

    private static CapturePlan plan(String regex) {
        return CaptureAnalysis.analyze(RegexParser.parse(regex));
    }

    private static void assertResolved(String regex, boolean... expected) {
        var plan = plan(regex);
        assertEquals(expected.length, plan.groupCount, "group count for " + regex);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], plan.isResolved(i + 1), "group " + (i + 1) + " of " + regex + "\n" + plan);
        }
    }

    /**
     * Check every resolved group against the JDK, using the JDK's match bounds.
     */
    private static void assertMatchesJdk(String regex, String haystack) {
        var failure = compareToJdk(regex, haystack);
        if (failure != null) {
            fail(failure);
        }
    }

    private static String compareToJdk(String regex, String haystack) {
        var plan = plan(regex);
        var matcher = java.util.regex.Pattern.compile(regex).matcher(haystack);
        int from = 0;
        while (from <= haystack.length() && matcher.find(from)) {
            int[] groups = plan.evaluate(haystack, matcher.start(), matcher.end());
            for (int g = 1; g <= plan.groupCount; g++) {
                if (!plan.isResolved(g)) {
                    continue;
                }
                if (groups[2 * g] != matcher.start(g) || groups[2 * g + 1] != matcher.end(g)) {
                    return "regex='" + regex + "' haystack='" + haystack + "' match=(" + matcher.start() + "," +
                            matcher.end() + ") group " + g + ": expected (" + matcher.start(g) + "," + matcher.end(g) +
                            "), got (" + groups[2 * g] + "," + groups[2 * g + 1] + ")\n" + plan;
                }
            }
            from = matcher.end() == matcher.start() ? matcher.end() + 1 : matcher.end();
        }
        return null;
    }

    @Test
    void fixedOffsets() {
        assertResolved("(ab)(c)d", true, true);
        assertMatchesJdk("(ab)(c)d", "xxabcdabcd");
        assertResolved("a+(bc)", true);
        assertMatchesJdk("a+(bc)", "aaabcaabc");
        assertResolved("(a+)bc", true);
        assertMatchesJdk("(a+)bc", "aaabcaabc");
        assertResolved("file=(https?|ftps?|php)", true);
        assertMatchesJdk("file=(https?|ftps?|php)", "file=https file=ftp file=php");
    }

    @Test
    void delimiterScan() {
        assertResolved("([0-9]+)-([0-9]+)", true, true);
        assertMatchesJdk("([0-9]+)-([0-9]+)", "12-345 6-7");
        assertResolved("([a-z]*)([0-9]*)", true, true);
        assertMatchesJdk("([a-z]*)([0-9]*)", "abc123 x 9");
        assertResolved("(.*)/([^/]*)", true, true);
        assertMatchesJdk("(.*)/([^/]*)", "/usr/local/bin");
        // the last '-' is the separator, since the second group can't contain one
        assertResolved("([a-z-]+)-([a-z]+)", true, true);
        assertMatchesJdk("([a-z-]+)-([a-z]+)", "a-b-c");
        // any '-' could be the separator
        assertResolved("([a-z-]+)-([a-z-]+)", false, false);
    }

    @Test
    void alternativeDispatch() {
        assertResolved("([ab])|([cd])", true, true);
        assertMatchesJdk("([ab])|([cd])", "abcd");
        assertResolved("(AAB|BAA)C", true);
        assertMatchesJdk("(AAB|BAA)C", "ABAAC");
        assertResolved("(A|AB)(A|BA)", false, false);
        assertResolved("(x(a)|y(bb))z", true, true, true);
        assertMatchesJdk("(x(a)|y(bb))z", "xazybbz");
        // dispatch by last char
        assertResolved("(a*x)|(a*y)", true, true);
        assertMatchesJdk("(a*x)|(a*y)", "aaxay");
        // dispatch by length
        assertResolved("(a)|(aa.)", true, true);
        assertMatchesJdk("(a)|(aa.)", "a aab");
    }

    @Test
    void lastIteration() {
        assertResolved("(AB)+A", true);
        assertMatchesJdk("(AB)+A", "ABABABA");
        assertResolved("((AB)+A)", true, true);
        assertMatchesJdk("((AB)+A)", "ABABABA");
        assertResolved("(A){0,2}", true);
        assertMatchesJdk("(A){0,2}", "AA A");
        assertResolved("(A){3}", true);
        assertMatchesJdk("(A){3}", "AAAA");
        assertResolved("(?:([0-9]+),)+", true);
        assertMatchesJdk("(?:([0-9]+),)+", "1,22,333,x4,");
        assertResolved("(?:,([0-9]*))+", true);
        assertMatchesJdk("(?:,([0-9]*))+", ",1,,22");
        assertResolved("(?:\\^([a-z]*))*x", true);
        assertMatchesJdk("(?:\\^([a-z]*))*x", "^a^bc^x x");
    }

    @Test
    void unresolvedJdkQuirks() {
        // nullable repetition bodies
        assertResolved("(A*|B)*", false);
        assertResolved("(A*)*", false);
        // a group that may not participate in the last iteration keeps an earlier capture
        assertResolved("(?:(a)|b)+", false);
        assertMatchesJdk("(?:(a)|b)+", "ab");
    }

    @Test
    void jdkGroupCurlyLeaksNestedCaptures() {
        // A group nested in a quantified group with deterministic contents can keep the capture from a discarded
        // iteration: the JDK reports (1,2) here
        assertResolved("(?:(a))*ab", false);
        assertMatchesJdk("(?:(a))*ab", "aab");
        // The quantified group's own capture is restored
        assertResolved("(a)*ab", true);
        assertMatchesJdk("(a)*ab", "aab");
        assertResolved("((a)b){2}", true, false);
        assertMatchesJdk("((a)b){2}", "abab");
        // '?' is matched as an alternation, so captures are restored, unlike '{0,1}'
        assertResolved("(?:(a)b)?ac", true);
        assertMatchesJdk("(?:(a)b)?ac", "ac abac");
        assertResolved("(?:(a)b){0,1}ac", false);
        // Non-deterministic contents are matched with a loop, which restores captures
        assertResolved("(?:,(a)b*)+c", true);
        assertMatchesJdk("(?:,(a)b*)+c", ",ab,abbc ,a,c");
    }

    @Test
    void jdkGroupCurlyInRepetitionKeepsEarliestIteration() {
        // The JDK reports group 2 from the first iteration of the outer repetition: (4,5) rather than (7,8)
        assertResolved("(?:-(([ab]){1,3}))*", true, false);
        assertMatchesJdk("(?:-(([ab]){1,3}))*", "a-bbb-bax");
    }

    @Test
    void neverParticipatingGroups() {
        assertResolved("(a){0}b", true);
        assertMatchesJdk("(a){0}b", "ab");
    }

    @Test
    void captureFileSpecs() throws Exception {
        List<String> failures = new ArrayList<>();
        for (var spec : new RegexTestSpecParser().readCaptureTests()) {
            if (spec.pattern.contains("$")) {
                continue;
            }
            var failure = compareToJdk(spec.pattern, spec.target);
            if (failure != null) {
                failures.add(failure);
            }
        }
        assertEquals(List.of(), failures);
    }

    @Test
    void randomRegexesAgreeWithJdk() {
        var random = new Random(Long.getLong("seed", 4321));
        List<String> failures = new ArrayList<>();
        int resolvedGroups = 0;
        for (int i = 0; i < Integer.getInteger("iters", 4000); i++) {
            String regex = randomRegex(random, Integer.getInteger("depth", 4));
            var plan = plan(regex);
            for (int g = 1; g <= plan.groupCount; g++) {
                if (plan.isResolved(g)) {
                    resolvedGroups++;
                }
            }
            for (int j = 0; j < 8; j++) {
                var failure = compareToJdk(regex, randomString(random, Integer.getInteger("len", 12)));
                if (failure != null) {
                    failures.add(failure);
                    break;
                }
            }
        }
        assertEquals(List.of(), failures);
        assertTrue(resolvedGroups > 1000, "only resolved " + resolvedGroups + " groups");
    }

    private static final String[] ATOMS = {"a", "b", "-", "[ab]", "[^-]", "ab", "a-"};
    private static final String[] QUANTIFIERS = {"*", "+", "?", "{2}", "{1,3}", "{0,2}"};

    static String randomRegex(Random random, int depth) {
        if (depth == 0 || random.nextInt(4) == 0) {
            return ATOMS[random.nextInt(ATOMS.length)];
        }
        switch (random.nextInt(5)) {
            case 0:
                return "(" + randomRegex(random, depth - 1) + ")";
            case 1:
                return "(?:" + randomRegex(random, depth - 1) + ")" + QUANTIFIERS[random.nextInt(QUANTIFIERS.length)];
            case 2:
                return "(" + randomRegex(random, depth - 1) + ")" + QUANTIFIERS[random.nextInt(QUANTIFIERS.length)];
            case 3:
                return randomRegex(random, depth - 1) + "|" + randomRegex(random, depth - 1);
            default:
                return randomRegex(random, depth - 1) + randomRegex(random, depth - 1);
        }
    }

    static String randomString(Random random, int maxLength) {
        int length = random.nextInt(maxLength + 1);
        var sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append("ab-x".charAt(random.nextInt(4)));
        }
        return sb.toString();
    }
}
