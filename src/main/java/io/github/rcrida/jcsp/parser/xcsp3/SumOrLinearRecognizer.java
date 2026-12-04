package io.github.rcrida.jcsp.parser.xcsp3;

import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.PredicateConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumVariableConstraint;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.NonNull;
import org.xcsp.common.Types.TypeExpr;
import org.xcsp.common.predicates.XNode;
import org.xcsp.parser.entries.XVariables.XVarInteger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Recognizes {@code A op B} where one of {@code A}/{@code B} is {@code add(t1, t2, ..., tn)} and
 * the other is a plain variable or constant -- e.g. {@code eq(add(x,y), z)} or {@code le(add(x,y),
 * 20)} -- routing onto {@link SumVariableConstraint}/{@link SumBoundConstraint} (every term a bare
 * variable) or {@link LinearVariableConstraint}/{@link LinearBoundConstraint} (at least one term
 * weighted) instead of the generic {@link PredicateConstraint}, which has no propagation at all.
 * Each {@code add} term must independently reduce to one or two (variable, coefficient) pairs --
 * see {@link Xcsp3CallbackHandler#foldAddTerm} for the four shapes recognized ({@code var}, {@code
 * mul(var,const)}, {@code neg(var)}, {@code sub(var,var)}; shared with {@link
 * Xcsp3CallbackHandler#addAuxiliary} for the same term-folding needed when {@code add} itself
 * appears as a nested value-producing sub-expression rather than a whole relation's operand) --
 * anything deeper (a nested {@code add} the canonizer didn't already flatten, etc.) declines the
 * whole recognition, always safe, just less propagated, never incorrect, the same contract every
 * recognizer in this package documents. A product of two distinct variables and a constant term
 * decline too, except in the extended instance (see {@link
 * #SumOrLinearRecognizer(Xcsp3CallbackHandler, boolean)}). The choice between the "sum" and "linear" siblings is made
 * once, from every term's own final coefficient after same-variable terms are combined (e.g.
 * {@code add(x,x)} contributes coefficient 2 to {@code x}, {@code sub(x,x)} contributes 0 -- a
 * degenerate but harmless case, not specially rejected) -- {@code SumVariableConstraint}/{@code
 * SumBoundConstraint} only mean what they say when every one of that combined set is exactly
 * {@code 1}.
 * <p>
 * Confirmed empirically against the bundled XCSP3 competition corpus: the {@code var}/{@code
 * mul(var,const)} pair alone recognizes roughly 94% of what previously fell to {@link
 * PredicateConstraint} across several instances entirely (e.g. {@code CostasArray-12.xml.lzma},
 * {@code StillLife-wastage-03.xml.lzma}). {@code neg(var)}/{@code sub(var,var)} terms are not
 * corpus-confirmed the same way -- added because they're both linear (exactly as representable by
 * {@link LinearVariableConstraint}/{@link LinearBoundConstraint} as {@code mul(var,-1)}) and both
 * legal, plausible XCSP3 syntax a real instance could use even though none in the bundled sample
 * corpus happens to, per this project's own "the corpus is examples, not the boundary of what to
 * support" stance. A nested {@code add} genuinely never reaches this method unflattened, confirmed
 * empirically: {@code xcsp3-tools}' canonizer always flattens {@code add(add(x,y),w)} into one
 * three-term {@code add(x,y,w)} before {@code buildCtrIntension} ever sees it, since {@code add} is
 * associative -- so that specific "anything deeper" case is unreachable dead code, not a real gap.
 * <p>
 * Checks {@code add} at both {@code tree.sons[0]} and {@code tree.sons[1]}: {@code xcsp3-tools}'
 * canonizer places the compound {@code add} first against a plain variable/constant target for an
 * originally-written {@code eq}/{@code le}/{@code lt}, the same complexity-based reordering {@link
 * GroundRelationRecognizer}'s own {@code EQ}/{@code NEQ} handling relies on -- but {@code ge}/
 * {@code gt} are always rewritten to {@code le}/{@code lt} with operands <em>swapped</em> (e.g.
 * {@code ge(add(x,y),6)} arrives here as {@code le(6,add(x,y))}), which moves the compound side to
 * {@code sons[1]} regardless of its complexity. Confirmed via a direct probe against a real parsed
 * tree ({@code ge(add(x,y),6)} on small domains produced {@code LE} with {@code son0=LONG,
 * son1=ADD}), meaning a source file using {@code ge}/{@code gt} against an {@code add(...)}
 * operand was previously unrecognized here entirely -- the {@code sons[1]}-as-{@code add} case
 * flips the operator (mirroring {@link ProductRecognizer}'s identical dual-order fix, itself
 * mirroring {@link GroundRelationRecognizer}'s own dual-order handling) since {@code target <op>
 * addResult} is the reverse relation of {@code addResult <op> target}. Only {@code mul(var,
 * constant)}'s own operand order within each term is still checked one way only, not the reverse:
 * confirmed empirically that {@code xcsp3-tools}' canonizer always places a {@code mul} term's
 * variable operand before its constant one regardless of the outer relation's operator -- a
 * defensive reverse-order check there would be permanently dead code.
 * <p>
 * The target side falls back to {@link Xcsp3CallbackHandler#resolveVariable} (materializing a
 * {@code neg}/{@code add}/{@code sub}/{@code div}/{@code mod} auxiliary) once both {@code
 * asVariable} and
 * {@code asConstant} decline -- confirmed via a real corpus probe that this shape is reachable:
 * {@code eq(sub(div(x,2),y),z)} canonicalizes to {@code eq(add(y,z),div(x,2))}, moving the
 * subtracted term across the relation and leaving a genuinely compound target ({@code div(x,2)}),
 * not just a bare variable/constant the narrower pair alone could ever have matched.
 */
final class SumOrLinearRecognizer implements ConstraintRecognizer {

    private final Xcsp3CallbackHandler handler;
    private final boolean extended;

    SumOrLinearRecognizer(@NonNull Xcsp3CallbackHandler handler) {
        this(handler, false);
    }

    /**
     * {@code extended} also accepts {@code mul(var, var)} terms, each folded as a product auxiliary,
     * and constant terms, moved across to a constant target (or dropped when zero against a variable
     * one). Those decompositions propagate more weakly than a table, so the extended instance is
     * registered after {@link TabulationRecognizer}, which keeps first claim on small scopes.
     */
    SumOrLinearRecognizer(@NonNull Xcsp3CallbackHandler handler, boolean extended) {
        this.handler = handler;
        this.extended = extended;
    }

    @Override
    public Optional<Constraint> recognize(XNode<XVarInteger> tree) {
        Operator operator = Xcsp3CallbackHandler.intensionRelationalOperator(tree.getType());
        if (operator == null || tree.sons.length != 2) {
            return Optional.empty();
        }
        Optional<XNode<XVarInteger>[]> left = termsOf(tree.sons[0]);
        if (left.isPresent()) {
            Optional<Constraint> result = recognizeAgainstAdd(left.get(), operator, tree.sons[1]);
            if (result.isPresent()) return result;
        }
        return termsOf(tree.sons[1])
                .flatMap(terms -> recognizeAgainstAdd(terms, Xcsp3CallbackHandler.flip(operator), tree.sons[0]));
    }

    /**
     * The terms of a side that sums: an {@code add}'s sons or, in the extended instance, a lone
     * {@code mul(var,const)} as a one-term sum, so {@code eq(mul(x,30),y)} becomes {@code 30x = y}
     * rather than a predicate over domains too wide to tabulate.
     */
    private Optional<XNode<XVarInteger>[]> termsOf(XNode<XVarInteger> side) {
        if (side.getType() == TypeExpr.ADD) return Optional.of(side.sons);
        if (extended && side.getType() == TypeExpr.MUL && side.sons.length == 2
                && Xcsp3CallbackHandler.asConstant(side.sons[1]).isPresent()) {
            @SuppressWarnings("unchecked")
            XNode<XVarInteger>[] single = new XNode[]{side};
            return Optional.of(single);
        }
        return Optional.empty();
    }

    private Optional<Constraint> recognizeAgainstAdd(
            XNode<XVarInteger>[] terms, Operator operator, XNode<XVarInteger> targetSide) {
        Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
        List<List<Variable<Integer>>> productPairs = extended ? new ArrayList<>() : null;
        int offset = 0;
        for (XNode<XVarInteger> term : terms) {
            Optional<Integer> constantTerm = extended ? Xcsp3CallbackHandler.asConstant(term) : Optional.empty();
            if (constantTerm.isPresent()) {
                offset += constantTerm.get();
            } else if (!handler.foldAddTerm(coefficients, term, productPairs)) {
                return Optional.empty();
            }
        }

        int shift = offset;
        Optional<Integer> targetConstant = Xcsp3CallbackHandler.asConstant(targetSide).map(k -> k - shift);
        if (targetConstant.isEmpty() && offset != 0) {
            return Optional.empty();
        }
        Optional<Variable<Integer>> targetVar = targetConstant.isPresent()
                ? Optional.empty()
                : handler.asVariable(targetSide)
                // Neither a bare variable nor a constant -- e.g. eq(add(y,z),div(x,2)), the shape
                // xcsp3-tools' canonizer produces from eq(sub(div(x,2),y),z) by moving the subtracted
                // term across the relation. resolveVariable materializes a compound target
                // (neg/sub/div/mod) into a real auxiliary variable, so the variable-target siblings
                // still apply -- just with one extra auxiliary instead of the tighter constant-bound form.
                .or(() -> handler.resolveVariable(targetSide));
        if (targetConstant.isEmpty() && targetVar.isEmpty()) {
            return Optional.empty();
        }
        if (productPairs != null) {
            handler.foldProducts(coefficients, productPairs);
        }
        boolean unitCoefficients = coefficients.values().stream().allMatch(c -> c == 1);
        if (targetConstant.isPresent()) {
            return Optional.of(unitCoefficients
                    ? SumBoundConstraint.of(coefficients.keySet(), operator, targetConstant.get())
                    : LinearBoundConstraint.of(coefficients, operator, targetConstant.get()));
        }
        return Optional.of(unitCoefficients
                ? SumVariableConstraint.of(coefficients.keySet(), operator, targetVar.get())
                : LinearVariableConstraint.of(coefficients, operator, targetVar.get()));
    }
}
