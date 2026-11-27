package com.justinblank.strings;

import com.justinblank.strings.RegexAST.Node;
import com.justinblank.strings.RegexAST.NodePrinter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class DFASizeLowerBoundTest {

    private static final int UNLIMITED = Integer.MAX_VALUE;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void boundDoesNotExceedDFASizeForSpecPatterns() throws Exception {
        var patterns = new LinkedHashSet<Pattern>();
        for (var spec : new RegexTestSpecParser().readTests()) {
            patterns.add(new Pattern(spec.pattern, spec.flags == null ? 0 : spec.flags.flags));
        }
        var errors = new ArrayList<String>();
        for (var p : patterns) {
            for (var mode : new ConversionMode[]{ConversionMode.BASIC, ConversionMode.CONTAINED_IN}) {
                int actual;
                try {
                    actual = DFA.createDFA(p.regex, mode, p.flags).statesCount();
                }
                catch (Exception e) {
                    continue;
                }
                int bound = DFASizeLowerBound.lowerBound(p.regex, p.flags, mode, UNLIMITED, 2_000, 2_000);
                if (bound > actual) {
                    errors.add(p.regex + " flags=" + p.flags + " mode=" + mode + ": bound=" + bound + ", dfa=" + actual);
                }
            }
        }
        assertTrue(errors.isEmpty(), String.join("\n", errors));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void boundDoesNotExceedDFASizeForGeneratedRegexes() {
        var random = new Random(1);
        var errors = new ArrayList<String>();
        for (int i = 0; i < 1000; i++) {
            Node node = new RegexGenerator(random, 12).generate();
            for (var mode : new ConversionMode[]{ConversionMode.BASIC, ConversionMode.CONTAINED_IN}) {
                var result = DFASizeLowerBound.compute(node, mode, UNLIMITED, 2_000, 2_000);
                // Only construct DFAs whose size is known
                if (!result.exact) {
                    continue;
                }
                int actual = NFAToDFACompiler.compile(new NFA(RegexInstrBuilder.createNFA(node)), mode).statesCount();
                if (result.bound > actual) {
                    errors.add(NodePrinter.print(node) + " mode=" + mode + ": bound=" + result.bound + ", dfa=" + actual);
                }
            }
        }
        assertTrue(errors.isEmpty(), String.join("\n", errors));
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    void exactWithUnlimitedBudget() {
        assertEquals(4, DFASizeLowerBound.lowerBound("[a-z]*ing[a-z]*", 0, ConversionMode.BASIC, UNLIMITED, 10_000, 10_000));
        var result = DFASizeLowerBound.compute(RegexParser.parse("[a-z]*ing[a-z]*", 0), ConversionMode.BASIC, UNLIMITED,
                10_000, 10_000);
        assertTrue(result.exact);
        assertEquals(4, result.bound);
        assertEquals(4, DFASizeLowerBound.lowerBound("ing", 0, ConversionMode.CONTAINED_IN, UNLIMITED, 10_000, 10_000));
        assertEquals(1, DFASizeLowerBound.lowerBound("a*", 0, ConversionMode.BASIC, UNLIMITED, 10_000, 10_000));
        assertEquals(3, DFASizeLowerBound.lowerBound("ab", 0, ConversionMode.BASIC, UNLIMITED, 10_000, 10_000));
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    void unaryPeriodsMultiply() {
        String regex = "(?:a{3})*|(?:a{5})*|(?:a{7})*";
        assertEquals(105, DFASizeLowerBound.lowerBound(regex, 0, ConversionMode.BASIC, UNLIMITED, 10_000, 10_000));
        assertTrue(DFASizeLowerBound.requiresAtLeast(regex, 0, ConversionMode.BASIC, 100));
        assertFalse(DFASizeLowerBound.requiresAtLeast(regex, 0, ConversionMode.BASIC, 106));
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    void periodsMultiplyInContainedIn() {
        String regex = "x(?:a{2})*y|x(?:a{3})*z|x(?:a{5})*w|x(?:a{7})*v";
        int bound = DFASizeLowerBound.lowerBound(regex, 0, ConversionMode.CONTAINED_IN, UNLIMITED, 10_000, 10_000);
        assertTrue(bound >= 210, "bound=" + bound);
        assertTrue(bound <= DFA.createDFA(regex, ConversionMode.CONTAINED_IN, 0).statesCount(), "bound=" + bound);
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    void nestedCountedRepetitions() {
        // Shortest match has length 6
        String regex = "((([6-W]*[9-T]){0,2}[S-`][R-p]){1,4}[R-V]){2,3}";
        int bound = DFASizeLowerBound.lowerBound(regex, 0, ConversionMode.BASIC, UNLIMITED, 20_000, 2_000);
        assertTrue(bound >= 1_500, "bound=" + bound);
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    void boundedRepetition() {
        assertTrue(DFASizeLowerBound.requiresAtLeast("[a-z]{0,50}x", 0, ConversionMode.BASIC, 52));
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    void smallBudgetIsConservative() {
        String regex = "(?:a{3})*|(?:a{5})*|(?:a{7})*";
        int bound = DFASizeLowerBound.lowerBound(regex, 0, ConversionMode.BASIC, UNLIMITED, 10, 10_000);
        assertTrue(bound <= 10, "bound=" + bound);
        assertFalse(DFASizeLowerBound.compute(RegexParser.parse(regex, 0), ConversionMode.BASIC, UNLIMITED, 10, 10_000).exact);
    }

    @Test
    void dfaSearchIsUnsupported() {
        assertThrows(IllegalArgumentException.class,
                () -> DFASizeLowerBound.lowerBound("a", 0, ConversionMode.DFA_SEARCH, 1, 1, 1));
    }

    private static final class Pattern {
        final String regex;
        final int flags;

        Pattern(String regex, int flags) {
            this.regex = regex;
            this.flags = flags;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Pattern && ((Pattern) o).regex.equals(regex) && ((Pattern) o).flags == flags;
        }

        @Override
        public int hashCode() {
            return regex.hashCode() * 31 + flags;
        }
    }
}
