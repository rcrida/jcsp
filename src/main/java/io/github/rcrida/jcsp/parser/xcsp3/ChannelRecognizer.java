package io.github.rcrida.jcsp.parser.xcsp3;

import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.nary.PredicateConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.xcsp.common.Types.TypeExpr;
import org.xcsp.common.predicates.XNode;
import org.xcsp.parser.entries.XVariables.XVarInteger;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Recognizes two channel shapes with the same underlying algorithm: a bare {@code eq}/{@code ne}
 * between a plain variable and an arbitrary compound relation (e.g. {@code
 * ne(and(ne(q,x),or(...)),b)}, "{@code b} is the negation of whether {@code q} and {@code x} are a
 * queen's-move apart" -- XCSP3's {@code QueenAttacking} idiom: {@code b[i] != attacks(q,x[i])}),
 * and a literal {@code iff(X,Y)} biconditional (always {@code EQ}-equivalent -- {@code iff} has no
 * "not iff" counterpart the way {@code eq}/{@code ne} are a pair, so {@link Operator#NEQ} never
 * applies to it). Each operand is resolved via {@code dispatch} (the owning {@link
 * Xcsp3CallbackHandler}'s full recognizer chain, recursing into {@code and}/{@code or}/etc. the
 * same way {@link AndRecognizer}/{@link OrRecognizer} already recurse into their own children) or,
 * if that fails, treated as a bare variable.
 * <p>
 * Absorbed a formerly-separate {@code IffRecognizer} class that handled only {@code iff(...)}, with
 * a narrower, corpus-scoped operand resolution (just a binary/ground relation pair, never a bare
 * variable or a full-dispatch compound child). Once this class's own {@code eq}/{@code ne} handling
 * had already been generalized to full dispatch for the {@code QueenAttacking} channel shape above,
 * keeping a second, narrower implementation of the exact same "resolve two operands into
 * indicators, then compare" algorithm just for {@code iff} nodes was pure duplication with no
 * remaining reason to stay narrower -- e.g. {@code iff(eq(x,1),eq(add(y,z),3))} now recognizes via
 * {@link SumOrLinearRecognizer} reached through full dispatch on the right operand, where the old
 * {@code IffRecognizer} declined outright (its own binary/ground pair has no {@code add(...)}
 * case).
 * <p>
 * {@link #resolve} is read-only -- unlike {@link Xcsp3CallbackHandler#resolveVariable}'s own
 * div/mod materialization, it never registers anything against the shared builder -- so both
 * operands are fully resolved (and, critically, confirmed to <em>both</em> succeed) before either
 * one is actually reified into a {@link Variable Variable&lt;Boolean&gt;} indicator via {@link
 * #toIndicator}. Reifying a side eagerly, before knowing whether the other side will also resolve,
 * would leave an orphaned {@code ReifiedConstraint} behind on every declined node whose first
 * operand happens to recognize -- harmless (a fresh, otherwise-unconstrained indicator can't affect
 * the real solution set) but needless, and avoidable simply by deferring the two {@link
 * #toIndicator} calls until after both {@link #resolve} calls have already succeeded.
 * <p>
 * Once both operands resolve to an indicator, the relation between them is exactly a {@link
 * BinaryComparatorConstraint} with {@link Operator#EQ}/{@link Operator#NEQ} -- provided each
 * operand is a truth value. A compound operand must be a relational or logical node ({@link
 * TypeExpr#isPredicateOperator()}); any other declines. {@code dispatch} cannot be asked to tell:
 * {@link TabulationRecognizer} accepts any node, reading an arithmetic one such as {@code
 * mul(x,30)} as "non-zero", so {@code eq(mul(x,30),y)} would otherwise become {@code x != 0 <-> y
 * != 0}. A variable declared wider than {@code {0,1}} is read as {@code iff} reads it, true when
 * non-zero; under {@code eq} it must also be 0 or 1 to equal a truth value, and under {@code ne}
 * any other value satisfies the constraint outright, which an indicator cannot say, so that
 * declines.
 * <p>
 * Registered last in {@link Xcsp3CallbackHandler#recognizeConstraint}'s chain: every earlier
 * recognizer already covers a plain {@code var op var}/{@code var op constant} shape with a
 * tighter, natively-typed constraint (e.g. an integer {@link BinaryComparatorConstraint} rather
 * than this class's boolean-indicator bridging), so the {@code eq}/{@code ne} channel shape is only
 * ever reached once those have all declined -- i.e. when at least one side is a genuinely compound
 * relation. {@code iff} nodes reach this class unconditionally (no other recognizer targets {@code
 * TypeExpr.IFF}). Declining on either side is always safe, just less propagated, falling through to
 * the generic {@link PredicateConstraint} unchanged. The {@code eq}/{@code ne} channel shape is
 * confirmed via the bundled XCSP3 competition corpus ({@code QueenAttacking-06.xml.lzma}, 11
 * occurrences); {@code iff} via {@code Mario-easy-4.xml.lzma}'s {@code iff(eq(s[i],i),eq(g[i],0))}
 * gold-earning rule (13 occurrences), the shape that originally motivated {@code IffRecognizer}.
 */
final class ChannelRecognizer implements ConstraintRecognizer {

    /**
     * A resolved (but not yet reified) channel operand: either a plain variable or a compound
     * relation still awaiting reification via {@link #toIndicator}.
     */
    private sealed interface Operand permits BareVariable, CompoundRelation {
    }

    private record BareVariable(Variable<Integer> variable) implements Operand {
    }

    private record CompoundRelation(Constraint constraint) implements Operand {
    }

    private final Xcsp3CallbackHandler handler;
    private final Function<XNode<XVarInteger>, Optional<Constraint>> dispatch;
    private int channelIndicatorCount;

    ChannelRecognizer(@NonNull Xcsp3CallbackHandler handler,
                       @NonNull Function<XNode<XVarInteger>, Optional<Constraint>> dispatch) {
        this.handler = handler;
        this.dispatch = dispatch;
    }

    @Override
    public Optional<Constraint> recognize(XNode<XVarInteger> tree) {
        Operator operator;
        if (tree.getType() == TypeExpr.IFF) {
            operator = Operator.EQ;
        } else {
            operator = Xcsp3CallbackHandler.intensionRelationalOperator(tree.getType());
            if (operator != Operator.EQ && operator != Operator.NEQ) {
                return Optional.empty();
            }
        }
        if (tree.sons.length != 2) {
            return Optional.empty();
        }
        Optional<Operand> left = resolve(tree.sons[0]);
        if (left.isEmpty()) return Optional.empty();
        Optional<Operand> right = resolve(tree.sons[1]);
        if (right.isEmpty()) return Optional.empty();

        boolean iff = tree.getType() == TypeExpr.IFF;
        List<Variable<Integer>> confined = new ArrayList<>();
        if (!iff) {
            for (Operand operand : List.of(left.get(), right.get())) {
                if (operand instanceof BareVariable(Variable<Integer> v) && !isBoolean(v)) {
                    if (operator == Operator.NEQ) return Optional.empty();
                    confined.add(v);
                }
            }
        }

        Variable<Boolean> leftIndicator = toIndicator(left.get(), "ChanL" + channelIndicatorCount);
        Variable<Boolean> rightIndicator = toIndicator(right.get(), "ChanR" + channelIndicatorCount++);
        return Optional.of(Xcsp3CallbackHandler.confinedToZeroOrOne(
                BinaryRelationRecognizer.binaryRelation(leftIndicator, operator, rightIndicator), confined));
    }

    private Optional<Operand> resolve(XNode<XVarInteger> node) {
        if (node.getType().isPredicateOperator()) {
            return dispatch.apply(node).map(CompoundRelation::new);
        }
        return handler.asVariable(node).map(BareVariable::new);
    }

    private boolean isBoolean(Variable<Integer> variable) {
        return Xcsp3CallbackHandler.isBooleanBounds(handler.boundsOf(variable));
    }

    /**
     * {@code operand}'s truth value. A variable declared {@code {0,1}} shares the handler's memoized
     * indicator, {@code v == 1}; a wider one is true when non-zero, as {@code iff} reads it, which
     * {@link #recognize} also confines to 0 or 1 under {@code eq}.
     */
    private Variable<Boolean> toIndicator(Operand operand, String namePrefix) {
        return switch (operand) {
            case BareVariable(Variable<Integer> v) when isBoolean(v) -> handler.booleanIndicatorFor(v);
            case BareVariable(Variable<Integer> v) -> reified(namePrefix, UnaryComparatorConstraint.of(v, Operator.NEQ, 0));
            case CompoundRelation(Constraint c) -> reified(namePrefix, c);
        };
    }

    private Variable<Boolean> reified(String namePrefix, Constraint relation) {
        return handler.newReifiedIndicator(Xcsp3CallbackHandler.indicatorName(namePrefix, relation), relation);
    }
}
