package com.justinblank.strings.RegexAST;

import com.justinblank.strings.Factorization;

import java.util.Objects;
import java.util.Optional;

public class Repetition extends Node {

    public final Node node;
    /**
     * True if the repeated node was written as a non-capturing group, e.g. '(?:(a))*'. The JDK tracks the captures
     * of groups inside it differently than for '(a)*'.
     */
    public final boolean nonCapturingGroupBody;

    public Repetition(Node node) {
        this(node, false);
    }

    public Repetition(Node node, boolean nonCapturingGroupBody) {
        Objects.requireNonNull(node, "Cannot repeat nothing");
        this.node = node;
        this.nonCapturingGroupBody = nonCapturingGroupBody;
    }

    public int minLength() {
        return 0;
    }

    public Optional<Integer> maxLength() {
        return Optional.empty();
    }

    @Override
    public Optional<LengthPolynomial> lengthPolynomial() {
        return node.lengthPolynomial().flatMap(p -> p.multi(0, -1));
    }

    @Override
    public Optional<LengthFilter> lengthFilter() {
        return node.lengthFilter().flatMap(LengthFilter::repeat);
    }

    @Override
    protected int height() {
        return 1 + node.height();
    }

    @Override
    public Factorization bestFactors() {
        return Factorization.empty();
    }

    @Override
    public Node reversed() {
        return new Repetition(node.reversed(), nonCapturingGroupBody);
    }
}
