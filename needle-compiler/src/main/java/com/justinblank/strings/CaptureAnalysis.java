package com.justinblank.strings;

import com.justinblank.strings.CapturePlan.*;
import com.justinblank.strings.RegexAST.*;

import java.util.*;

/**
 * Builds a {@link CapturePlan} that extracts capturing groups from a match whose bounds are already known, without
 * running a backtracking or NFA simulation.
 *
 * <p>Every rule here only fires when the regex admits exactly one parse of the known span, so the result is the same
 * whatever priority the JDK's backtracking gives alternatives and repetitions. Groups no rule covers are reported
 * as unresolved. The rules are:
 * <ul>
 *     <li>fixed offsets: a fixed-length element's bounds follow from a neighbouring known position</li>
 *     <li>delimiter scans: in A·B where B cannot start with a char A contains, A ends at the first char A
 *     cannot contain; symmetrically scanning backwards</li>
 *     <li>alternative dispatch: an alternative is chosen by the match length, first char or last char when no other
 *     alternative can match a span with that property</li>
 *     <li>last iteration: a repetition's last iteration is found by a fixed stride, or by a delimiter char that
 *     starts or ends each iteration and cannot occur elsewhere in it</li>
 * </ul>
 */
class CaptureAnalysis {

    private final List<Group> groups = new ArrayList<>();
    private final boolean[] resolved;
    private int nextPosition = 2;

    private CaptureAnalysis(Node root) {
        collectGroups(root);
        groups.sort(Comparator.comparingInt(g -> g.index));
        resolved = new boolean[groups.size() + 1];
    }

    static CapturePlan analyze(Node root) {
        var analysis = new CaptureAnalysis(root);
        var steps = new ArrayList<Step>();
        analysis.resolve(root, CapturePlan.MATCH_START, CapturePlan.MATCH_END, false, steps);
        boolean[] leaky = new boolean[analysis.resolved.length];
        markLeaky(root, false, false, leaky);
        for (int i = 1; i < leaky.length; i++) {
            if (leaky[i]) {
                analysis.resolved[i] = false;
            }
        }
        int groupCount = analysis.groups.size();
        String[] names = new String[groupCount + 1];
        for (var group : analysis.groups) {
            names[group.index] = group.name;
        }
        var pruned = prune(steps, new HashSet<>());
        return new CapturePlan(groupCount, names, analysis.resolved, pruned, analysis.nextPosition);
    }

    private void collectGroups(Node node) {
        if (node instanceof Group) {
            var group = (Group) node;
            groups.add(group);
            collectGroups(group.node);
        }
        else if (node instanceof Concatenation) {
            collectGroups(((Concatenation) node).head);
            collectGroups(((Concatenation) node).tail);
        }
        else if (node instanceof Union) {
            collectGroups(((Union) node).left);
            collectGroups(((Union) node).right);
        }
        else if (node instanceof Repetition) {
            collectGroups(((Repetition) node).node);
        }
        else if (node instanceof CountedRepetition) {
            collectGroups(((CountedRepetition) node).node);
        }
    }

    private int newPosition() {
        return nextPosition++;
    }

    /**
     * Emit steps resolving the groups within node, given that node matched exactly the span [start, end).
     *
     * @param iterated true if node is within the body of a repetition that may iterate more than once. Groups that
     *                 do not participate in the last iteration then keep the capture from an earlier iteration, so
     *                 only groups that participate in every iteration are resolved.
     */
    private void resolve(Node node, int start, int end, boolean iterated, List<Step> out) {
        if (!containsGroup(node)) {
            return;
        }
        if (node instanceof Group) {
            var group = (Group) node;
            out.add(new SetGroup(group.index, start, end));
            resolved[group.index] = true;
            resolve(group.node, start, end, iterated, out);
        }
        else if (node instanceof Concatenation) {
            resolveConcatenation(flattenConcatenation(node), start, end, iterated, out);
        }
        else if (node instanceof Union) {
            resolveUnion(node, start, end, iterated, out);
        }
        else if (node instanceof Repetition) {
            resolveRepetition(((Repetition) node).node, 0, -1, start, end, iterated, out);
        }
        else if (node instanceof CountedRepetition) {
            var cr = (CountedRepetition) node;
            resolveRepetition(cr.node, cr.min, cr.max, start, end, iterated, out);
        }
        else {
            throw new IllegalStateException("Unexpected node containing a group: " + node);
        }
    }

    private void resolveConcatenation(List<Node> children, int start, int end, boolean iterated, List<Step> out) {
        int k = children.size();
        // boundaries[i] is the position where children[i] starts; boundaries[k] is the end
        int[] boundaries = new int[k + 1];
        Arrays.fill(boundaries, -1);
        boundaries[0] = start;
        boundaries[k] = end;

        boolean progress = true;
        while (progress) {
            progress = false;
            // Fixed offsets are cheapest, so exhaust them before trying a scan
            for (int i = 0; i < k; i++) {
                var child = children.get(i);
                if (!child.isFixedLength()) {
                    continue;
                }
                int length = child.minLength();
                if (boundaries[i] != -1 && boundaries[i + 1] == -1) {
                    boundaries[i + 1] = newPosition();
                    out.add(new Shift(boundaries[i + 1], boundaries[i], length));
                    progress = true;
                }
                else if (boundaries[i] == -1 && boundaries[i + 1] != -1) {
                    boundaries[i] = newPosition();
                    out.add(new Shift(boundaries[i], boundaries[i + 1], -length));
                    progress = true;
                }
            }
            if (progress) {
                continue;
            }
            for (int i = 0; i < k && !progress; i++) {
                if (boundaries[i] != -1 && boundaries[i + 1] == -1) {
                    // Forwards: children[i] ends where the first char it can't contain occurs, provided what follows
                    // up to the next known boundary can't start with a char children[i] can contain.
                    int right = i + 1;
                    while (boundaries[right] == -1) {
                        right++;
                    }
                    CharSet alphabet = alphabet(children.get(i));
                    if (!first(children.subList(i + 1, right)).intersects(alphabet)) {
                        boundaries[i + 1] = newPosition();
                        out.add(new Scan(boundaries[i + 1], boundaries[i], boundaries[right], alphabet, true));
                        progress = true;
                    }
                }
                else if (boundaries[i] == -1 && boundaries[i + 1] != -1) {
                    // Backwards: children[i] starts after the last char it can't contain, provided what precedes it
                    // back to the previous known boundary can't end with a char children[i] can contain.
                    int left = i - 1;
                    while (boundaries[left] == -1) {
                        left--;
                    }
                    CharSet alphabet = alphabet(children.get(i));
                    if (!last(children.subList(left, i)).intersects(alphabet)) {
                        boundaries[i] = newPosition();
                        out.add(new Scan(boundaries[i], boundaries[i + 1], boundaries[left], alphabet, false));
                        progress = true;
                    }
                }
            }
        }

        for (int i = 0; i < k; i++) {
            if (boundaries[i] != -1 && boundaries[i + 1] != -1) {
                resolve(children.get(i), boundaries[i], boundaries[i + 1], iterated, out);
            }
        }
    }

    private void resolveUnion(Node node, int start, int end, boolean iterated, List<Step> out) {
        if (iterated) {
            return;
        }
        List<Node> alternatives = new ArrayList<>();
        flattenUnion(node, alternatives);
        for (int i = 0; i < alternatives.size(); i++) {
            var alternative = alternatives.get(i);
            if (!containsGroup(alternative)) {
                continue;
            }
            List<Node> others = new ArrayList<>(alternatives);
            others.remove(i);
            Optional<Condition> condition = separatingCondition(alternative, others, start, end);
            if (condition.isPresent()) {
                var body = new ArrayList<Step>();
                resolve(alternative, start, end, false, body);
                out.add(new Branch(condition.get(), body));
            }
        }
    }

    /**
     * @return a condition on the span that holds if and only if the alternative, rather than one of the others,
     * matched it
     */
    private Optional<Condition> separatingCondition(Node alternative, List<Node> others, int start, int end) {
        int min = alternative.minLength();
        int max = alternative.maxLength().orElse(-1);
        boolean lengthSeparates = true;
        for (var other : others) {
            int otherMin = other.minLength();
            int otherMax = other.maxLength().orElse(-1);
            boolean otherBelow = otherMax != -1 && otherMax < min;
            boolean otherAbove = max != -1 && otherMin > max;
            if (!otherBelow && !otherAbove) {
                lengthSeparates = false;
                break;
            }
        }
        if (lengthSeparates) {
            return Optional.of(new LengthBetween(start, end, min, max));
        }

        boolean allNonEmpty = min > 0 && others.stream().allMatch(o -> o.minLength() > 0);
        if (!allNonEmpty) {
            return Optional.empty();
        }
        CharSet first = first(alternative);
        if (others.stream().noneMatch(o -> first(o).intersects(first))) {
            return Optional.of(new CharAt(start, 0, first));
        }
        CharSet last = last(alternative);
        if (others.stream().noneMatch(o -> last(o).intersects(last))) {
            return Optional.of(new CharAt(end, -1, last));
        }
        return Optional.empty();
    }

    private void resolveRepetition(Node body, int min, int max, int start, int end, boolean iterated, List<Step> out) {
        if (max == 0) {
            // The body never matches, so its groups never participate. Within an iteration they keep any capture
            // from an earlier iteration.
            if (!iterated) {
                markUnset(body);
            }
            return;
        }
        if (body.minLength() == 0) {
            // The JDK's handling of empty iterations is not reproduced
            return;
        }
        if (min == 1 && max == 1) {
            resolve(body, start, end, iterated, out);
            return;
        }
        if (min == 0 && iterated) {
            // In an iteration with zero repetitions, the groups keep captures from an earlier iteration
            return;
        }
        List<Step> target = out;
        if (min == 0) {
            var branchBody = new ArrayList<Step>();
            out.add(new Branch(new LengthBetween(start, end, 1, -1), branchBody));
            target = branchBody;
        }
        if (max == 1) {
            resolve(body, start, end, false, target);
            return;
        }

        Integer lastIterationStart = null;
        if (body.isFixedLength()) {
            lastIterationStart = newPosition();
            target.add(new Shift(lastIterationStart, end, -body.minLength()));
        }
        else {
            var children = flattenConcatenation(body);
            if (children.size() > 1) {
                Optional<CharSet> trailingDelimiter = delimiter(children.get(children.size() - 1),
                        children.subList(0, children.size() - 1));
                Optional<CharSet> leadingDelimiter = delimiter(children.get(0), children.subList(1, children.size()));
                if (trailingDelimiter.isPresent()) {
                    // The last iteration starts after the last delimiter before the final char
                    int beforeFinalChar = newPosition();
                    target.add(new Shift(beforeFinalChar, end, -1));
                    lastIterationStart = newPosition();
                    target.add(new Scan(lastIterationStart, beforeFinalChar, start, trailingDelimiter.get().complement(), false));
                }
                else if (leadingDelimiter.isPresent()) {
                    // The last iteration starts at the last delimiter
                    int afterDelimiter = newPosition();
                    target.add(new Scan(afterDelimiter, end, start, leadingDelimiter.get().complement(), false));
                    lastIterationStart = newPosition();
                    target.add(new Shift(lastIterationStart, afterDelimiter, -1));
                }
            }
        }
        if (lastIterationStart != null) {
            resolve(body, lastIterationStart, end, true, target);
        }
        if (target != out && target.isEmpty()) {
            out.remove(out.size() - 1);
        }
    }

    /**
     * @return the chars of node if it always matches a single char from a set that cannot occur in rest
     */
    private Optional<CharSet> delimiter(Node node, List<Node> rest) {
        if (containsGroup(node) || node.minLength() != 1 || !node.isFixedLength()) {
            return Optional.empty();
        }
        CharSet chars = alphabet(node);
        for (var other : rest) {
            if (alphabet(other).intersects(chars)) {
                return Optional.empty();
            }
        }
        return Optional.of(chars);
    }

    private void markUnset(Node node) {
        if (node instanceof Group) {
            resolved[((Group) node).index] = true;
            markUnset(((Group) node).node);
        }
        else if (node instanceof Concatenation) {
            markUnset(((Concatenation) node).head);
            markUnset(((Concatenation) node).tail);
        }
        else if (node instanceof Union) {
            markUnset(((Union) node).left);
            markUnset(((Union) node).right);
        }
        else if (node instanceof Repetition) {
            markUnset(((Repetition) node).node);
        }
        else if (node instanceof CountedRepetition) {
            markUnset(((CountedRepetition) node).node);
        }
    }

    /**
     * Mark the groups whose JDK capture can come from an attempt that did not contribute to the match.
     *
     * <p>The JDK matches a quantified group whose contents are deterministic (see {@link #jdkDeterministic}) with
     * its GroupCurly node, except for '?'. GroupCurly restores the quantified group's own capture when it backs off
     * an iteration or fails, but not the captures of groups nested inside it. Those keep the value from the furthest
     * iteration attempted, even if that iteration was discarded, or the attempt failed at an earlier start index.
     * GroupCurly also sets its own group after the rest of the match succeeds, so within an enclosing repetition the
     * capture from an earlier iteration of the enclosing repetition overwrites the capture from a later one.
     *
     * @param iterated true if node is within a repetition that may iterate more than once
     */
    private static void markLeaky(Node node, boolean inLeakyContext, boolean iterated, boolean[] leaky) {
        if (node instanceof Group) {
            var group = (Group) node;
            if (inLeakyContext) {
                leaky[group.index] = true;
            }
            markLeaky(group.node, inLeakyContext, iterated, leaky);
        }
        else if (node instanceof Concatenation) {
            markLeaky(((Concatenation) node).head, inLeakyContext, iterated, leaky);
            markLeaky(((Concatenation) node).tail, inLeakyContext, iterated, leaky);
        }
        else if (node instanceof Union) {
            markLeaky(((Union) node).left, inLeakyContext, iterated, leaky);
            markLeaky(((Union) node).right, inLeakyContext, iterated, leaky);
        }
        else if (node instanceof Repetition || node instanceof CountedRepetition) {
            Node body;
            boolean nonCapturingGroupBody;
            boolean questionMark;
            int max;
            if (node instanceof Repetition) {
                body = ((Repetition) node).node;
                nonCapturingGroupBody = ((Repetition) node).nonCapturingGroupBody;
                questionMark = false;
                max = -1;
            }
            else {
                body = ((CountedRepetition) node).node;
                nonCapturingGroupBody = ((CountedRepetition) node).nonCapturingGroupBody;
                questionMark = ((CountedRepetition) node).questionMark;
                max = ((CountedRepetition) node).max;
            }
            boolean bodyIterated = iterated || max == -1 || max > 1;
            if (questionMark || !containsGroup(body) || !jdkDeterministic(body)) {
                markLeaky(body, inLeakyContext, bodyIterated, leaky);
            }
            else if (body instanceof Group && !nonCapturingGroupBody) {
                // The quantified group's own capture is only reliable outside other repetitions. The groups inside
                // it are never restored.
                var group = (Group) body;
                if (inLeakyContext || iterated) {
                    leaky[group.index] = true;
                }
                markLeaky(group.node, true, bodyIterated, leaky);
            }
            else {
                markLeaky(body, true, bodyIterated, leaky);
            }
        }
    }

    /**
     * @return whether the JDK considers the node deterministic: it contains no alternation and only quantifiers
     * with a fixed count. Char classes are not alternations.
     */
    private static boolean jdkDeterministic(Node node) {
        if (node instanceof LiteralNode || node instanceof CharRangeNode) {
            return true;
        }
        else if (node instanceof Group) {
            return jdkDeterministic(((Group) node).node);
        }
        else if (node instanceof Concatenation) {
            return jdkDeterministic(((Concatenation) node).head) && jdkDeterministic(((Concatenation) node).tail);
        }
        else if (node instanceof Union) {
            var union = (Union) node;
            // Unions without priority come from char classes and case-insensitive chars
            return !union.withPriority && jdkDeterministic(union.left) && jdkDeterministic(union.right);
        }
        else if (node instanceof CountedRepetition) {
            var cr = (CountedRepetition) node;
            return cr.min == cr.max && !cr.questionMark && jdkDeterministic(cr.node);
        }
        return false;
    }

    /**
     * Remove steps whose results are never used.
     *
     * @param live the positions read after these steps, updated to the positions read by the remaining steps or
     *             after them
     */
    private static List<Step> prune(List<Step> steps, Set<Integer> live) {
        List<Step> kept = new ArrayList<>();
        for (int i = steps.size() - 1; i >= 0; i--) {
            var step = steps.get(i);
            if (step instanceof SetGroup) {
                kept.add(step);
                live.addAll(step.uses());
            }
            else if (step instanceof Shift || step instanceof Scan) {
                int target = step instanceof Shift ? ((Shift) step).target : ((Scan) step).target;
                if (live.remove(target)) {
                    kept.add(step);
                    live.addAll(step.uses());
                }
            }
            else if (step instanceof Branch) {
                var branch = (Branch) step;
                var bodyLive = new HashSet<>(live);
                var body = prune(branch.body, bodyLive);
                if (!body.isEmpty()) {
                    kept.add(new Branch(branch.condition, body));
                    live.addAll(bodyLive);
                    live.addAll(branch.condition.uses());
                }
            }
            else {
                throw new IllegalStateException("Unknown step " + step);
            }
        }
        Collections.reverse(kept);
        return kept;
    }

    private static List<Node> flattenConcatenation(Node node) {
        List<Node> children = new ArrayList<>();
        flattenConcatenation(node, children);
        return children;
    }

    private static void flattenConcatenation(Node node, List<Node> children) {
        if (node instanceof Concatenation) {
            flattenConcatenation(((Concatenation) node).head, children);
            flattenConcatenation(((Concatenation) node).tail, children);
        }
        else {
            children.add(node);
        }
    }

    private static void flattenUnion(Node node, List<Node> alternatives) {
        if (node instanceof Union) {
            flattenUnion(((Union) node).left, alternatives);
            flattenUnion(((Union) node).right, alternatives);
        }
        else {
            alternatives.add(node);
        }
    }

    static boolean containsGroup(Node node) {
        if (node instanceof Group) {
            return true;
        }
        else if (node instanceof Concatenation) {
            return containsGroup(((Concatenation) node).head) || containsGroup(((Concatenation) node).tail);
        }
        else if (node instanceof Union) {
            return containsGroup(((Union) node).left) || containsGroup(((Union) node).right);
        }
        else if (node instanceof Repetition) {
            return containsGroup(((Repetition) node).node);
        }
        else if (node instanceof CountedRepetition) {
            return containsGroup(((CountedRepetition) node).node);
        }
        return false;
    }

    /**
     * @return the chars that can occur anywhere in a string matched by node
     */
    static CharSet alphabet(Node node) {
        if (node instanceof LiteralNode) {
            String literal = ((LiteralNode) node).getLiteral();
            List<CharRange> ranges = new ArrayList<>();
            for (int i = 0; i < literal.length(); i++) {
                ranges.add(CharRange.of(literal.charAt(i), literal.charAt(i)));
            }
            return CharSet.of(ranges);
        }
        else if (node instanceof CharRangeNode) {
            return CharSet.of(((CharRangeNode) node).range());
        }
        else if (node instanceof Group) {
            return alphabet(((Group) node).node);
        }
        else if (node instanceof Concatenation) {
            return alphabet(((Concatenation) node).head).union(alphabet(((Concatenation) node).tail));
        }
        else if (node instanceof Union) {
            return alphabet(((Union) node).left).union(alphabet(((Union) node).right));
        }
        else if (node instanceof Repetition) {
            return alphabet(((Repetition) node).node);
        }
        else if (node instanceof CountedRepetition) {
            var cr = (CountedRepetition) node;
            return cr.max == 0 ? CharSet.EMPTY : alphabet(cr.node);
        }
        throw new IllegalStateException("Unexpected node " + node);
    }

    /**
     * @return the chars that can begin a non-empty string matched by node
     */
    static CharSet first(Node node) {
        return edge(node, true);
    }

    /**
     * @return the chars that can end a non-empty string matched by node
     */
    static CharSet last(Node node) {
        return edge(node, false);
    }

    /**
     * @return the chars that can begin a non-empty string matched by the concatenation of nodes
     */
    private static CharSet first(List<Node> nodes) {
        CharSet chars = CharSet.EMPTY;
        for (var node : nodes) {
            chars = chars.union(first(node));
            if (node.minLength() > 0) {
                break;
            }
        }
        return chars;
    }

    /**
     * @return the chars that can end a non-empty string matched by the concatenation of nodes
     */
    private static CharSet last(List<Node> nodes) {
        CharSet chars = CharSet.EMPTY;
        for (int i = nodes.size() - 1; i >= 0; i--) {
            var node = nodes.get(i);
            chars = chars.union(last(node));
            if (node.minLength() > 0) {
                break;
            }
        }
        return chars;
    }

    private static CharSet edge(Node node, boolean first) {
        if (node instanceof LiteralNode) {
            String literal = ((LiteralNode) node).getLiteral();
            if (literal.isEmpty()) {
                return CharSet.EMPTY;
            }
            return CharSet.ofChar(first ? literal.charAt(0) : literal.charAt(literal.length() - 1));
        }
        else if (node instanceof CharRangeNode) {
            return CharSet.of(((CharRangeNode) node).range());
        }
        else if (node instanceof Group) {
            return edge(((Group) node).node, first);
        }
        else if (node instanceof Concatenation) {
            var c = (Concatenation) node;
            return first ? first(List.of(c.head, c.tail)) : last(List.of(c.head, c.tail));
        }
        else if (node instanceof Union) {
            return edge(((Union) node).left, first).union(edge(((Union) node).right, first));
        }
        else if (node instanceof Repetition) {
            return edge(((Repetition) node).node, first);
        }
        else if (node instanceof CountedRepetition) {
            var cr = (CountedRepetition) node;
            return cr.max == 0 ? CharSet.EMPTY : edge(cr.node, first);
        }
        throw new IllegalStateException("Unexpected node " + node);
    }
}
