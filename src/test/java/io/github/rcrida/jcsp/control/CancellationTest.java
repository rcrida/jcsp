package io.github.rcrida.jcsp.control;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CancellationTest {

    @Test
    void cancellationNever_cancelThrowsUnsupportedOperationException() {
        assertThatThrownBy(Cancellation.NEVER::cancel).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void freshCancellation_cancelWorksNormally() {
        var cancellation = new Cancellation();
        assertThat(cancellation.isCancelled()).isFalse();

        cancellation.cancel();

        assertThat(cancellation.isCancelled()).isTrue();
    }
}
