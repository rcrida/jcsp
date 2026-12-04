package io.github.rcrida.jcsp.search;

import io.github.rcrida.jcsp.search.DepthFirst.Step;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DepthFirstTest {

    /** A complete binary tree {@code depth} deep below {@code path}, logging each pull and close to {@code events}. */
    private static Stream<Step<String>> tree(String path, int depth, List<String> events) {
        if (depth == 0) {
            return Stream.of(DepthFirst.found(path));
        }
        return Stream.of("0", "1")
                .peek(bit -> events.add("pull " + path + bit))
                .map(bit -> DepthFirst.descend(tree(path + bit, depth - 1, events)
                        .onClose(() -> events.add("close " + path + bit))));
    }

    @Test
    void findsValuesInDepthFirstOrder() {
        assertThat(DepthFirst.flatten(tree("", 3, new ArrayList<>())))
                .containsExactly("000", "001", "010", "011", "100", "101", "110", "111");
    }

    @Test
    void closesAnExhaustedLevelBeforePullingItsNextSibling() {
        List<String> events = new ArrayList<>();
        DepthFirst.flatten(tree("", 2, events)).forEach(value -> events.add("found " + value));
        assertThat(events).containsExactly(
                "pull 0", "pull 00", "found 00", "close 00", "pull 01", "found 01", "close 01", "close 0",
                "pull 1", "pull 10", "found 10", "close 10", "pull 11", "found 11", "close 11", "close 1");
    }

    @Test
    void pullsOnlyAsFarAsTheConsumerAsks() {
        List<String> events = new ArrayList<>();
        assertThat(DepthFirst.flatten(tree("", 3, events)).findFirst()).contains("000");
        assertThat(events).containsExactly("pull 0", "pull 00", "pull 000");
    }

    @Test
    void closingEarlyClosesTheOpenLevelsInnermostFirst() {
        List<String> events = new ArrayList<>();
        try (Stream<String> values = DepthFirst.flatten(tree("", 3, events))) {
            assertThat(values.limit(1)).containsExactly("000");
        }
        assertThat(events).containsSubsequence("close 000", "close 00", "close 0");
        assertThat(events).doesNotContain("pull 1");
    }

    @Test
    void aLevelThatThrowsClosesTheOpenLevelsAndRethrows() {
        List<String> events = new ArrayList<>();
        Stream<Step<String>> failing = Stream.<Step<String>>of(DepthFirst.found("never"))
                .peek(step -> { throw new IllegalStateException("boom"); });
        Stream<Step<String>> root = Stream.of(DepthFirst.descend(
                failing.onClose(() -> events.add("close failing")))).onClose(() -> events.add("close root"));
        assertThatThrownBy(() -> DepthFirst.flatten(root).toList()).hasMessage("boom");
        assertThat(events).containsExactly("close failing", "close root");
    }

    @Test
    void aDescentDeeperThanAThreadStackHolds() {
        int depth = 200_000;
        assertThat(DepthFirst.flatten(chain(depth, 0))).containsExactly(depth);
    }

    private static Stream<Step<Integer>> chain(int depth, int level) {
        return level == depth
                ? Stream.of(DepthFirst.found(level))
                : IntStream.of(level + 1).mapToObj(next -> DepthFirst.descend(chain(depth, next)));
    }
}
