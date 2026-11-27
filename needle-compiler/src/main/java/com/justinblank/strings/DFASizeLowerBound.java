package com.justinblank.strings;

import com.justinblank.strings.RegexAST.Node;

import java.util.*;

import static com.justinblank.strings.RegexInstr.Opcode.CHAR_RANGE;
import static com.justinblank.strings.RegexInstr.Opcode.MATCH;

/**
 * Computes a lower bound on the number of states in the minimal DFA for a regex without constructing or minimizing a
 * DFA.
 *
 * <p>By the Myhill-Nerode theorem, if prefixes u1, u2 have different rows in the matrix M[u][v] = [uv in L] for some
 * finite set of suffixes V, then u1 and u2 must reach different states in any DFA for L. The number of distinct rows
 * is therefore a lower bound on the minimal DFA's state count.
 *
 * <p>Rows are computed from the NFA: F(u) is the set of NFA states reached by u, B(v) the set of NFA states from which
 * v reaches a match, and uv is in L iff F(u) and B(v) intersect. Prefixes and suffixes are found by breadth-first
 * search, deduplicated by their F and B sets, up to a budget. With an unlimited budget the bound is exact.
 *
 * <p>Supported languages:
 * <ul>
 *     <li>{@link ConversionMode#BASIC}: L itself. The empty residual is not counted, since dead states are pruned.</li>
 *     <li>{@link ConversionMode#CONTAINED_IN}: strings containing a match of L, i.e. Σ*LΣ*.</li>
 * </ul>
 */
class DFASizeLowerBound {

    private final RegexInstr[] instrs;
    private final ConversionMode mode;
    // For each instruction, the epsilon closure of that instruction, restricted to CHAR_RANGE and MATCH instructions
    private final BitSet[] closures;
    private final BitSet matchStates;
    // The set of states threads restart from in CONTAINED_IN mode
    private final BitSet initial;
    private final char[] alphabet;
    private final boolean languageIsNonEmpty;

    private DFASizeLowerBound(RegexInstr[] instrs, ConversionMode mode) {
        if (mode != ConversionMode.BASIC && mode != ConversionMode.CONTAINED_IN) {
            throw new IllegalArgumentException("Unsupported mode: " + mode);
        }
        this.instrs = instrs;
        this.mode = mode;
        NFA nfa = new NFA(instrs);
        closures = new BitSet[instrs.length];
        matchStates = new BitSet(instrs.length);
        List<CharRange> ranges = new ArrayList<>();
        for (int i = 0; i < instrs.length; i++) {
            BitSet closure = new BitSet(instrs.length);
            for (int state : nfa.epsilonClosure(i)) {
                closure.set(state);
            }
            closures[i] = closure;
            if (instrs[i].opcode == MATCH) {
                matchStates.set(i);
            }
            else if (instrs[i].opcode == CHAR_RANGE) {
                ranges.add(CharRange.of(instrs[i].start, instrs[i].end));
            }
        }
        initial = closures[0];
        List<CharRange> covering = CharRange.coverAllChars(CharRange.minimalCovering(ranges));
        alphabet = new char[covering.size()];
        for (int i = 0; i < covering.size(); i++) {
            alphabet[i] = covering.get(i).getStart();
        }
        languageIsNonEmpty = computeLanguageIsNonEmpty();
    }

    static int lowerBound(String regex, int flags, ConversionMode mode, int limit, int maxPrefixes, int maxSuffixes) {
        return lowerBound(RegexParser.parse(regex, flags), mode, limit, maxPrefixes, maxSuffixes);
    }

    static int lowerBound(Node node, ConversionMode mode, int limit, int maxPrefixes, int maxSuffixes) {
        return compute(node, mode, limit, maxPrefixes, maxSuffixes).bound;
    }

    static Result compute(Node node, ConversionMode mode, int limit, int maxPrefixes, int maxSuffixes) {
        var instrs = RegexInstrBuilder.createNFA(node);
        return new DFASizeLowerBound(instrs, mode).compute(limit, maxPrefixes, maxSuffixes);
    }

    /**
     * Returns true only if the minimal DFA for the regex in the given mode is proven to have at least n states. A false
     * result means no proof was found within the default budget, not that the DFA is smaller.
     */
    static boolean requiresAtLeast(String regex, int flags, ConversionMode mode, int n) {
        int budget = Math.max(64, n);
        return lowerBound(regex, flags, mode, n, 8 * budget, 2 * budget) >= n;
    }

    /**
     * @param limit stop once this many distinct rows have been found
     * @param maxPrefixes the maximum number of distinct prefixes to examine
     * @param maxSuffixes the maximum number of distinct suffixes to use as columns
     * @return a lower bound on the minimal DFA size, at most limit
     */
    Result compute(int limit, int maxPrefixes, int maxSuffixes) {
        List<BitSet> suffixes = new ArrayList<>();
        boolean truncated = !findSuffixes(suffixes, maxSuffixes);
        Set<BitSet> rows = new HashSet<>();
        Set<Prefix> seen = new HashSet<>();
        Queue<Prefix> pending = new ArrayDeque<>();
        Prefix start = mode == ConversionMode.BASIC
                ? new Prefix((BitSet) initial.clone(), false)
                : new Prefix((BitSet) initial.clone(), initial.intersects(matchStates));
        pending.add(start);
        seen.add(start);
        while (!pending.isEmpty() && rows.size() < limit) {
            Prefix prefix = pending.poll();
            if (prefix.accepted) {
                // In CONTAINED_IN mode, every string with an accepted prefix is in the language
                rows.add(fullRow(suffixes.size()));
                continue;
            }
            BitSet row = row(prefix.states, suffixes);
            // In BASIC mode, an empty row may be the dead state, which is pruned. In CONTAINED_IN mode, every residual
            // of a non-empty language is non-empty.
            if (!row.isEmpty() || (mode == ConversionMode.CONTAINED_IN && languageIsNonEmpty)) {
                rows.add(row);
            }
            for (char c : alphabet) {
                Prefix next = step(prefix, c);
                if (next != null && !seen.contains(next)) {
                    if (seen.size() >= maxPrefixes) {
                        truncated = true;
                        break;
                    }
                    seen.add(next);
                    pending.add(next);
                }
            }
        }
        if (rows.size() >= limit) {
            return new Result(limit, false);
        }
        return new Result(rows.size(), !truncated);
    }

    private boolean computeLanguageIsNonEmpty() {
        BitSet seen = (BitSet) initial.clone();
        Deque<Integer> pending = new ArrayDeque<>();
        initial.stream().forEach(pending::push);
        while (!pending.isEmpty()) {
            int state = pending.pop();
            if (instrs[state].opcode == MATCH) {
                return true;
            }
            if (instrs[state].opcode == CHAR_RANGE) {
                BitSet next = closures[state + 1];
                for (int target = next.nextSetBit(0); target >= 0; target = next.nextSetBit(target + 1)) {
                    if (!seen.get(target)) {
                        seen.set(target);
                        pending.push(target);
                    }
                }
            }
        }
        return false;
    }

    private Prefix step(Prefix prefix, char c) {
        BitSet next = new BitSet(instrs.length);
        for (int state = prefix.states.nextSetBit(0); state >= 0; state = prefix.states.nextSetBit(state + 1)) {
            RegexInstr instr = instrs[state];
            if (instr.opcode == CHAR_RANGE && instr.start <= c && c <= instr.end) {
                next.or(closures[state + 1]);
            }
        }
        if (mode == ConversionMode.CONTAINED_IN) {
            next.or(initial);
            return new Prefix(next, next.intersects(matchStates));
        }
        if (next.isEmpty()) {
            return null;
        }
        return new Prefix(next, false);
    }

    private BitSet row(BitSet states, List<BitSet> suffixes) {
        BitSet row = new BitSet(suffixes.size());
        for (int i = 0; i < suffixes.size(); i++) {
            if (states.intersects(suffixes.get(i))) {
                row.set(i);
            }
        }
        return row;
    }

    private static BitSet fullRow(int size) {
        BitSet row = new BitSet(size);
        row.set(0, size);
        // Distinguish from a non-accepted prefix whose row happens to be full
        row.set(size);
        return row;
    }

    /**
     * Find suffixes by breadth-first search, prepending characters, deduplicated by the set of states from which they
     * lead to a match.
     *
     * <p>In BASIC mode, B(v) is the set of states from which v reaches a match. In CONTAINED_IN mode, B(v) is the set of
     * states from which some prefix of v reaches a match. A suffix that contains a match by itself is in the language
     * after every prefix, so it cannot distinguish prefixes and is discarded, along with all its extensions.
     *
     * @return true if the search was exhaustive
     */
    private boolean findSuffixes(List<BitSet> suffixes, int maxSuffixes) {
        Set<BitSet> seen = new HashSet<>();
        Queue<BitSet> pending = new ArrayDeque<>();
        BitSet empty = (BitSet) matchStates.clone();
        if (mode == ConversionMode.CONTAINED_IN && containsMatch(empty)) {
            return true;
        }
        seen.add(empty);
        pending.add(empty);
        while (!pending.isEmpty()) {
            BitSet suffix = pending.poll();
            suffixes.add(suffix);
            for (char c : alphabet) {
                BitSet previous = prepend(suffix, c);
                if (previous.isEmpty() || (mode == ConversionMode.CONTAINED_IN && containsMatch(previous))) {
                    continue;
                }
                if (!seen.contains(previous)) {
                    if (seen.size() >= maxSuffixes) {
                        suffixes.addAll(pending);
                        return false;
                    }
                    seen.add(previous);
                    pending.add(previous);
                }
            }
        }
        return true;
    }

    private boolean containsMatch(BitSet suffixStates) {
        return initial.intersects(suffixStates);
    }

    private BitSet prepend(BitSet suffix, char c) {
        BitSet previous = new BitSet(instrs.length);
        for (int state = 0; state < instrs.length; state++) {
            RegexInstr instr = instrs[state];
            if (instr.opcode == CHAR_RANGE && instr.start <= c && c <= instr.end
                    && closures[state + 1].intersects(suffix)) {
                previous.set(state);
            }
        }
        if (mode == ConversionMode.CONTAINED_IN) {
            previous.or(matchStates);
        }
        return previous;
    }

    static final class Result {
        /** A lower bound on the number of states in the minimal DFA. */
        final int bound;
        /** True if the search was exhaustive, in which case bound is the exact number of states in the minimal DFA. */
        final boolean exact;

        Result(int bound, boolean exact) {
            this.bound = bound;
            this.exact = exact;
        }
    }

    private static final class Prefix {
        final BitSet states;
        final boolean accepted;

        Prefix(BitSet states, boolean accepted) {
            this.states = states;
            this.accepted = accepted;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Prefix)) {
                return false;
            }
            Prefix other = (Prefix) o;
            return accepted == other.accepted && (accepted || states.equals(other.states));
        }

        @Override
        public int hashCode() {
            return accepted ? 1 : states.hashCode();
        }
    }
}
