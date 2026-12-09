package io.github.rcrida.jcsp.constraints.nary;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TupleSupportIndexSupportTest {

    /** Tuples 3 (word 0) and 70 (word 1) of a three-word table. */
    private static TupleSupportIndex.Support support() {
        TupleSupportIndex.Support support = new TupleSupportIndex.Support(3);
        support.bits[0] = 1L << 3;
        support.bits[1] = 1L << 6;
        return support;
    }

    @Test
    void meets_findsALiveTupleInAnyWord_andRemembersIt() {
        TupleSupportIndex.Support support = support();
        long[] onlyTuple70 = {0, 1L << 6, 0};

        assertThat(support.meets(onlyTuple70)).isTrue();
        assertThat(support.meets(onlyTuple70)).isTrue();
        assertThat(support.meets(new long[]{1L << 3, 0, 0})).isTrue();
    }

    @Test
    void meets_noLiveTuple_isFalseWhateverTheResidue() {
        TupleSupportIndex.Support support = support();
        support.meets(new long[]{0, 1L << 6, 0});

        assertThat(support.meets(new long[]{1L << 4, 1L << 5, -1L})).isFalse();
    }
}
