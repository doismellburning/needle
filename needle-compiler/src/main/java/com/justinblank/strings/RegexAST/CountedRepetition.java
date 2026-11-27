package com.justinblank.strings.RegexAST;

import com.justinblank.strings.Factorization;

import java.util.Objects;
import java.util.Optional;

public class CountedRepetition extends Node {
    public final Node node;
    public final int min;
    public final int max;
    /**
     * True if the repeated node was written as a non-capturing group, e.g. '(?:(a)){2}'. The JDK tracks the captures
     * of groups inside it differently than for '(a){2}'.
     */
    public final boolean nonCapturingGroupBody;
    /**
     * True if the repetition was written as '?' rather than '{0,1}'. The JDK matches the two differently, which can
     * change the captures of groups inside them.
     */
    public final boolean questionMark;

    public CountedRepetition(Node node, int min, int max) {
        this(node, min, max, false, false);
    }

    public CountedRepetition(Node node, int min, int max, boolean nonCapturingGroupBody, boolean questionMark) {
        Objects.requireNonNull(node, "Cannot repeat nothing");
        if (questionMark && (min != 0 || max != 1)) {
            throw new IllegalArgumentException("'?' must repeat from 0 to 1 times, got " + min + "," + max);
        }
        this.nonCapturingGroupBody = nonCapturingGroupBody;
        this.questionMark = questionMark;
        if (max != -1 && min > max) {
            throw new IllegalArgumentException("Repetition with range of " + min + "," + max + " is invalid");
        }
        this.node = node;
        this.min = min;
        this.max = max;
    }

    public int minLength() {
        return min * node.minLength();
    }

    public Optional<Integer> maxLength() {
        if (max == -1) {
            return Optional.empty();
        }
        return node.maxLength().map(n -> n * max);
    }

    @Override
    public Optional<LengthPolynomial> lengthPolynomial() {
        var inner = node.lengthPolynomial();
        return inner.flatMap(p -> {
            if (min == max) {
                return Optional.of(p.times(min));
            }
            else {
                return p.multi(min, max);
            }
        });
    }

    @Override
    public Optional<LengthFilter> lengthFilter() {
        return node.lengthFilter().flatMap(f -> f.repeatCount(min, max));
    }

    @Override
    protected int height() {
        return 1 + node.height();
    }

    @Override
    public Factorization bestFactors() {
        return node.bestFactors().countedRepetition(min, max);
    }

    @Override
    public Node reversed() {
        return new CountedRepetition(node.reversed(), min, max, nonCapturingGroupBody, questionMark);
    }
}
