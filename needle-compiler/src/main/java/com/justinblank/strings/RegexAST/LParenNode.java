package com.justinblank.strings.RegexAST;

import com.justinblank.strings.Factorization;

import java.util.Optional;

/**
 * Placeholder pushed by the parser for an opening parenthesis.
 */
public class LParenNode extends Node {

    private static final LParenNode NON_CAPTURING = new LParenNode(-1, null);

    /** The index of the group this paren opens, or -1 for a non-capturing group. */
    public final int groupIndex;
    public final String groupName;

    private LParenNode(int groupIndex, String groupName) {
        this.groupIndex = groupIndex;
        this.groupName = groupName;
    }

    public static LParenNode getInstance() {
        return NON_CAPTURING;
    }

    public static LParenNode capturing(int groupIndex, String groupName) {
        if (groupIndex < 1) {
            throw new IllegalArgumentException("Group index must be positive, got " + groupIndex);
        }
        return new LParenNode(groupIndex, groupName);
    }

    /**
     * @return the node wrapped in the group this paren opens, or the node itself for a non-capturing group
     */
    public Node close(Node node) {
        if (groupIndex == -1) {
            return node;
        }
        return new Group(node, groupIndex, groupName);
    }

    @Override
    public int minLength() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Optional<Integer> maxLength() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Optional<LengthPolynomial> lengthPolynomial() {
        return Optional.empty();
    }

    @Override
    protected int height() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Factorization bestFactors() {
        throw new UnsupportedOperationException();
    }

    @Override
    public Node reversed() {
        throw new UnsupportedOperationException();
    }
}
