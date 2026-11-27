package com.justinblank.strings;

/**
 * A {@link Matcher} that also reports the spans of capturing groups in the most recent match. The methods mirror
 * those of {@link java.util.regex.Matcher}.
 *
 * <p>Group 0 is the whole match. Groups are numbered from 1 by the position of their opening parenthesis.
 *
 * <p>Extracting some groups requires matching strategies that are not implemented. Accessing such a group throws
 * {@link UnsupportedOperationException} rather than returning a possibly incorrect result.
 */
public interface CapturingMatcher extends Matcher {

    /**
     * @return the number of capturing groups in the pattern, not counting group 0
     */
    int groupCount();

    /**
     * @return the substring matched by the most recent match
     * @throws IllegalStateException if no match has been found
     */
    String group();

    /**
     * @param group the index of a group
     * @return the substring captured by the group in the most recent match, or null if the group did not participate
     * @throws IllegalStateException if no match has been found
     * @throws IndexOutOfBoundsException if there is no group with the given index
     * @throws UnsupportedOperationException if the group cannot be extracted for this pattern
     */
    String group(int group);

    /**
     * @param name the name of a group
     * @return the substring captured by the named group in the most recent match, or null if the group did not
     * participate
     * @throws IllegalStateException if no match has been found
     * @throws IllegalArgumentException if there is no group with the given name
     * @throws UnsupportedOperationException if the group cannot be extracted for this pattern
     */
    String group(String name);

    /**
     * @param group the index of a group
     * @return the start index of the group in the most recent match, or -1 if the group did not participate
     * @throws IllegalStateException if no match has been found
     * @throws IndexOutOfBoundsException if there is no group with the given index
     * @throws UnsupportedOperationException if the group cannot be extracted for this pattern
     */
    int start(int group);

    /**
     * @param group the index of a group
     * @return the index after the end of the group in the most recent match, or -1 if the group did not participate
     * @throws IllegalStateException if no match has been found
     * @throws IndexOutOfBoundsException if there is no group with the given index
     * @throws UnsupportedOperationException if the group cannot be extracted for this pattern
     */
    int end(int group);

    /**
     * @param name the name of a group
     * @return the start index of the named group in the most recent match, or -1 if the group did not participate
     * @throws IllegalStateException if no match has been found
     * @throws IllegalArgumentException if there is no group with the given name
     * @throws UnsupportedOperationException if the group cannot be extracted for this pattern
     */
    int start(String name);

    /**
     * @param name the name of a group
     * @return the index after the end of the named group in the most recent match, or -1 if the group did not
     * participate
     * @throws IllegalStateException if no match has been found
     * @throws IllegalArgumentException if there is no group with the given name
     * @throws UnsupportedOperationException if the group cannot be extracted for this pattern
     */
    int end(String name);
}
