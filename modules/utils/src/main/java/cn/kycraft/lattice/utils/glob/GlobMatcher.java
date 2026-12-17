package cn.kycraft.lattice.utils.glob;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Immutable glob-pattern matcher over path segment lists.
 *
 * <p>Patterns are compiled into a prefix tree once and then matched against either a stream of
 * already-known file paths or a lazy directory provider. A {@code **} segment matches across
 * path boundaries, while ordinary segments match a single segment.</p>
 */
public class GlobMatcher {

    protected GlobTreeNode root = new GlobTreeNode();

    /** Creates a matcher from a list of segment-pattern lists. */
    public GlobMatcher(List<List<String>> patterns){
        for (List<String> pattern : patterns) {
            GlobTreeNode current = root;
            for (String part : pattern) {
                current = current.getOrCreateChildren(part);
            }
            current.setTerminator();
        }
    }

    /**
     * Recursively discovers matching paths through lazy directory callbacks.
     *
     * @param listProvider returns child names for the current path
     * @param willNext controls whether traversal may descend further
     * @param next initial traversal flag
     * @param currentNode current pattern-tree node
     * @param currentPath path accumulated so far
     * @return all matching paths
     */
    public List<List<String>> match(
            Function<List<String>, List<String>> listProvider,
            Predicate<List<String>> willNext,
            boolean next,
            GlobTreeNode currentNode,
            LinkedList<String> currentPath
    ){
        List<String> entries = listProvider.apply(currentPath);
        List<List<String>> result = new ArrayList<>();
        if(currentNode.isTerminator()){
            result.add(new ArrayList<>(currentPath));
        }
        if(entries == null || !next)
            return result;
        LinkedList<String> path = new LinkedList<>(currentPath);
        boolean childrenNext = willNext.test(path);
        for (String entry : entries){
            path.addLast(entry);
            List<GlobTreeNode> children = currentNode.test(entry);
            if(children == null || children.isEmpty()){
                path.removeLast();
                continue;
            }
            for (GlobTreeNode child : children) {
                result.addAll(match(listProvider, willNext, childrenNext, child, path));
            }
            path.removeLast();
        }
        return result;
    }

    /** Runs lazy traversal from the root. */
    public List<List<String>> match(Function<List<String>, List<String>> listProvider, Predicate<List<String>> willNext){
        return match(listProvider, willNext, true, root, new LinkedList<>());
    }

    /** Filters a stream of existing paths to those matching this matcher. */
    public List<List<String>> collect(Stream<List<String>> fileEntries) {
        return fileEntries.filter((path)->validate(path, root)).toList();
    }

    /** Validates one path against the prefix tree rooted at {@code node}. */
    public boolean validate(List<String> entry, GlobTreeNode node){
        String currentEntry = entry.get(0);
        List<GlobTreeNode> children = node.test(currentEntry);
        if(children == null || children.isEmpty()){
            return false;
        }
        boolean result = node.isTerminator();
        List<String> nextEntry = entry.subList(1, entry.size());

        if(nextEntry.isEmpty())
            return result || children.stream().anyMatch(GlobTreeNode::isTerminator);

        for (GlobTreeNode child : children) {
            result |= validate(nextEntry, child);
            if(result)
                break;
        }

        return result;
    }

    public static void main(String[] args){
        GlobMatcher matcher = new GlobMatcher(List.of(List.of("a","b","d"), List.of("a","**","d")));

        System.out.println(matcher.collect(Stream.of(
                List.of("a","b","c","d"),
                List.of("a","b","e","f"),
                List.of("b","b","c","d"),
                List.of("b","b","e","d"),
                List.of("a","b","e","d"),
                List.of("a","b","c","d")
        )));
    }
}
