package io.github.rcrida.jcsp.consistency.fixpoint;

import io.github.rcrida.jcsp.constraints.PropagationCost;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PropagationQueueTest {

    @Test
    void pop_isMinusOneWhenNothingIsQueued() {
        assertThat(new PropagationQueue().pop()).isEqualTo(-1);
    }

    @Test
    void pop_takesTheCheapestLevelFirstAndEachLevelInArrivalOrder() {
        var queue = new PropagationQueue();
        queue.push(PropagationCost.QUADRATIC, 1, 10);
        queue.push(PropagationCost.BINARY, 2, 20);
        queue.push(PropagationCost.QUADRATIC, 3, 30);
        queue.push(PropagationCost.UNARY, 4, 40);

        assertThat(drain(queue)).containsExactly("4:40", "2:20", "1:10", "3:30");
    }

    @Test
    void push_growsALevelPastItsCapacityKeepingArrivalOrder() {
        var queue = new PropagationQueue();
        // Move the level's head off zero first, so growing has to unwrap the ring.
        queue.push(PropagationCost.LINEAR, 0, 0);
        queue.pop();
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            queue.push(PropagationCost.LINEAR, 7, i);
            expected.add("7:" + i);
        }
        assertThat(drain(queue)).isEqualTo(expected);
    }

    @Test
    void anEntryCarriesALargeRunAndPositionIntact() {
        var queue = new PropagationQueue();
        queue.push(PropagationCost.CRAZY, Integer.MAX_VALUE, Integer.MAX_VALUE);
        long entry = queue.pop();
        assertThat(PropagationQueue.run(entry)).isEqualTo(Integer.MAX_VALUE);
        assertThat(PropagationQueue.position(entry)).isEqualTo(Integer.MAX_VALUE);
    }

    private static List<String> drain(PropagationQueue queue) {
        List<String> popped = new ArrayList<>();
        for (long entry = queue.pop(); entry >= 0; entry = queue.pop()) {
            popped.add(PropagationQueue.run(entry) + ":" + PropagationQueue.position(entry));
        }
        return popped;
    }
}
