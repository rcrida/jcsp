package io.github.rcrida.jcsp.consistency;

import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;

import java.util.Map;

/**
 * The constraint whose propagation, or arc revision, emptied a domain, with {@code domains} as they
 * stood when it ran: the failing step's input, before the wipeout it found. Read only through {@link
 * Map#get}, as a {@link io.github.rcrida.jcsp.constraints.Propagatable} reads its domains, and only
 * while the failure is being handled; the map is the pass's own view, not a copy.
 */
public record Culprit(@NonNull Constraint constraint, @NonNull Map<Variable<?>, Domain<?>> domains) {
}
