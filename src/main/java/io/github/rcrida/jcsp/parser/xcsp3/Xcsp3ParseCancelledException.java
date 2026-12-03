package io.github.rcrida.jcsp.parser.xcsp3;

import io.github.rcrida.jcsp.control.Cancellation;

/**
 * Thrown by {@link Xcsp3Parser#parse(java.nio.file.Path, Cancellation)}
 * when its {@link Cancellation} is cancelled before the instance is
 * fully read: the parse was abandoned, and says nothing about the instance.
 */
public class Xcsp3ParseCancelledException extends RuntimeException {
    public Xcsp3ParseCancelledException() {
        super("XCSP3 parse cancelled");
    }
}
