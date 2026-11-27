package com.justinblank.strings.RegexAST;

import com.justinblank.strings.Factorization;

import java.util.Objects;
import java.util.Optional;

/**
 * A capturing group. Matching treats the group as its child; the group only records which span of the match
 * the child covered.
 */
public class Group extends Node {

    public final Node node;
    /** The 1-based index of the group, numbered by the position of its opening parenthesis. */
    public final int index;
    /** The name of the group, or null if it is unnamed. */
    public final String name;

    public Group(Node node, int index, String name) {
        Objects.requireNonNull(node, "Cannot group nothing");
        if (index < 1) {
            throw new IllegalArgumentException("Group index must be positive, got " + index);
        }
        this.node = node;
        this.index = index;
        this.name = name;
    }

    /**
     * @return the node with any capturing groups at its root removed
     */
    public static Node unwrap(Node node) {
        while (node instanceof Group) {
            node = ((Group) node).node;
        }
        return node;
    }

    @Override
    public int minLength() {
        return node.minLength();
    }

    @Override
    public Optional<Integer> maxLength() {
        return node.maxLength();
    }

    @Override
    public Optional<LengthPolynomial> lengthPolynomial() {
        return node.lengthPolynomial();
    }

    @Override
    public Optional<LengthFilter> lengthFilter() {
        return node.lengthFilter();
    }

    @Override
    protected int height() {
        return node.height();
    }

    @Override
    public Factorization bestFactors() {
        return node.bestFactors();
    }

    @Override
    public Node reversed() {
        return new Group(node.reversed(), index, name);
    }

    @Override
    public String toString() {
        return "Group{index=" + index + (name != null ? ", name=" + name : "") + ", node=" + node + '}';
    }
}
