package io.github.rcrida.jcsp.parser.xcsp3;

import io.github.rcrida.jcsp.ConstraintSatisfactionProblem;
import io.github.rcrida.jcsp.ConstraintSatisfactionProblem.ConstraintSatisfactionProblemBuilder;
import io.github.rcrida.jcsp.search.Assignment;
import io.github.rcrida.jcsp.assignments.Valuation;
import io.github.rcrida.jcsp.constraints.Constraint;
import io.github.rcrida.jcsp.constraints.Operator;
import io.github.rcrida.jcsp.constraints.Propagatable;
import io.github.rcrida.jcsp.constraints.binary.AbsoluteDifferenceConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryElementConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryPredicateConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryNotEqualsConstraint;
import io.github.rcrida.jcsp.constraints.binary.BinaryOffsetConstraint;
import io.github.rcrida.jcsp.constraints.binary.PowerVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.AbsoluteDifferenceVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.AllDiffConstraint;
import io.github.rcrida.jcsp.constraints.nary.AllEqualConstraint;
import io.github.rcrida.jcsp.constraints.nary.AmongConstraint;
import io.github.rcrida.jcsp.constraints.nary.AmongVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.AndConstraint;
import io.github.rcrida.jcsp.constraints.nary.AtLeastNConstraint;
import io.github.rcrida.jcsp.constraints.nary.Automaton;
import io.github.rcrida.jcsp.constraints.nary.BinPackingConstraint;
import io.github.rcrida.jcsp.constraints.nary.CircuitConstraint;
import io.github.rcrida.jcsp.constraints.nary.SubCircuitConstraint;
import io.github.rcrida.jcsp.constraints.nary.CountConstraint;
import io.github.rcrida.jcsp.constraints.nary.CountVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.CumulativeConstraint;
import io.github.rcrida.jcsp.constraints.nary.CumulativeVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.DiffnVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.DisjunctiveConstraint;
import io.github.rcrida.jcsp.constraints.nary.DistinctVectorsConstraint;
import io.github.rcrida.jcsp.constraints.nary.GlobalCardinalityConstraint;
import io.github.rcrida.jcsp.constraints.nary.GlobalCardinalityVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.InverseConstraint;
import io.github.rcrida.jcsp.constraints.nary.LexConstraint;
import io.github.rcrida.jcsp.constraints.nary.MaxConstraint;
import io.github.rcrida.jcsp.constraints.nary.MaxVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.MinConstraint;
import io.github.rcrida.jcsp.constraints.nary.MinVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryElementConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryConflictTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryStarredTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.NaryTuplesConstraint;
import io.github.rcrida.jcsp.constraints.nary.NotAllEqualConstraint;
import io.github.rcrida.jcsp.constraints.nary.NValueConstraint;
import io.github.rcrida.jcsp.constraints.nary.OrderedConstraint;
import io.github.rcrida.jcsp.constraints.nary.PredicateConstraint;
import io.github.rcrida.jcsp.constraints.nary.ProductVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.RegularConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBooleanBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBooleanVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.LinearVariableConstraint;
import io.github.rcrida.jcsp.constraints.nary.SumBoundConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueConjunctionConstraint;
import io.github.rcrida.jcsp.constraints.nary.ValueDisjunctionConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryComparatorConstraint;
import io.github.rcrida.jcsp.constraints.unary.UnaryPredicateConstraint;
import io.github.rcrida.jcsp.domains.BooleanDomain;
import io.github.rcrida.jcsp.domains.DiscreteDomain;
import io.github.rcrida.jcsp.domains.Domain;
import io.github.rcrida.jcsp.domains.IntRangeDomain;
import io.github.rcrida.jcsp.domains.NumericDiscreteDomain;
import io.github.rcrida.jcsp.solver.optimization.BranchAndBoundSolver;
import io.github.rcrida.jcsp.control.Cancellation;
import io.github.rcrida.jcsp.solver.LinearObjective;
import io.github.rcrida.jcsp.solver.optimization.lp.LpModelBuilder;
import io.github.rcrida.jcsp.solver.propagation.FixpointPropagation;
import io.github.rcrida.jcsp.variables.Variable;
import org.jspecify.annotations.Nullable;
import org.xcsp.common.Condition;
import org.xcsp.common.Constants;
import org.xcsp.common.Condition.ConditionVal;
import org.xcsp.common.Condition.ConditionVar;
import org.xcsp.common.IVar;
import org.xcsp.common.Types.TypeConditionOperatorRel;
import org.xcsp.common.Types.TypeExpr;
import org.xcsp.common.Types.TypeFlag;
import org.xcsp.common.Types.TypeObjective;
import org.xcsp.common.Types.TypeOperatorRel;
import org.xcsp.common.Types.TypeRank;
import org.xcsp.common.Types.TypeReification;
import org.xcsp.common.predicates.XNode;
import org.xcsp.common.predicates.XNodeLeaf;
import org.xcsp.common.predicates.XNodeParent;
import org.xcsp.common.structures.Transition;
import org.xcsp.parser.callbacks.XCallbacks;
import org.xcsp.parser.callbacks.XCallbacks2;
import org.xcsp.parser.entries.XConstraints.XCtr;
import org.xcsp.parser.entries.XConstraints.XReification;
import org.xcsp.parser.entries.XVariables.XVarInteger;
import org.xcsp.parser.entries.XVariables.XVarSymbolic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Drives {@code xcsp3-tools}' SAX-based parser by implementing its {@link XCallbacks2} callback
 * interface, translating each XCSP3 construct directly into calls on a {@link
 * ConstraintSatisfactionProblemBuilder}. Only the MVP subset of constraints documented in
 * {@link Xcsp3Parser} is overridden; any other construct falls through to {@link XCallbacks2}'s
 * own default implementation, which throws a plain {@link RuntimeException} via {@link
 * XCallbacks2#unimplementedCase} -- both paths fail immediately rather than silently producing an
 * under-constrained model. A constraint variant this class does recognise but cannot map onto
 * jcsp's builder API (e.g. a conflict-mode extension table, or a count/element/cumulative
 * condition shaped in a way jcsp has no equivalent for) throws {@link
 * UnsupportedXcsp3ConstraintException} with a specific reason.
 * <p>
 * XCSP3 core is integer-only, so every variable is built as {@code Variable<Integer>}; {@link
 * #boundsByName} additionally tracks each variable's declared bounds so that {@code element}'s
 * index and {@code circuit}'s successor list -- both 0-indexed in jcsp, as XCSP3's default {@code
 * startIndex} is, but not necessarily in a given XCSP3 instance -- can be shifted onto a correctly-bounded auxiliary variable via {@link
 * #shiftVariable}.
 */
final class Xcsp3CallbackHandler implements XCallbacks2 {

    /**
     * Upper bound on a single {@code buildVarInteger(x, min, max)} domain's value count.
     * {@link IntRangeDomain#of} eagerly boxes every value in the range into an array (it isn't a
     * lazy/interval-backed domain), so an unbounded XCSP3 range (legal
     * syntax, e.g. {@code 0..1000000}) would otherwise risk severe slowdown or {@link
     * OutOfMemoryError} purely from parsing, before the solver chain ever runs.
     */
    private static final long MAX_MATERIALIZED_DOMAIN_SIZE = 1_000_000;

    private final XCallbacks.Implem implem = new XCallbacks.Implem(this);
    private final ConstraintSatisfactionProblemBuilder builder = ConstraintSatisfactionProblem.builder();
    private final Map<String, Variable<Integer>> variablesByName = new LinkedHashMap<>();
    private final Map<String, Variable<String>> symbolicVariablesByName = new LinkedHashMap<>();
    private final Map<String, int[]> boundsByName = new LinkedHashMap<>();
    private final Map<Variable<Integer>, DiscreteDomain<Integer>> declaredDomains = new LinkedHashMap<>();
    private final Map<String, Variable<Integer>> shiftedVariables = new LinkedHashMap<>();
    private final Map<String, Variable<Boolean>> booleanIndicators = new LinkedHashMap<>();
    private final Map<Integer, Variable<Integer>> constantVariables = new LinkedHashMap<>();
    private final Map<String, Variable<Integer>> distanceAuxiliaries = new LinkedHashMap<>();
    private final Map<String, DivModAuxiliaries> divModAuxiliaries = new LinkedHashMap<>();
    private final Map<String, Variable<Integer>> negAuxiliaries = new LinkedHashMap<>();
    private final Map<String, Variable<Integer>> subAuxiliaries = new LinkedHashMap<>();
    private final Map<Set<Variable<Integer>>, Variable<Integer>> productAuxiliaries = new LinkedHashMap<>();
    private final Map<String, Variable<Integer>> addAuxiliaries = new LinkedHashMap<>();
    private final Map<String, Variable<Integer>> powerAuxiliaries = new LinkedHashMap<>();
    private final Map<String, Variable<Integer>> linearAuxiliaries = new LinkedHashMap<>();
    private final Map<Set<Variable<Integer>>, List<PendingCount>> pendingSingleValueCounts = new LinkedHashMap<>();
    private @Nullable ToDoubleFunction<Assignment> objective;
    private boolean maximize;
    private @Nullable XReification currentReification;
    private int declaredConstraintCount;
    private int sumTermCount;
    private int extremumCount;

    /**
     * The registered {@code <intension>} pattern-matcher chain, in the exact priority order the
     * hand-written chain this replaced used to try things: {@code dist(...) op dist(...)} first (it
     * needs to add its own auxiliary-linking constraints before returning), then the leaf-relation/
     * {@code and}/{@code or} recognizers, then the remaining product/sum shapes, then {@link
     * ChannelRecognizer} last (a plain {@code var op var}/{@code var op constant} shape always gets
     * a tighter, natively-typed constraint from an earlier recognizer first). See {@link
     * #recognizeConstraint} and {@link ConstraintRecognizer}'s own Javadoc. {@link AndRecognizer}/
     * {@link OrRecognizer}/{@link ChannelRecognizer} recurse into each child via {@code
     * this::recognizeConstraint} -- the same full chain, not a narrower subset -- so a child can be
     * recognized as any registered shape (including a nested {@code iff}, {@code
     * dist(...) op dist(...)}, product, or sum), not just another leaf relation or {@code and}/
     * {@code or}: recognizing a shape is always sound wherever in the tree it occurs, so there's no
     * reason to recurse into a narrower chain than the top-level one. {@code
     * this::recognizeConstraint} is a lazily-bound method reference (captures {@code this}, not a
     * value computed now), so referencing it from a field initializer that runs before {@link
     * #recognizeConstraint} is itself invoked for the first time is not a forward-reference bug.
     * <p>
     * {@link SumOrLinearRecognizer} is a deliberate exception to the "leaf-relation recognizers
     * first" ordering above -- it must run <em>before</em> {@link BinaryRelationRecognizer}/{@link
     * GroundRelationRecognizer}, not after, once {@link #resolveVariable} learned to resolve
     * {@code add(...)} (see {@link #addAuxiliary}): both of those recognizers' own final fallback
     * calls {@code resolveVariable} on whichever side isn't a bare variable/constant, which would
     * otherwise let them "win" an {@code add(...)}-shaped operand first, producing a
     * {@code UnaryComparatorConstraint}/{@code BinaryComparatorConstraint} over a freshly
     * materialized sum auxiliary -- correct, but strictly less tight than the direct {@code
     * SumVariableConstraint}/{@code SumBoundConstraint}/{@code LinearVariableConstraint}/{@code
     * LinearBoundConstraint} {@link SumOrLinearRecognizer} itself would produce for the exact same
     * tree. A real regression caught by this project's own test suite (fourteen {@code
     * Xcsp3ParserTest} failures, e.g. {@code intensionSumUnweighted_constantTarget_routesThroughSumBoundConstraint}
     * suddenly observing a {@code LinearVariableConstraint} instead) the moment {@code add} support
     * was added to {@code resolveVariable} without also reordering this list.
     */
    private final List<ConstraintRecognizer> recognizers = List.of(
            new DistancePairComparisonRecognizer(this),
            new SumOrLinearRecognizer(this),
            new BinaryRelationRecognizer(this),
            new GroundRelationRecognizer(this),
            new InSetRecognizer(this),
            new NaryEqualityRecognizer(this),
            new DistanceOfPairRecognizer(this),
            new OrRecognizer(this, this::recognizeConstraint, true),
            new BooleanProductChannelRecognizer(this),
            new ExtremumRecognizer(this),
            new ProductRecognizer(this),
            new TabulationRecognizer(this),
            new SumOrLinearRecognizer(this, true),
            new ReifiedRelationRecognizer(this, this::recognizeConstraint),
            new AndRecognizer(this::recognizeConstraint),
            new OrRecognizer(this, this::recognizeConstraint, false),
            new RelationSumRecognizer(this, this::recognizeConstraint),
            new ChannelRecognizer(this, this::recognizeConstraint));

    /**
     * Upper bounds on {@code a + b} for each pair of variables some unreified two-variable
     * {@link SumBoundConstraint} caps, recorded as those constraints are added so that
     * {@link #axisCapacity} can consult them. The strip-width idiom {@code le(x[i], sub(W, w[i]))}
     * is the one that matters: it bounds a rectangle's reach <em>jointly</em> at {@code W}, which
     * the two domains' independent maxima cannot express and would overstate.
     */
    private final Map<Set<Variable<?>>, Double> pairSumUpperBounds = new HashMap<>();

    /**
     * A 2D {@code noOverlap} awaiting {@link #flushPendingNoOverlaps}, holding everything its
     * constraints need to be built after the whole instance is parsed -- including the
     * {@link #currentReification} in force when its callback fired, which is out of scope by then.
     */
    private record PendingNoOverlap(String id, @Nullable XReification reification,
                                    List<Variable<? extends Number>> xs, List<Variable<? extends Number>> ys,
                                    List<Variable<? extends Number>> ws, List<Variable<? extends Number>> hs,
                                    XVarInteger[][] origins, XVarInteger[][] lengths) {
    }

    private final List<PendingNoOverlap> pendingNoOverlaps = new ArrayList<>();

    /** Unreified tables, scanned by {@link #taskEnergyFloors} for linked width/height pairs. */
    private final List<NaryTuplesConstraint> unreifiedTables = new ArrayList<>();

    /** Checked once per constraint, per table tuple and per automaton transition, and before the problem is built. */
    private final Cancellation cancellation;

    Xcsp3CallbackHandler() {
        this(Cancellation.NEVER);
    }

    Xcsp3CallbackHandler(Cancellation cancellation) {
        this.cancellation = cancellation;
        // By default xcsp3-tools "recognizes" simple intension/count/sum/etc. shapes and routes
        // them to more specific callbacks (buildCtrPrimitive, buildCtrExactly, buildCtrAmong, ...)
        // instead of the generic ones this class implements. rawParameters() disables that
        // recognition so every constraint always arrives through the one generic callback per
        // constraint type that this class overrides.
        implem.rawParameters();
    }

    @Override
    public XCallbacks.Implem implem() {
        return implem;
    }

    /** Throws {@link Xcsp3ParseCancelledException} once {@link #cancellation} is cancelled. */
    private void checkCancelled() {
        if (cancellation.isCancelled()) {
            throw new Xcsp3ParseCancelledException();
        }
    }

    Xcsp3Instance toInstance() {
        checkCancelled();
        flushPendingSingleValueCounts();
        flushPendingNoOverlaps();
        checkCancelled();
        Set<String> declaredVariableNames = new LinkedHashSet<>(variablesByName.keySet());
        declaredVariableNames.addAll(symbolicVariablesByName.keySet());
        return new Xcsp3Instance(builder.build(), objective, maximize,
                Collections.unmodifiableSet(declaredVariableNames), declaredConstraintCount);
    }

    // ---- Reification ------------------------------------------------------------------------------------------

    /**
     * {@code buildCtrXxx} callbacks only ever receive a constraint's already-unpacked typed
     * parameters (list, condition, ...), never the {@link XCtr} itself -- so this is the only
     * place {@link XCtr#reification} is visible. Stashing it here for the duration of the
     * (possibly deeply-nested, e.g. inside a {@code group}/{@code slide}) dispatch lets the
     * handful of {@code buildCtrXxx} overrides that support reification (currently just {@link
     * #buildCtrIntension} and the coefficient-less {@link #buildCtrSum(String, XVarInteger[],
     * Condition)}) check {@link #currentReification} and route through {@link #addOrReify} instead
     * of adding directly, without every other {@code buildCtrXxx} method needing to know
     * reification exists at all. Also the one place to count XCSP3's own constraint elements
     * ({@link #declaredConstraintCount}, exposed via {@link Xcsp3Instance}): a {@code group}/{@code
     * slide} is already expanded into repeated ordinary constraints by {@code xcsp3-tools}' default
     * {@code loadGroup}/{@code loadSlide} before this method ever sees them (see this class's own
     * top-level Javadoc), so this still counts one XCSP3 constraint per expanded instance, not
     * (undercounting) one per {@code group}/{@code slide} element.
     */
    @Override
    public void loadCtr(XCtr c) {
        checkCancelled();
        declaredConstraintCount++;
        XReification previous = currentReification;
        currentReification = c.reification;
        try {
            XCallbacks2.super.loadCtr(c);
        } finally {
            currentReification = previous;
        }
    }

    /**
     * Adds {@code body} directly when the constraint currently being loaded isn't reified;
     * otherwise wraps it per {@link #currentReification}'s {@link TypeReification}: {@code FULL}
     * ({@code indicator <-> body}) maps onto {@code reifyConstraint}, {@code HALF_FROM} ({@code
     * indicator -> body}) onto {@code impliesConstraint}. {@code HALF_TO} ({@code body ->
     * indicator}) has no jcsp counterpart -- unlike the other two, it isn't a builder method jcsp
     * already has, and encoding it generically would need a way to negate an arbitrary {@link
     * Constraint}, which nothing in this codebase provides -- so it throws rather than silently
     * mapping onto the wrong direction. The {@code TypeReification} switch is written as an
     * expression (yielding which builder call to make) rather than a statement -- like {@link
     * #mapOperator}'s switch, this lets the compiler prove it exhaustive over all three enum
     * constants, so it emits no extra "no match" branch that would otherwise sit permanently
     * uncovered (a bare {@code TypeReification} has no fourth constant to exercise it with).
     */
    private void addOrReify(Constraint body, String id) {
        addOrReify(body, id, currentReification);
    }

    /**
     * Notes {@code body}'s cap on its two variables' sum in {@link #pairSumUpperBounds}, for the
     * shapes that state one unconditionally: a two-variable {@link SumBoundConstraint} under
     * {@link Operator#LEQ} or {@link Operator#EQ}. Only ever called for a constraint added
     * outright -- a reified one may well be false, so its bound holds of nothing.
     */
    /**
     * Notes an unreified table over two or more variables, so {@link #taskEnergyFloors} can read a
     * linked pair's real minimum product off it. Only ever called for a constraint added outright,
     * for the same reason {@link #recordPairSumUpperBound} is.
     */
    private void recordSizeTable(Constraint body) {
        if (body instanceof NaryTuplesConstraint table) unreifiedTables.add(table);
    }

    /**
     * A lower bound on {@code width * height} for each rectangle, read off whichever unreified
     * table lists both variables together -- XCSP3's rotation idiom, whose two tuples
     * {@code (0,a,b)} and {@code (1,b,a)} pin the area at {@code a*b} however the rectangle is
     * turned. The redundant projections would otherwise have to take each rectangle's energy as
     * {@code min(width) * min(height)}, which on {@code StripPacking-C1P1} reports 220 units of
     * load for a strip packed to exactly 400 of 400.
     * <p>
     * Empty when no rectangle has such a table, which leaves the projections on the domain minima
     * they always used.
     */
    private List<Double> taskEnergyFloors(List<Variable<? extends Number>> widths,
                                          List<Variable<? extends Number>> heights) {
        List<Double> floors = new ArrayList<>(widths.size());
        boolean anyFound = false;
        for (int i = 0; i < widths.size(); i++) {
            double floor = 0.0;
            for (NaryTuplesConstraint table : unreifiedTables) {
                Double tableFloor = minimumProduct(table, widths.get(i), heights.get(i));
                if (tableFloor == null) continue;
                floor = Math.max(floor, tableFloor);
                anyFound = true;
            }
            floors.add(floor);
        }
        return anyFound ? floors : List.of();
    }

    /**
     * The smallest {@code width * height} any tuple of {@code table} allows, or {@code null} when
     * the table does not constrain both variables (and so says nothing about their product).
     */
    private static @Nullable Double minimumProduct(NaryTuplesConstraint table,
                                                   Variable<?> width, Variable<?> height) {
        // A table always has at least one tuple (NaryTuplesConstraint#of rejects an empty one), so
        // the loop runs and the result is a real product rather than the initial infinity.
        double smallest = Double.POSITIVE_INFINITY;
        for (Valuation tuple : table.getTuples()) {
            Object w = tuple.getValueOrNull(width);
            Object h = tuple.getValueOrNull(height);
            if (!(w instanceof Number wide) || !(h instanceof Number high)) return null;
            smallest = Math.min(smallest, wide.doubleValue() * high.doubleValue());
        }
        return smallest;
    }

    private void recordPairSumUpperBound(Constraint body) {
        if (!(body instanceof SumBoundConstraint<?> sum) || sum.getVariables().size() != 2) return;
        if (sum.getOperator() != Operator.LEQ && sum.getOperator() != Operator.EQ) return;
        pairSumUpperBounds.merge(Set.copyOf(sum.getVariables()), sum.getBound().doubleValue(), Math::min);
    }

    /**
     * {@link #addOrReify(Constraint, String)} against an explicitly supplied {@code reification}
     * rather than whichever constraint is being loaded right now -- for a constraint posted after
     * its own callback has returned, which is to say {@link #flushPendingNoOverlaps}'s deferred
     * projections, whose originating {@link #currentReification} is long out of scope by then.
     */
    private void addOrReify(Constraint body, String id, @Nullable XReification reification) {
        body = overOneVariable(body);
        if (reification == null) {
            recordPairSumUpperBound(body);
            recordSizeTable(body);
            builder.constraint(body);
            return;
        }
        Variable<Boolean> indicator = booleanIndicatorFor((XVarInteger) reification.var);
        boolean full = switch (reification.type) {
            case FULL -> true;
            case HALF_FROM -> false;
            case HALF_TO -> throw new UnsupportedXcsp3ConstraintException(
                    "hreifiedTo (constraint -> indicator) reification is not supported: " + id);
        };
        if (full) {
            builder.reifyConstraint(indicator, body);
        } else {
            builder.impliesConstraint(indicator, body);
        }
    }

    /**
     * XCSP3-core is integer-only (see this class's own top-level Javadoc), so a reification
     * target -- like every other variable -- was already registered as a plain 0/1 {@code
     * Variable<Integer>} by {@link #buildVarInteger}. {@code reifyConstraint}/{@code
     * impliesConstraint} both require a genuine {@code Variable<Boolean>} indicator, so this
     * bridges the two: one fresh boolean variable per distinct integer variable (memoized, the
     * same pattern {@link #shiftVariable} uses), tied to it via {@code intVar == 1} reified with
     * {@code FULL} semantics -- built directly against the shared {@link #builder} rather than
     * through {@link #addOrReify}, since this bridge is never itself the constraint being loaded.
     */
    private Variable<Boolean> booleanIndicatorFor(XVarInteger intVar) {
        return booleanIndicatorForName(intVar.id());
    }

    /**
     * {@link #booleanIndicatorFor(XVarInteger)}'s sibling for a caller that already holds a
     * resolved {@link Variable} rather than the raw XCSP3 {@code XVarInteger} object -- {@link
     * Variable#getName()} is the same id string {@link #variablesByName} keys on, so this shares
     * the identical memoized {@link #booleanIndicators} entry either way. Package-private: used by
     * {@link ChannelRecognizer} to bridge a bare-variable operand of a {@code eq}/{@code ne}
     * channel into a boolean indicator alongside its other operand's own reified indicator.
     */
    Variable<Boolean> booleanIndicatorFor(Variable<Integer> intVar) {
        return booleanIndicatorForName(intVar.getName());
    }

    private Variable<Boolean> booleanIndicatorForName(String name) {
        return booleanIndicators.computeIfAbsent(name, n -> {
            Variable<Boolean> boolVar = builder.createVariable(n + "$bool", BooleanDomain.INSTANCE);
            builder.reifyConstraint(boolVar, UnaryComparatorConstraint.of(variablesByName.get(n), Operator.EQ, 1));
            return boolVar;
        });
    }

    /**
     * A fresh boolean variable named {@code name}, unconditionally reified against {@code
     * reifiedAgainst} -- built directly against {@link #builder}, since this indicator is never
     * itself the constraint being loaded, only a definitional bridge. Package-private: shared by
     * {@link ChannelRecognizer} (one call per {@code eq}/{@code ne}/{@code iff} operand), {@link
     * OrRecognizer} (one call per disjunct in its N-ary {@code or} fallback), and {@link
     * RelationSumRecognizer} (one call per {@code add} term), each needing exactly this "create and
     * hard-reify" idiom and nothing more -- narrower than exposing {@link #builder} itself.
     */
    Variable<Boolean> newReifiedIndicator(String name, Constraint reifiedAgainst) {
        Variable<Boolean> indicator = builder.createVariable(name, BooleanDomain.INSTANCE);
        builder.reifyConstraint(indicator, reifiedAgainst);
        return indicator;
    }

    // ---- Variables ----------------------------------------------------------------------------

    @Override
    public void buildVarInteger(XVarInteger x, int minValue, int maxValue) {
        long domainSize = (long) maxValue - minValue + 1;
        if (domainSize > MAX_MATERIALIZED_DOMAIN_SIZE) {
            throw new UnsupportedXcsp3ConstraintException(
                    "Domain too large to materialize (" + domainSize + " values, max " + MAX_MATERIALIZED_DOMAIN_SIZE + "): " + x.id());
        }
        registerVariable(x, IntRangeDomain.of(minValue, maxValue), minValue, maxValue);
    }

    @Override
    public void buildVarInteger(XVarInteger x, int[] values) {
        Integer[] boxed = Arrays.stream(values).boxed().toArray(Integer[]::new);
        int min = Arrays.stream(values).min().orElseThrow();
        int max = Arrays.stream(values).max().orElseThrow();
        registerVariable(x, NumericDiscreteDomain.of(boxed), min, max);
    }

    /** {@code domain} is narrowed to {@link DiscreteDomain} rather than {@link Domain} because both
     *  callers build one, and {@link #declaredDomains} needs it enumerable for {@link
     *  TabulationRecognizer}; an {@code instanceof} here would be a permanently-true test. */
    private void registerVariable(XVarInteger x, DiscreteDomain<Integer> domain, int min, int max) {
        Variable<Integer> variable = builder.createVariable(x.id(), domain);
        variablesByName.put(x.id(), variable);
        boundsByName.put(x.id(), new int[]{min, max});
        declaredDomains.put(variable, domain);
    }

    /**
     * A declared variable's own domain as built, or {@code null} for one whose domain isn't
     * enumerable. Package-private for {@link TabulationRecognizer}, which needs the exact value set
     * (not just {@link #boundsByName}'s span) to enumerate a constraint's tuples: a gapped domain
     * would otherwise generate supports for values the variable can never take.
     */
    @Nullable DiscreteDomain<Integer> declaredDomain(Variable<Integer> variable) {
        return declaredDomains.get(variable);
    }

    /** The {@link Variable} a declared XCSP3 name maps to, or {@code null} if it isn't an integer
     *  variable this handler registered. Package-private for {@link TabulationRecognizer}. */
    @Nullable Variable<Integer> variableForName(String name) {
        return variablesByName.get(name);
    }

    /**
     * {@code tree} as a per-assignment predicate, for {@link TabulationRecognizer} to test each
     * candidate tuple against. Deliberately the same {@link IntensionExpressionEvaluator} entry
     * point {@link #genericIntensionConstraint} uses, so a tabulated constraint accepts exactly
     * what the unpropagated fallback would have -- tabulation changes how a constraint propagates,
     * never what it means.
     */
    Predicate<Valuation> intensionPredicate(XNode<XVarInteger> tree) {
        return IntensionExpressionEvaluator.toPredicate(tree, variablesByName);
    }

    // Package-private: BooleanProductChannelRecognizer needs a variable's declared bounds to check
    // for a confirmed {0,1} domain, without exposing the whole boundsByName map. No null check on
    // the lookup: every Variable<Integer> reachable via asVariable() came from variablesByName,
    // which this method always populates in lockstep with boundsByName, so a variable present in
    // one is guaranteed present in the other too.
    int[] boundsOf(Variable<Integer> variable) {
        return boundsByName.get(variable.getName());
    }

    /**
     * Symbolic (string-valued) variables are a separate {@code XVarSymbolic} hierarchy in {@code
     * xcsp3-tools}, parallel to {@code XVarInteger} throughout -- {@link #symbolicVariablesByName}
     * mirrors {@link #variablesByName} rather than trying to unify the two, since every other
     * per-variable map here ({@link #boundsByName}, {@link #shiftedVariables}, etc.) is genuinely
     * integer-specific (bounds, arithmetic shifts) and has no symbolic analogue to share.
     */
    @Override
    public void buildVarSymbolic(XVarSymbolic x, String[] values) {
        Variable<String> variable = builder.createVariable(x.id(), DiscreteDomain.of(values));
        symbolicVariablesByName.put(x.id(), variable);
    }

    private Variable<Integer> variableFor(IVar v) {
        return variablesByName.get(((XVarInteger) v).id());
    }

    private Variable<String> symbolicVariableFor(IVar v) {
        return symbolicVariablesByName.get(((XVarSymbolic) v).id());
    }

    private List<Variable<Integer>> toVariableList(XVarInteger[] list) {
        return Arrays.stream(list).map(this::variableFor).toList();
    }

    private Set<Variable<Integer>> toVariableSet(XVarInteger[] list) {
        return Arrays.stream(list).map(this::variableFor).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Auxiliary variable {@code offset} away from {@code original}, linked via {@link
     * ConstraintSatisfactionProblemBuilder#offsetConstraint}; identity if {@code offset == 0}.
     * Memoized in {@link #shiftedVariables} keyed by the auxiliary variable's own name (already a
     * unique function of {@code original}/{@code offset}), so the same {@code original}/{@code
     * offset} pair -- e.g. an index variable shared by several {@code element} constraints --
     * reuses one auxiliary variable/constraint instead of building a redundant copy per occurrence.
     */
    private Variable<Integer> shiftVariable(XVarInteger original, int offset) {
        Variable<Integer> base = variableFor(original);
        if (offset == 0) return base;
        String shiftedName = original.id() + "$shift" + offset;
        return shiftedVariables.computeIfAbsent(shiftedName, name -> {
            int[] bounds = boundsByName.get(original.id());
            Variable<Integer> shifted = builder.createVariable(name, IntRangeDomain.of(bounds[0] + offset, bounds[1] + offset));
            builder.offsetConstraint(base, offset, Operator.EQ, shifted);
            return shifted;
        });
    }

    private Variable<Integer> zeroBasedIndex(XVarInteger indexVar, int startIndex) {
        return shiftVariable(indexVar, -startIndex);
    }

    /**
     * Fresh singleton-domain variable pinned to {@code value}, for constructs (e.g. {@link
     * #elementResult}) that need a genuine {@code Variable<Integer>} but the source XCSP3 condition
     * is a constant, not a variable reference. Memoized by value, the same pattern {@link
     * #shiftVariable}/{@link #booleanIndicatorFor} use, so repeated occurrences of the same constant
     * share one auxiliary variable instead of building a redundant copy per occurrence. Also
     * registered into {@link #boundsByName} at creation, alongside every genuinely-declared XCSP3
     * variable, so a resolved constant can validly serve as a nested {@code div}/{@code mod}
     * dividend too (see {@link #resolveVariable}) without a null bounds lookup.
     */
    private Variable<Integer> constantVariable(int value) {
        return constantVariables.computeIfAbsent(value, v -> {
            Variable<Integer> constant = builder.createVariable("$const" + v, IntRangeDomain.of(v, v));
            boundsByName.put(constant.getName(), new int[]{v, v});
            return constant;
        });
    }

    /**
     * Fresh variable holding {@code |a - b|}, linked via an unconditional {@link
     * AbsoluteDifferenceVariableConstraint} (added directly against {@link #builder}, the same
     * "definitional, never itself the loaded constraint" treatment {@link #booleanIndicatorFor}
     * gives its own bridge). Memoized by {@code a}/{@code b}'s own name pair, keyed in whichever
     * order they're passed -- no defensive sort-normalization needed, since {@code xcsp3-tools}'
     * canonizer already normalizes a {@code dist(...)} node's two operands into one stable order
     * (confirmed via a real probe: {@code dist(b,a)} always parses identically to {@code
     * dist(a,b)}, by variable id, regardless of declaration or write order), so {@code dist(a,b)}
     * and {@code dist(b,a)} written anywhere in the same instance always reach this method with
     * {@code a}/{@code b} already in the same relative order -- naturally reusing one auxiliary
     * and one link constraint, the same amortization {@link #shiftVariable}/{@link
     * #constantVariable} already give their own repeated-occurrence case. Added specifically for
     * XCSP3's {@code ne(dist(a,b), dist(c,d))} shape, where the same {@code dist(...)}
     * sub-expression commonly recurs across many sibling clauses (e.g. a Costas-array or
     * Golomb-ruler style "every pairwise distance is distinct" encoding). The auxiliary's own
     * domain is seeded as {@code [0, maxDiff]} -- {@code maxDiff} the largest {@code |a - b|}
     * achievable from {@code a}/{@code b}'s own declared bounds -- a safe superset that {@link
     * AbsoluteDifferenceVariableConstraint}'s own propagation narrows further from there.
     * <p>
     * Package-private: called by {@link DistancePairComparisonRecognizer}, the one recognizer that
     * needs to materialize a {@code dist(...)} auxiliary directly (every other {@code dist}-aware
     * recognizer resolves through {@link #resolveVariable} instead).
     */
    Variable<Integer> distanceAuxiliary(Variable<Integer> a, Variable<Integer> b) {
        String key = a.getName() + "$dist$" + b.getName();
        return distanceAuxiliaries.computeIfAbsent(key, name -> {
            int[] aBounds = boundsByName.get(a.getName());
            int[] bBounds = boundsByName.get(b.getName());
            int maxDiff = Math.max(Math.abs(aBounds[1] - bBounds[0]), Math.abs(aBounds[0] - bBounds[1]));
            Variable<Integer> aux = builder.createVariable(name, IntRangeDomain.of(0, maxDiff));
            builder.constraint(AbsoluteDifferenceVariableConstraint.of(a, b, Operator.EQ, aux));
            boundsByName.put(name, new int[]{0, maxDiff});
            return aux;
        });
    }

    private record DivModAuxiliaries(Variable<Integer> quotient, Variable<Integer> remainder) {}

    /**
     * Fresh {@code quotient}/{@code remainder} pair for {@code dividend / divisor} and {@code
     * dividend % divisor}, linked together via a single unconditional {@link
     * LinearVariableConstraint} ({@code divisor*quotient + remainder == dividend}, added directly
     * against {@link #builder} the same "definitional" way {@link #distanceAuxiliary} links its own
     * auxiliary) -- built together rather than independently since one linking constraint pins both
     * at once; building either alone would mean either a duplicated constraint or an
     * under-constrained lone quotient/remainder. Memoized by {@code (dividend, divisor)}, the same
     * {@code computeIfAbsent} pattern {@link #distanceAuxiliary}/{@link #constantVariable} use.
     * <p>
     * Callers (see {@link #resolveVariable}) are responsible for guarding {@code divisor > 0} and
     * {@code dividend}'s own declared min bound {@code >= 0} before calling this method -- Java's
     * {@code /}/{@code %} are truncate-toward-zero, which only coincides with floor-division/true-
     * modulo semantics for non-negative operands, the same "strictly positive mins" convention
     * documented for {@code productConstraint}/{@code divisionConstraint} in this project's
     * top-level documentation. This method does not re-check that guard itself.
     * <p>
     * Both auxiliaries are registered into {@link #boundsByName} at creation (mirroring {@link
     * #constantVariable}), non-negative by construction given the guard above, so a nested {@code
     * div}/{@code mod} of one of these auxiliaries (e.g. a future {@code div(div(x,2),3)}) resolves
     * correctly rather than hitting a null bounds lookup.
     */
    private DivModAuxiliaries divModAuxiliaries(Variable<Integer> dividend, int divisor) {
        String key = dividend.getName() + "$divmod$" + divisor;
        return divModAuxiliaries.computeIfAbsent(key, name -> {
            int[] bounds = boundsByName.get(dividend.getName());
            int quotientLow = bounds[0] / divisor;
            int quotientHigh = bounds[1] / divisor;
            Variable<Integer> quotient = builder.createVariable(name + "$q", IntRangeDomain.of(quotientLow, quotientHigh));
            Variable<Integer> remainder = builder.createVariable(name + "$r", IntRangeDomain.of(0, divisor - 1));
            builder.constraint(LinearVariableConstraint.of(
                    Map.of(quotient, divisor, remainder, 1), Operator.EQ, dividend));
            boundsByName.put(quotient.getName(), new int[]{quotientLow, quotientHigh});
            boundsByName.put(remainder.getName(), new int[]{0, divisor - 1});
            return new DivModAuxiliaries(quotient, remainder);
        });
    }

    private Variable<Integer> divAuxiliary(Variable<Integer> dividend, int divisor) {
        return divModAuxiliaries(dividend, divisor).quotient();
    }

    private Variable<Integer> modAuxiliary(Variable<Integer> dividend, int divisor) {
        return divModAuxiliaries(dividend, divisor).remainder();
    }

    /**
     * Fresh variable holding {@code -operand}, linked via an unconditional {@link
     * LinearVariableConstraint} ({@code -1*operand == aux}, added directly against {@link
     * #builder}, the same "definitional" treatment {@link #distanceAuxiliary}/{@link
     * #divModAuxiliaries} give their own links) -- reusing {@link LinearVariableConstraint} as its
     * own linking constraint the same way {@link #divModAuxiliaries} reuses it for {@code
     * divisor*quotient + remainder == dividend}, rather than needing a dedicated negation
     * constraint class. Memoized by {@code operand}'s own name, the same {@code computeIfAbsent}
     * pattern every other auxiliary factory here uses. Unlike {@link #divModAuxiliaries}, needs no
     * sign guard on {@code operand}'s own bounds -- negation is exact and sign-symmetric for any
     * integer domain, unlike Java's truncating {@code /}/{@code %}.
     */
    private Variable<Integer> negAuxiliary(Variable<Integer> operand) {
        String key = operand.getName() + "$neg";
        return negAuxiliaries.computeIfAbsent(key, name -> {
            int[] bounds = boundsByName.get(operand.getName());
            Variable<Integer> aux = builder.createVariable(name, IntRangeDomain.of(-bounds[1], -bounds[0]));
            builder.constraint(LinearVariableConstraint.of(Map.of(operand, -1), Operator.EQ, aux));
            boundsByName.put(aux.getName(), new int[]{-bounds[1], -bounds[0]});
            return aux;
        });
    }

    /**
     * Fresh variable holding {@code left - right}, linked via an unconditional {@link
     * LinearVariableConstraint} ({@code 1*left + -1*right == aux}) -- the same reuse-as-linking-
     * constraint pattern {@link #negAuxiliary}/{@link #divModAuxiliaries} already use. Unlike {@link
     * #distanceAuxiliary}, {@code sub} isn't symmetric ({@code sub(a,b) != sub(b,a)} in general), so
     * the memoization key encodes operand order rather than normalizing it. Confirmed via a real
     * corpus probe that {@code sub} survives unflattened only when nested inside {@code dist(...)}
     * (e.g. {@code eq(dist(sub(x,y),z),3)}) -- a ground or binary relation's own {@code sub} operand
     * is always algebraically eliminated by {@code xcsp3-tools}' canonizer before any recognizer
     * ever sees it (e.g. {@code eq(sub(x,y),5)} canonicalizes directly to {@code eq(x,add(y,5))}),
     * so this case is reached almost exclusively via {@link DistanceOfPairRecognizer}/{@link
     * DistancePairComparisonRecognizer}.
     */
    private Variable<Integer> subAuxiliary(Variable<Integer> left, Variable<Integer> right) {
        String key = left.getName() + "$sub$" + right.getName();
        return subAuxiliaries.computeIfAbsent(key, name -> {
            int[] leftBounds = boundsByName.get(left.getName());
            int[] rightBounds = boundsByName.get(right.getName());
            int lo = leftBounds[0] - rightBounds[1];
            int hi = leftBounds[1] - rightBounds[0];
            Variable<Integer> aux = builder.createVariable(name, IntRangeDomain.of(lo, hi));
            builder.constraint(LinearVariableConstraint.of(Map.of(left, 1, right, -1), Operator.EQ, aux));
            boundsByName.put(aux.getName(), new int[]{lo, hi});
            return aux;
        });
    }

    /**
     * Folds one {@code add} term into {@code coefficients}, recognizing four shapes: a bare
     * variable (coefficient {@code 1}), {@code mul(var, constant)} (coefficient {@code constant}),
     * {@code neg(var)} (coefficient {@code -1}), and {@code sub(var, var)} (coefficient {@code 1}
     * for the left operand, {@code -1} for the right -- the one shape here contributing to two
     * different variables from a single term). Returns {@code false} (declining the whole caller's
     * own recognition/resolution, per this package's shared recognizer contract) for anything else.
     * Package-private: shared by {@link SumOrLinearRecognizer#recognize} (folding an {@code add}
     * that's already a whole relation's operand) and {@link #addAuxiliary} below (folding an {@code
     * add} appearing as a nested value-producing sub-expression) -- the same term shapes are valid
     * in both contexts, so duplicating this logic per caller would just be two copies to keep in
     * sync.
     */
    boolean foldAddTerm(Map<Variable<Integer>, Integer> coefficients, XNode<XVarInteger> term) {
        return foldAddTerm(coefficients, term, null);
    }

    /**
     * {@link #foldAddTerm(Map, XNode)}, additionally accepting {@code mul(var, var)} over two
     * distinct variables when {@code productPairs} is non-null: the pair is appended there rather
     * than materialized, so a caller that later declines leaves no auxiliary behind. {@link
     * #foldProducts} turns the pairs into coefficients once the caller has committed.
     */
    boolean foldAddTerm(Map<Variable<Integer>, Integer> coefficients, XNode<XVarInteger> term,
                        @Nullable List<List<Variable<Integer>>> productPairs) {
        Optional<Variable<Integer>> bareVar = asVariable(term);
        if (bareVar.isPresent()) {
            coefficients.merge(bareVar.get(), 1, Integer::sum);
            return true;
        }
        if (term.getType() == TypeExpr.MUL && term.sons.length == 2) {
            Optional<Variable<Integer>> mulVar = asVariable(term.sons[0]);
            if (mulVar.isPresent()) {
                Optional<Integer> mulConst = asConstant(term.sons[1]);
                if (mulConst.isPresent()) {
                    coefficients.merge(mulVar.get(), mulConst.get(), Integer::sum);
                    return true;
                }
            }
        }
        if (productPairs != null && term.getType() == TypeExpr.MUL && term.sons.length == 2) {
            // Right first: the canonizer puts a compound factor before a variable, so a variable
            // left of a compound one never arrives here.
            Optional<Variable<Integer>> right = asVariable(term.sons[1]);
            Optional<Variable<Integer>> left = asVariable(term.sons[0]);
            if (right.isPresent() && left.isPresent() && !left.get().equals(right.get())) {
                productPairs.add(List.of(left.get(), right.get()));
                return true;
            }
        }
        if (term.getType() == TypeExpr.NEG && term.sons.length == 1) {
            Optional<Variable<Integer>> negVar = asVariable(term.sons[0]);
            if (negVar.isPresent()) {
                coefficients.merge(negVar.get(), -1, Integer::sum);
                return true;
            }
        }
        if (term.getType() == TypeExpr.SUB && term.sons.length == 2) {
            Optional<Variable<Integer>> subLeft = asVariable(term.sons[0]);
            Optional<Variable<Integer>> subRight = asVariable(term.sons[1]);
            if (subLeft.isPresent() && subRight.isPresent()) {
                coefficients.merge(subLeft.get(), 1, Integer::sum);
                coefficients.merge(subRight.get(), -1, Integer::sum);
                return true;
            }
        }
        return false;
    }

    /**
     * Fresh variable holding {@code add(t1,...,tn)}'s value, linked via an unconditional {@link
     * LinearVariableConstraint} built directly from the folded {@code (variable, coefficient)}
     * pairs {@link #foldAddTerm} produces per term -- the same "definitional" treatment {@link
     * #negAuxiliary}/{@link #subAuxiliary} give their own links, generalized from a fixed one/two
     * variable shape to an arbitrary-arity weighted sum. Declines (returns empty) the same way
     * {@link SumOrLinearRecognizer#recognize} does when any term doesn't reduce to one of {@link
     * #foldAddTerm}'s four recognized shapes. Memoized by the folded coefficient map's own contents
     * (sorted for a stable key), not the original tree shape -- so two syntactically different but
     * semantically identical sums (e.g. {@code add(x,x)} and {@code add(mul(x,2))}) share one
     * auxiliary, the same amortization {@link #distanceAuxiliary}/{@link #constantVariable} already
     * give their own repeated-occurrence case.
     * <p>
     * Added for XCSP3's {@code div(add(...),k)}/{@code mod(add(...),k)} shape (confirmed via a real
     * corpus fallback-histogram scan: {@code eq(mod(add(C[0],l[18],l[18]),10),l[17])} and its {@code
     * div} sibling were the single largest remaining {@link PredicateConstraint} fallback bucket,
     * two-thirds of all residual occurrences across the bundled corpus) -- {@code
     * resolveVariable}'s own {@code div}/{@code mod} case needs its dividend resolved to a single
     * variable first, which an unresolved {@code add(...)} dividend couldn't previously provide.
     * <p>
     * Package-private: called by {@link #resolveVariable} (this class's own caller) and referenced
     * from {@link SumOrLinearRecognizer}'s Javadoc, which folds the identical term shapes for its
     * own, different purpose (an {@code add} that's already a whole relation's operand, not a nested
     * value-producing sub-expression).
     */
    Optional<Variable<Integer>> addAuxiliary(XNodeParent<XVarInteger> addNode) {
        Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
        for (XNode<XVarInteger> term : addNode.sons) {
            if (!foldAddTerm(coefficients, term)) return Optional.empty();
        }
        String key = coefficients.entrySet().stream()
                .map(e -> e.getKey().getName() + "x" + e.getValue())
                .sorted()
                .collect(Collectors.joining("$"));
        return Optional.of(addAuxiliaries.computeIfAbsent(key, name -> {
            int lo = 0, hi = 0;
            for (Map.Entry<Variable<Integer>, Integer> entry : coefficients.entrySet()) {
                int[] bounds = boundsByName.get(entry.getKey().getName());
                int coefficient = entry.getValue();
                int a = bounds[0] * coefficient, b = bounds[1] * coefficient;
                lo += Math.min(a, b);
                hi += Math.max(a, b);
            }
            Variable<Integer> aux = builder.createVariable("$add$" + name, IntRangeDomain.of(lo, hi));
            builder.constraint(LinearVariableConstraint.of(coefficients, Operator.EQ, aux));
            boundsByName.put(aux.getName(), new int[]{lo, hi});
            return aux;
        }));
    }

    /**
     * Recursively resolves an XCSP3 value-producing expression node to a {@link Variable}, the
     * value-producing half of the expression grammar (see {@link #recognizeConstraint} for the
     * relation-producing half). Tries the two leaf cases first (bare variable, constant --
     * {@link #asVariable}/{@link #asConstant} only ever match a leaf, never descending into a
     * compound node), then the four known compound cases: {@code neg} ({@link #negAuxiliary}),
     * {@code add} of any arity ({@link #addAuxiliary}, folding each term via {@link #foldAddTerm}
     * rather than recursing into this method per term -- a term's own coefficient needs folding
     * against same-variable terms elsewhere in the sum, which a plain per-term {@code
     * resolveVariable} call couldn't do), {@code sub} ({@link #subAuxiliary}, resolving <em>both</em>
     * operands recursively via this same method, unlike {@code add}), and {@code div}/{@code mod} by
     * a positive constant divisor ({@link #divAuxiliary}/{@link #modAuxiliary}) -- genuinely
     * recursive throughout (including into {@code add}'s own dividend/operand position), so a nested
     * compound operand like {@code div(add(x,y),2)}, {@code neg(div(x,2))}, or {@code sub(neg(x),y)}
     * resolves correctly, not just one level deep. Declines (returns empty) for anything else, e.g.
     * {@code mul} (not yet supported -- extending to another compound operator is a one-line
     * addition here, mirroring this method's own {@code neg}/{@code sub}/{@code div}/{@code mod}
     * cases and reusing that operator's own existing {@code ...VariableConstraint} sibling as the
     * linking constraint).
     * <p>
     * The divisor guard is checked before recursing into the dividend, not after -- a cheap,
     * side-effect-free check first avoids the common case of an invalid divisor triggering an
     * unnecessary (though harmless -- see below) recursive resolution.
     * <p>
     * Materializes eagerly rather than through a side-effect-free two-phase descriptor: a
     * declined recognition can in principle leave a harmless orphaned auxiliary and linking
     * constraint behind (always satisfiable, memoized so a genuine reuse elsewhere isn't
     * duplicated, never affects the solution set over the real declared variables) -- accepted as
     * simpler than a fully lazy descriptor tree mirroring the recursion at every level, for a
     * benefit with no confirmed real occurrence.
     * <p>
     * Package-private (not {@code private}): {@code !(node instanceof XNodeParent)} being {@code
     * true} here is unreachable through any real, parseable XCSP3 file -- {@link #asVariable}/
     * {@link #asConstant} already intercept the only two leaf types ({@code VAR}/{@code LONG}) an
     * {@code XVarInteger}-typed node ever has, so a leaf reaching this line at all isn't
     * constructible via real parsing. {@code Xcsp3CallbackHandlerTest} exercises this branch
     * directly, the same reasoning {@link #recognizeBooleanProductChannel}'s own comment documents
     * for its sibling unreachable branch.
     */
    Optional<Variable<Integer>> resolveVariable(XNode<XVarInteger> node) {
        Optional<Variable<Integer>> bare = asVariable(node);
        if (bare.isPresent()) return bare;
        Optional<Integer> constant = asConstant(node);
        if (constant.isPresent()) return Optional.of(constantVariable(constant.get()));
        if (!(node instanceof XNodeParent<XVarInteger> parent)) return Optional.empty();
        if (parent.getType() == TypeExpr.NEG && parent.sons.length == 1) {
            return resolveVariable(parent.sons[0]).map(this::negAuxiliary);
        }
        if (parent.getType() == TypeExpr.ADD && parent.sons.length >= 2) {
            return addAuxiliary(parent);
        }
        if (parent.sons.length != 2) return Optional.empty();
        if (parent.getType() == TypeExpr.SUB) {
            Optional<Variable<Integer>> left = resolveVariable(parent.sons[0]);
            if (left.isEmpty()) return Optional.empty();
            Optional<Variable<Integer>> right = resolveVariable(parent.sons[1]);
            if (right.isEmpty()) return Optional.empty();
            return Optional.of(subAuxiliary(left.get(), right.get()));
        }
        boolean isDiv = parent.getType() == TypeExpr.DIV;
        if (!isDiv && parent.getType() != TypeExpr.MOD) return Optional.empty();
        Optional<Integer> divisor = asConstant(parent.sons[1]);
        if (divisor.isEmpty() || divisor.get() <= 0) return Optional.empty();
        Optional<Variable<Integer>> dividend = resolveVariable(parent.sons[0]);
        if (dividend.isEmpty()) return Optional.empty();
        int[] bounds = boundsByName.get(dividend.get().getName());
        if (bounds[0] < 0) return Optional.empty();
        return Optional.of(isDiv
                ? divAuxiliary(dividend.get(), divisor.get())
                : modAuxiliary(dividend.get(), divisor.get()));
    }

    // ---- Operator mapping -----------------------------------------------------------------------

    private static Operator mapOperator(TypeConditionOperatorRel operator) {
        return switch (operator) {
            case LT -> Operator.LT;
            case LE -> Operator.LEQ;
            case GE -> Operator.GEQ;
            case GT -> Operator.GT;
            case NE -> Operator.NEQ;
            case EQ -> Operator.EQ;
        };
    }

    private static Operator mapOrderingOperator(TypeOperatorRel operator) {
        return switch (operator) {
            case LT -> Operator.LT;
            case LE -> Operator.LEQ;
            case GE -> Operator.GEQ;
            case GT -> Operator.GT;
        };
    }

    // ---- intension ------------------------------------------------------------------------------

    /**
     * Tries every registered {@link ConstraintRecognizer} in {@link #recognizers}, in order,
     * routing onto real propagating constraints ({@link BinaryComparatorConstraint}, {@link
     * BinaryOffsetConstraint}, {@link UnaryComparatorConstraint}, {@link
     * AbsoluteDifferenceConstraint}, {@link AndConstraint}, {@link AtLeastNConstraint}, and more)
     * instead of the generic fallback ({@link #genericIntensionConstraint}), which propagates one-
     * and two-variable shapes and refuses wider ones. See {@link ConstraintRecognizer}'s own
     * Javadoc for the registration order and how to extend it.
     */
    Optional<Constraint> recognizeConstraint(XNode<XVarInteger> node) {
        for (ConstraintRecognizer recognizer : recognizers) {
            Optional<Constraint> result = recognizer.recognize(node);
            if (result.isPresent()) return result.map(Xcsp3CallbackHandler::overOneVariable);
        }
        return Optional.empty();
    }

    /**
     * {@code constraint}, unless it is a {@link BinaryConstraint} naming one variable on both
     * sides, such as {@code x = x²} or {@code x < x + 1}: that becomes the unary constraint it
     * amounts to, keeping the values related to themselves. Propagation treats a binary
     * constraint's two sides as independent variables, so it would prune such a relation only
     * weakly; as a unary constraint, node consistency applies it in full before search.
     */
    static Constraint overOneVariable(Constraint constraint) {
        if (constraint instanceof BinaryConstraint<?, ?> binary && binary.getLeft().equals(binary.getRight())) {
            return selfRelation(binary.getLeft(), binary);
        }
        return constraint;
    }

    private static <T> Constraint selfRelation(Variable<T> variable, Constraint relation) {
        return UnaryPredicateConstraint.of(variable,
                (T value) -> relation.isSatisfiedBy(Valuation.of(Map.of(variable, value))));
    }

    @Override
    public void buildCtrIntension(String id, XVarInteger[] list, XNodeParent<XVarInteger> tree) {
        addOrReify(recognizeConstraint(tree).orElseGet(() -> genericIntensionConstraint(id, list, tree)), id);
    }

    // Package-private: derives a fresh boolean indicator's name from an operand constraint's own
    // variable set. Shared by ChannelRecognizer, RelationSumRecognizer, and OrRecognizer, each
    // prefixing with its own per-call counter for uniqueness -- see OrRecognizer's own Javadoc for
    // why a plain operand-derived name alone isn't always unique.
    static String indicatorName(String side, Constraint operand) {
        return operand.getVariables().stream()
                .map(Object::toString)
                .sorted()
                .collect(Collectors.joining("$", "$iff" + side + "$", ""));
    }

    // Package-private: shared by this class's own productOfPair (buildCtrSum's variable-coefficient
    // helper, unrelated to intension recognition, which already has both factors' bounds in hand
    // from its own lo/hi interval-arithmetic computation) and BooleanProductChannelRecognizer
    // (which looks bounds up by Variable via Xcsp3CallbackHandler#boundsOf first).
    static boolean isBooleanBounds(int[] bounds) {
        return bounds[0] == 0 && bounds[1] == 1;
    }

    /**
     * {@code body}, also confining each of {@code variables} to 0 or 1: what equating a variable
     * declared wider with a truth value implies, and which its {@link #booleanIndicatorFor
     * indicator}, {@code v == 1}, does not say on its own.
     */
    static Constraint confinedToZeroOrOne(Constraint body, List<Variable<Integer>> variables) {
        if (variables.isEmpty()) return body;
        Set<Constraint> conjuncts = new LinkedHashSet<>();
        for (Variable<Integer> v : variables) {
            conjuncts.add(UnaryComparatorConstraint.of(v, Operator.GEQ, 0));
            conjuncts.add(UnaryComparatorConstraint.of(v, Operator.LEQ, 1));
        }
        conjuncts.add(body);
        return AndConstraint.of(conjuncts);
    }

    // Package-private: the operator set a bare intension literal (eq/ne/le/lt against a constant or
    // another variable) may use -- ge/gt are excluded since xcsp3-tools' canonizer always rewrites
    // them into le/lt first. Shared by GroundRelationRecognizer and OrRecognizer's own literal
    // recognition.
    static final Set<Operator> LITERAL_OPERATORS =
            EnumSet.of(Operator.EQ, Operator.NEQ, Operator.LEQ, Operator.LT);

    /**
     * Symbolic (string-valued) intension has no arithmetic to speak of -- {@code eq}/{@code ne}
     * between two operands is the only shape XCSP3-core symbolic instances actually need (no
     * {@code and}/{@code or}/nesting attempted here, since none is confirmed needed by any bundled
     * instance and {@link IntensionExpressionEvaluator}'s whole design is built around {@code long}
     * arithmetic, not reusable for strings without a genuinely separate evaluator). Each operand is
     * either a variable ({@link TypeExpr#VAR}) or a symbolic constant ({@link TypeExpr#SYMBOL});
     * routes to {@link BinaryComparatorConstraint}/{@link BinaryNotEqualsConstraint} for
     * variable-vs-variable, {@link UnaryComparatorConstraint} (with {@link Operator#EQ}/{@link
     * Operator#NEQ}) for variable-vs-constant (either operand order). Reification is never actually reachable here
     * despite the {@link #addOrReify} call below -- confirmed empirically -- since {@code
     * xcsp3-tools}' own {@code loadCtr} dispatch table has no entry routing a reified symbolic
     * {@code intension}/{@code allDifferent} to any {@code buildCtrXxx(XVarSymbolic...)} overload at
     * all; it throws its own raw {@code RuntimeException} (the same {@code unimplementedCase} path
     * {@code completelyUnrecognisedConstruct_throwsRuntimeException} documents) before this method
     * is ever entered, a library-level gap rather than one fixable in this class.
     */
    @Override
    public void buildCtrIntension(String id, XVarSymbolic[] list, XNodeParent<XVarSymbolic> tree) {
        if ((tree.getType() != TypeExpr.EQ && tree.getType() != TypeExpr.NE) || tree.sons.length != 2) {
            throw new UnsupportedXcsp3ConstraintException("Unsupported symbolic intension shape: " + id);
        }
        boolean eq = tree.getType() == TypeExpr.EQ;
        Object left = symbolicOperand(tree.sons[0], id);
        Object right = symbolicOperand(tree.sons[1], id);
        // symbolicOperand's own contract is exhaustive -- left/right are always exactly one of
        // Variable<?> or String, never anything else -- so once "left is a variable" is settled,
        // right's kind follows deterministically; testing right/left's kind again inside a compound
        // `&&` condition here (as an earlier version did) leaves one of the four resulting branches
        // permanently dead, since that combination can never actually occur.
        if (left instanceof Variable<?> leftVar) {
            if (right instanceof Variable<?> rightVar) {
                addOrReify(eq
                        ? BinaryComparatorConstraint.of((Variable<String>) leftVar, Operator.EQ, (Variable<String>) rightVar)
                        : BinaryNotEqualsConstraint.of((Variable<String>) leftVar, (Variable<String>) rightVar), id);
            } else {
                String rightVal = (String) right;
                addOrReify(UnaryComparatorConstraint.of(
                        (Variable<String>) leftVar, eq ? Operator.EQ : Operator.NEQ, rightVal), id);
            }
        } else if (right instanceof Variable<?> rightVar) {
            String leftVal = (String) left;
            addOrReify(UnaryComparatorConstraint.of(
                    (Variable<String>) rightVar, eq ? Operator.EQ : Operator.NEQ, leftVal), id);
        } else {
            throw new UnsupportedXcsp3ConstraintException("Symbolic intension requires at least one variable operand: " + id);
        }
    }

    @SuppressWarnings("unchecked")
    private Object symbolicOperand(XNode<XVarSymbolic> node, String id) {
        if (node instanceof XNodeLeaf<XVarSymbolic> leaf) {
            if (leaf.getType() == TypeExpr.VAR) return symbolicVariableFor((XVarSymbolic) leaf.value);
            if (leaf.getType() == TypeExpr.SYMBOL) return (String) leaf.value;
        }
        throw new UnsupportedXcsp3ConstraintException("Unsupported symbolic intension operand: " + id);
    }

    /**
     * The constraint for an intension no recognizer matched, keyed on its distinct variables. One
     * variable becomes a {@link UnaryPredicateConstraint}, which {@link
     * io.github.rcrida.jcsp.consistency.node.NodeConsistency} filters completely before search. Two
     * become a {@link BinaryPredicateConstraint}, which arc consistency revises. Three or more
     * throw: an opaque n-ary check prunes nothing until every variable is assigned, so the shape
     * needs a recognizer instead.
     */
    private Constraint genericIntensionConstraint(String id, XVarInteger[] list, XNodeParent<XVarInteger> tree) {
        List<Variable<Integer>> variables = List.copyOf(toVariableSet(list));
        if (variables.size() > 2) {
            throw new UnsupportedXcsp3ConstraintException(
                    "No recognizer for intension over " + variables.size() + " variables: " + id + " " + tree);
        }
        Predicate<Valuation> predicate = IntensionExpressionEvaluator.toPredicate(tree, variablesByName);
        Variable<Integer> first = variables.get(0);
        if (variables.size() == 1) {
            return UnaryPredicateConstraint.of(first,
                    (Integer value) -> predicate.test(Valuation.of(Map.of(first, value))));
        }
        Variable<Integer> second = variables.get(1);
        return BinaryPredicateConstraint.of(first, second,
                (Integer l, Integer r) -> predicate.test(Valuation.of(Map.of(first, l, second, r))));
    }

    // Package-private (not private): TypeExpr.GE/GT never reach here through any real XCSP3
    // intension tree -- xcsp3-tools' own canonizer always rewrites a top-level ge/gt into le/lt
    // with swapped operands first (same reason IntensionExpressionEvaluator's own GE/GT
    // applyOperator cases need direct construction in IntensionExpressionEvaluatorTest) -- so
    // Xcsp3CallbackHandlerTest exercises those two arms (and flip's GEQ arm below, which depends
    // on GE reaching intensionRelationalOperator in the first place) directly.
    static @Nullable Operator intensionRelationalOperator(TypeExpr type) {
        return switch (type) {
            case EQ -> Operator.EQ;
            case NE -> Operator.NEQ;
            case LT -> Operator.LT;
            case LE -> Operator.LEQ;
            case GE -> Operator.GEQ;
            case GT -> Operator.GT;
            default -> null;
        };
    }

    // The EQ/NEQ arm is also unreachable through real parsing, for a different reason than GE/GT
    // above: xcsp3-tools' canonizer reorders eq/ne's own two operands into a fixed canonical
    // order -- confirmed empirically to always place a compound sub-expression (e.g. add(x,3))
    // before a bare variable, regardless of which order the original XML used -- so
    // BinaryRelationRecognizer's leftVar-present branch (the only branch that calls flip) never
    // fires when operator is EQ/NEQ; the rightVar-present branch handles that shape directly with
    // no flip needed. Xcsp3CallbackHandlerTest exercises this arm directly for the same reason it
    // exercises the GEQ/GT arms above.
    static Operator flip(Operator operator) {
        return switch (operator) {
            case LT -> Operator.GT;
            case GT -> Operator.LT;
            case LEQ -> Operator.GEQ;
            case GEQ -> Operator.LEQ;
            case EQ, NEQ -> operator;
        };
    }

    // Package-private (not private): BinaryRelationRecognizer, a separate top-level class, needs to
    // call variable()/offset() on the Optional<VariablePlusConstant> asVariablePlusConstant returns
    // -- a private nested record is only accessible within Xcsp3CallbackHandler's own nest, not
    // from another top-level class in the same package, even via inferred generics.
    record VariablePlusConstant(Variable<Integer> variable, int offset) {}

    /**
     * Matches a two-term {@code add(var, constant)}. Only this operand order needs checking --
     * confirmed empirically, not just assumed, that {@code xcsp3-tools}' own canonizer always
     * normalizes a two-term {@code add} to put any constant operand last, universally, regardless
     * of how the original XML wrote it (e.g. {@code add(3,x)}) or what the non-constant operand is
     * (a plain variable or a deeper expression like {@code mul(x,2)}); a hand-authored {@code
     * add(constant, var)} never survives to reach this method as written. An earlier version of
     * this method also checked the reverse order defensively -- removed once real XCSP3 fixtures
     * proved it permanently unreachable, per this codebase's general preference for trusting a
     * confirmed framework guarantee over defending against a case that can't occur.
     * <p>
     * Package-private: called by {@link BinaryRelationRecognizer}, the sole recognizer that needs
     * this specific {@code var+const} shape (every other recognizer in this package resolves a
     * compound operand through {@link #resolveVariable} instead).
     */
    Optional<VariablePlusConstant> asVariablePlusConstant(XNode<XVarInteger> node) {
        if (node.getType() != TypeExpr.ADD || node.sons.length != 2) return Optional.empty();
        return combineVariablePlusConstant(asVariable(node.sons[0]), asConstant(node.sons[1]));
    }

    /**
     * The node-independent half of {@link #asVariablePlusConstant}: given the already-resolved
     * operand/constant, decides whether both are present. Extracted specifically so the {@code
     * variable present, constant absent} combination -- e.g. {@code add(x,y)}, two bare variables,
     * no constant term -- can be unit-tested directly against plain {@link Optional} values, since
     * it's no longer reachable through {@link #asVariablePlusConstant}'s own real-parsing entry
     * point at all: once {@link SumOrLinearRecognizer} started running before {@link
     * BinaryRelationRecognizer} (see this class's own {@code recognizers} field Javadoc), it always
     * intercepts a two-bare-variable {@code add(...)} against a bare-variable target first (its own
     * target resolution succeeds trivially via {@link #asVariable} for exactly the same target shape
     * {@link BinaryRelationRecognizer} would need), so {@link BinaryRelationRecognizer} never gets a
     * chance to ask this combination in practice any more -- a real, confirmed reachability change
     * (not a hypothetical one), the same kind of coverage-gated exception documented for other
     * provably-rare branches in this codebase, solved the same way: extract, then unit-test directly
     * rather than fighting to construct an artificial real-parsing repro (which here would need a
     * genuine {@code org.xcsp.parser.entries.XVariables$XVarInteger}, whose own constructor is
     * {@code protected} and unavailable outside its package).
     */
    static Optional<VariablePlusConstant> combineVariablePlusConstant(
            Optional<Variable<Integer>> variable, Optional<Integer> constant) {
        if (variable.isPresent() && constant.isPresent()) {
            return Optional.of(new VariablePlusConstant(variable.get(), constant.get()));
        }
        return Optional.empty();
    }

    // Package-private: the leaf-matching half of the expression grammar (a plain variable
    // reference), shared by every registered ConstraintRecognizer. asConstant (below) is its
    // constant-leaf sibling.
    Optional<Variable<Integer>> asVariable(XNode<XVarInteger> node) {
        if (node instanceof XNodeLeaf<XVarInteger> leaf && leaf.getType() == TypeExpr.VAR) {
            return Optional.of(variablesByName.get(((XVarInteger) leaf.value).id()));
        }
        return Optional.empty();
    }

    static Optional<Integer> asConstant(XNode<XVarInteger> node) {
        if (node instanceof XNodeLeaf<XVarInteger> leaf && leaf.getType() == TypeExpr.LONG) {
            return Optional.of(((Long) leaf.value).intValue());
        }
        return Optional.empty();
    }

    // ---- clause ---------------------------------------------------------------------------------

    /**
     * A plain SAT clause: {@code OR(pos) OR OR(NOT neg)}. Builds a {@link
     * ValueDisjunctionConstraint} directly over each literal's own underlying {@code
     * Variable<Integer>} -- target {@code 1} for a positive literal, {@code 0} for a negative one
     * -- rather than bridging each literal through its own boolean indicator variable and
     * reification constraint the way this used to work; see {@link ValueDisjunctionConstraint}'s
     * own Javadoc for why. {@link ValueDisjunctionConstraint} is a registered {@link
     * Propagatable} (unlike {@link PredicateConstraint}, checked
     * only once every variable is assigned), so once every literal but one has been excluded it
     * forces the last remaining one -- real unit propagation, not just a satisfaction check.
     * <p>
     * A variable referenced by both a positive and a negative literal in the same clause is a
     * tautology (its domain is exactly {@code {0, 1}}, so one of the two literals is always true)
     * -- {@link Map#put} can only hold one target per key, so this is detected explicitly up front
     * and routed to a vacuously-true {@link AndConstraint} of no conjuncts, rather than silently
     * collapsing to whichever literal happened to be inserted last (which would incorrectly turn an
     * unconstrained clause into a hard requirement on one specific literal). Not observed in any
     * bundled competition instance, but a real generator's output isn't guaranteed to exclude it.
     */
    @Override
    public void buildCtrClause(String id, XVarInteger[] pos, XVarInteger[] neg) {
        Set<String> posIds = Arrays.stream(pos).map(XVarInteger::id).collect(Collectors.toSet());
        boolean tautology = Arrays.stream(neg).anyMatch(v -> posIds.contains(v.id()));
        if (tautology) {
            addOrReify(AndConstraint.of(Set.of()), id);
            return;
        }
        Map<Variable<Integer>, Integer> literals = new LinkedHashMap<>();
        for (XVarInteger v : pos) literals.put(variableFor(v), 1);
        for (XVarInteger v : neg) literals.put(variableFor(v), 0);
        addOrReify(ValueDisjunctionConstraint.of(literals), id);
    }

    // ---- extension (table) ------------------------------------------------------------------------

    /**
     * {@link TypeFlag#STARRED_TUPLES} (a {@code *} entry in {@code <supports>}/{@code <conflicts>},
     * surfaced here as {@code tuple[i] == Constants#STAR_INT}) routes to {@link
     * NaryStarredTuplesConstraint} rather than being rejected or expanded: a real competition
     * instance ({@code PrizeCollecting-15-3-5-0.xml.lzma}) uses a starred table to link a
     * 15-element successor array to a 15-element position array with only 2-3 of 16 columns ever
     * concrete per row, which a cross-product expansion into plain {@link NaryTuplesConstraint}
     * tuples could never materialise -- only supported for {@code positive}, since {@link
     * NaryConflictTuplesConstraint}'s own counting argument (see its class Javadoc) assumes each
     * listed conflict is one concrete combination, not a star-weighted group of many; combining the
     * two isn't attempted here. {@code positive=false} (with no stars) routes to {@link
     * NaryConflictTuplesConstraint} instead of the old blanket rejection -- confirmed via a second
     * real competition instance ({@code driverlogw-09.xml.lzma}, 1300+ binary conflict tables).
     * {@link TypeFlag#SMART_TUPLES} (arbitrary expressions in place of literal values) remains
     * rejected in every case -- unlike a plain wildcard, an expression cell isn't representable by
     * the {@code int[]}/{@code int[][]} this class works with at all.
     */
    @Override
    public void buildCtrExtension(String id, XVarInteger[] list, int[][] tuples, boolean positive, Set<TypeFlag> flags) {
        if (flags.contains(TypeFlag.SMART_TUPLES)) {
            throw new UnsupportedXcsp3ConstraintException("Smart extension tuples are not supported: " + id);
        }
        List<Variable<Integer>> vars = toVariableList(list);
        if (flags.contains(TypeFlag.STARRED_TUPLES)) {
            if (!positive) {
                throw new UnsupportedXcsp3ConstraintException("Starred negative (conflict) extension tuples are not supported: " + id);
            }
            Set<Map<Variable<?>, Object>> starredTuples = new LinkedHashSet<>();
            for (int[] tuple : tuples) {
                checkCancelled();
                // Only the non-starred cells: a wide table can star nearly every cell.
                Map<Variable<?>, Object> tupleValues = new LinkedHashMap<>();
                for (int i = 0; i < vars.size(); i++) {
                    if (tuple[i] != Constants.STAR_INT) tupleValues.put(vars.get(i), tuple[i]);
                }
                starredTuples.add(tupleValues);
            }
            addOrReify(NaryStarredTuplesConstraint.of(vars, starredTuples), id);
            return;
        }
        Set<Valuation> valuations = LinkedHashSet.newLinkedHashSet(tuples.length);
        // One map refilled per tuple: Valuation.of copies it.
        Map<Variable<Integer>, Integer> tupleValues = new LinkedHashMap<>();
        for (int[] tuple : tuples) {
            checkCancelled();
            tupleValues.clear();
            for (int i = 0; i < vars.size(); i++) {
                tupleValues.put(vars.get(i), tuple[i]);
            }
            valuations.add(Valuation.of(tupleValues));
        }
        addOrReify(positive ? NaryTuplesConstraint.of(valuations) : NaryConflictTuplesConstraint.of(valuations), id);
    }

    /**
     * The unary form of {@code extension}: a single variable restricted to (or, when {@code
     * !positive}, excluded from) a fixed list of integer values -- functionally a value-membership
     * predicate rather than a tuple table, so it maps onto {@link UnaryPredicateConstraint} rather
     * than {@link NaryTuplesConstraint}. Deliberately {@link UnaryPredicateConstraint}, not the
     * n-ary {@link PredicateConstraint} {@link #buildCtrIntension} falls back to: a genuine {@link
     * io.github.rcrida.jcsp.constraints.unary.UnaryConstraint} is eligible for {@link
     * io.github.rcrida.jcsp.consistency.node.NodeConsistency}'s domain-pruning preprocessing pass,
     * where {@link PredicateConstraint} (an ordinary {@code NaryConstraint} even with one variable)
     * is not -- it would only ever be checked once the variable is fully assigned.
     */
    @Override
    public void buildCtrExtension(String id, XVarInteger x, int[] values, boolean positive, Set<TypeFlag> flags) {
        requireNoUnsupportedFlags(flags, id);
        Variable<Integer> variable = variableFor(x);
        Set<Integer> valueSet = Arrays.stream(values).boxed().collect(Collectors.toCollection(LinkedHashSet::new));
        addOrReify(UnaryPredicateConstraint.of(variable, (Integer value) -> valueSet.contains(value) == positive), id);
    }

    /**
     * Used only by the unary form of {@code extension} (below): rejects {@link
     * TypeFlag#STARRED_TUPLES} (wildcard "don't care" entries) and {@link TypeFlag#SMART_TUPLES}
     * (arbitrary expressions in place of literal values). Unlike the n-ary form above, a starred
     * unary value list has no other columns for a wildcard to leave unconstrained -- an entry that
     * doesn't narrow the one variable at all wouldn't be a meaningful constraint -- so there's no
     * analogous case to support here. {@link TypeFlag#UNCLEAN_TUPLES} is deliberately allowed
     * through unchecked: it only records that the original XML used compact notation (e.g. a
     * {@code 0..4} range) for the value/tuple list -- {@code xcsp3-tools} has already expanded that
     * into a plain, fully-materialized array by the time it reaches {@code buildCtrExtension}, so
     * there is nothing left here to reject. Package-private (not private) so {@code
     * Xcsp3CallbackHandlerTest} can exercise the {@link TypeFlag#SMART_TUPLES} branch directly --
     * real "smart" tuple syntax is obscure enough that no hand-authored XCSP3 fixture in {@code
     * Xcsp3ParserTest} exercises it, the same reasoning {@link #applySumCondition}'s own comment
     * gives for its package-private visibility.
     */
    static void requireNoUnsupportedFlags(Set<TypeFlag> flags, String id) {
        if (flags.contains(TypeFlag.STARRED_TUPLES) || flags.contains(TypeFlag.SMART_TUPLES)) {
            throw new UnsupportedXcsp3ConstraintException("Starred/smart extension tuples are not supported: " + id);
        }
    }

    // ---- allDifferent -----------------------------------------------------------------------------

    @Override
    public void buildCtrAllDifferent(String id, XVarInteger[] list) {
        addOrReify(AllDiffConstraint.builder().variables(toVariableSet(list)).build(), id);
    }

    /** {@link AllDiffConstraint} is already generic over its value type, so the symbolic case needs no separate class. */
    @Override
    public void buildCtrAllDifferent(String id, XVarSymbolic[] list) {
        Set<Variable<String>> vars = Arrays.stream(list).map(this::symbolicVariableFor)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        addOrReify(AllDiffConstraint.builder().variables(vars).build(), id);
    }

    /**
     * Every row and every column of {@code matrix} is all-different (the standard Latin-square
     * encoding) -- {@code matrix.length + matrix[0].length} separate {@link AllDiffConstraint}s, one
     * per row plus one per column. Unreified, these are added directly as top-level constraints
     * rather than through {@link #addOrReify}: each stays its own entry the shared per-CSP
     * propagation fixpoint (see {@link FixpointPropagation#PROPAGATORS})
     * can re-run independently, rather than all being nested inside one {@link AndConstraint} whose
     * own internal fixpoint (see that class's Javadoc) would re-propagate every row/column together
     * on every visit instead of just the ones actually affected. Reified, "the whole matrix is
     * all-different" genuinely needs one {@link Constraint} object standing for the conjunction of
     * all of them, so that case builds each {@link AllDiffConstraint} standalone (via {@link
     * AllDiffConstraint#builder}, not {@link #builder}'s {@code allDiffConstraint} convenience method,
     * since none of them are added directly) and wraps the set in an {@link AndConstraint} before
     * routing through {@link #addOrReify}. {@code HALF_TO} reification remains unsupported regardless
     * (see {@link #addOrReify}'s own Javadoc): that needs negating the whole conjunction, which {@link
     * AndConstraint} deliberately doesn't provide.
     */
    @Override
    public void buildCtrAllDifferentMatrix(String id, XVarInteger[][] matrix) {
        if (currentReification == null) {
            for (XVarInteger[] row : matrix) {
                builder.allDiffConstraint(toVariableSet(row));
            }
            for (int col = 0; col < matrix[0].length; col++) {
                builder.allDiffConstraint(allDifferentMatrixColumn(matrix, col));
            }
            return;
        }
        Set<Constraint> conjuncts = new LinkedHashSet<>();
        for (XVarInteger[] row : matrix) {
            conjuncts.add(AllDiffConstraint.builder().variables(toVariableSet(row)).build());
        }
        for (int col = 0; col < matrix[0].length; col++) {
            conjuncts.add(AllDiffConstraint.builder().variables(allDifferentMatrixColumn(matrix, col)).build());
        }
        addOrReify(AndConstraint.of(conjuncts), id);
    }

    private Set<Variable<Integer>> allDifferentMatrixColumn(XVarInteger[][] matrix, int col) {
        Set<Variable<Integer>> column = new LinkedHashSet<>();
        for (XVarInteger[] row : matrix) {
            column.add(variableFor(row[col]));
        }
        return column;
    }

    /**
     * "Distinct vectors": every pair of lists must differ in at least one position (the lists
     * themselves are pairwise different as tuples, not a global element-wise all-different across
     * every value in every list). Maps directly onto {@link DistinctVectorsConstraint}, a single
     * object covering every list -- unlike this method's previous reified-{@link
     * AtLeastNConstraint} decomposition (one indicator per position per pair, replaced after
     * profiling the bundled {@code DistinctVectors-30-050-02} instance found it multiplying a
     * 1,500-variable problem into over 23,000 variables/constraints), this needs no {@link
     * AndConstraint} wrapping for reification either, since it's already a single {@link
     * Constraint} to route through {@link #addOrReify}, unlike {@link #buildCtrAllDifferentMatrix}
     * which still needs one (no single-object equivalent of {@link AllDiffConstraint} exists for
     * "every row and column is all-different" as one relation).
     */
    @Override
    public void buildCtrAllDifferentList(String id, XVarInteger[][] lists) {
        List<List<Variable<Integer>>> vectors = Arrays.stream(lists).map(this::toVariableList).toList();
        addOrReify(DistinctVectorsConstraint.of(vectors), id);
    }

    // ---- allEqual -------------------------------------------------------------------------------------

    @Override
    public void buildCtrAllEqual(String id, XVarInteger[] list) {
        addOrReify(AllEqualConstraint.builder().variables(toVariableSet(list)).build(), id);
    }

    // ---- sum ----------------------------------------------------------------------------------------

    @Override
    public void buildCtrSum(String id, XVarInteger[] list, Condition condition) {
        applySumCondition(toVariableSet(list), condition, id);
    }

    @Override
    public void buildCtrSum(String id, XVarInteger[] list, int[] coeffs, Condition condition) {
        applyLinearCondition(toCoefficientMap(list, coeffs), condition, id);
    }

    /**
     * {@code Σ list[i] * coeffVars[i] <op> condition}: decomposes into one {@link
     * ProductVariableConstraint} per position -- a fresh auxiliary variable holding {@code
     * list[i] * coeffVars[i]}, its domain the standard 4-way interval-multiplication bound of the
     * two operands' own bounds (sound for either sign, not just the non-negative case XCSP3-core
     * instances typically use) -- then {@link #applySumCondition} over the auxiliaries, the same
     * plain (unweighted) sum-condition helper {@link #buildCtrSum(String, XVarInteger[],
     * Condition)} already uses, since the per-position weighting is now folded into each
     * auxiliary itself. Reification throws rather than wrapping the whole decomposition in an
     * {@link AndConstraint}: {@link #applySumCondition} already declines a reified variable-target
     * condition for the plain (no-coefficients) case, and no bundled instance needs this reified
     * either, so this stays a narrower, explicit gap rather than speculative generality.
     */
    @Override
    public void buildCtrSum(String id, XVarInteger[] list, XVarInteger[] coeffVars, Condition condition) {
        if (currentReification != null) {
            throw new UnsupportedXcsp3ConstraintException("Reified sum with variable coefficients is not supported: " + id);
        }
        Set<Variable<Integer>> products = new LinkedHashSet<>();
        for (int i = 0; i < list.length; i++) {
            products.add(productOfPair(list[i], coeffVars[i], id, i));
        }
        applySumCondition(products, condition, id);
    }

    @Override
    public void buildCtrSum(String id, XNode<XVarInteger>[] trees, Condition condition) {
        buildCtrSum(id, trees, unitCoefficients(trees.length), condition);
    }

    /**
     * {@code Σ coeffs[i]·trees[i] <op> condition} over expressions. When every term is a
     * predicate, each becomes one reified indicator under a {@link LinearBooleanBoundConstraint}
     * or {@link LinearBooleanVariableConstraint}, as {@link RelationSumRecognizer} does for an
     * {@code add} of relations; otherwise every term is folded into integer coefficients by
     * {@link #foldExpressionTerm}.
     */
    @Override
    public void buildCtrSum(String id, XNode<XVarInteger>[] trees, int[] coeffs, Condition condition) {
        if (Arrays.stream(trees).allMatch(tree -> tree.getType().isPredicateOperator())) {
            Map<Variable<Boolean>, Integer> weights = new LinkedHashMap<>();
            for (int i = 0; i < trees.length; i++) {
                weights.put(predicateIndicator(trees[i], id), coeffs[i]);
            }
            applyLinearBooleanCondition(weights, condition, id);
            return;
        }
        LinearTerms terms = foldExpressionTerms(trees, coeffs, id);
        if (condition instanceof ConditionVal val) {
            addOrReify(LinearBoundConstraint.of(terms.coefficients(), mapOperator(val.operator),
                    (int) val.k - terms.offset()), id);
        } else if (terms.offset() == 0) {
            applyLinearCondition(terms.coefficients(), condition, id);
        } else {
            throw new UnsupportedXcsp3ConstraintException("Sum with a constant term and a variable target is not supported: " + id);
        }
    }

    // As with applySumCondition, the final "else" is unreachable through a real XCSP3 <sum>.
    void applyLinearBooleanCondition(Map<Variable<Boolean>, Integer> weights, Condition condition, String id) {
        if (condition instanceof ConditionVal val) {
            addOrReify(LinearBooleanBoundConstraint.of(weights, mapOperator(val.operator), (int) val.k), id);
        } else if (condition instanceof ConditionVar var) {
            if (currentReification != null) {
                throw new UnsupportedXcsp3ConstraintException("Reified sum with a variable target is not supported: " + id);
            }
            builder.constraint(LinearBooleanVariableConstraint.of(weights, mapOperator(var.operator), variableFor(var.x)));
        } else {
            throw new UnsupportedXcsp3ConstraintException("Unsupported sum condition: " + id);
        }
    }

    private static int[] unitCoefficients(int length) {
        int[] coeffs = new int[length];
        Arrays.fill(coeffs, 1);
        return coeffs;
    }

    /** A weighted sum of variables plus a constant, from {@link #foldExpressionTerms}. */
    private record LinearTerms(Map<Variable<Integer>, Integer> coefficients, int offset) {}

    private LinearTerms foldExpressionTerms(XNode<XVarInteger>[] trees, int[] coeffs, String id) {
        Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
        int offset = 0;
        for (int i = 0; i < trees.length; i++) {
            offset += foldExpressionTerm(coefficients, trees[i], coeffs[i], id);
        }
        return new LinearTerms(coefficients, offset);
    }

    /**
     * Adds {@code weight·term} to {@code coefficients} and returns the constant it contributes. A
     * constant contributes only that; an {@code add} folds each operand, a {@code sub} its second
     * operand negated and a {@code neg} its only one; a {@code mul} multiplies its constant factors
     * into the weight and the rest into one {@link #productAuxiliary}; any other term becomes one
     * variable via {@link #termVariable}.
     */
    private int foldExpressionTerm(Map<Variable<Integer>, Integer> coefficients, XNode<XVarInteger> term,
                                   int weight, String id) {
        Optional<Integer> constant = asConstant(term);
        if (constant.isPresent()) {
            return weight * constant.get();
        }
        if (term.getType() == TypeExpr.ADD) {
            int offset = 0;
            for (XNode<XVarInteger> operand : term.sons) {
                offset += foldExpressionTerm(coefficients, operand, weight, id);
            }
            return offset;
        }
        if (term.getType() == TypeExpr.SUB) {
            return foldExpressionTerm(coefficients, term.sons[0], weight, id)
                    + foldExpressionTerm(coefficients, term.sons[1], -weight, id);
        }
        if (term.getType() == TypeExpr.NEG) {
            return foldExpressionTerm(coefficients, term.sons[0], -weight, id);
        }
        if (term.getType() != TypeExpr.MUL) {
            coefficients.merge(termVariable(term, id), weight, Integer::sum);
            return 0;
        }
        int factor = weight;
        Map<Variable<Integer>, Integer> powers = new LinkedHashMap<>();
        for (XNode<XVarInteger> operand : term.sons) {
            Optional<Integer> constantFactor = asConstant(operand);
            if (constantFactor.isPresent()) {
                factor *= constantFactor.get();
            } else {
                powers.merge(termVariable(operand, id), 1, Integer::sum);
            }
        }
        Variable<Integer> product = null;
        for (Map.Entry<Variable<Integer>, Integer> power : powers.entrySet()) {
            Variable<Integer> raised = power(power.getKey(), power.getValue());
            product = product == null ? raised : productAuxiliary(product, raised);
        }
        if (product == null) {
            return factor;
        }
        coefficients.merge(product, factor, Integer::sum);
        return 0;
    }

    /**
     * {@code base^exponent} as one variable: {@code base} itself, or a fresh auxiliary linked by a
     * {@link PowerVariableConstraint} and memoized per base and exponent, since {@link
     * #productAuxiliary}'s factor set cannot hold a variable twice.
     */
    private Variable<Integer> power(Variable<Integer> base, int exponent) {
        if (exponent == 1) {
            return base;
        }
        return powerAuxiliaries.computeIfAbsent(base.getName() + "$pow" + exponent, name -> {
            int[] bounds = boundsByName.get(base.getName());
            double atMinExact = Math.pow(bounds[0], exponent);
            double atMaxExact = Math.pow(bounds[1], exponent);
            if (Math.max(Math.abs(atMinExact), Math.abs(atMaxExact)) > Integer.MAX_VALUE) {
                throw new UnsupportedXcsp3ConstraintException("Power out of integer range: " + name);
            }
            int atMin = (int) atMinExact;
            int atMax = (int) atMaxExact;
            boolean straddlesZero = bounds[0] <= 0 && bounds[1] >= 0;
            int lo = exponent % 2 == 1 ? atMin : straddlesZero ? 0 : Math.min(atMin, atMax);
            int hi = exponent % 2 == 1 ? atMax : Math.max(atMin, atMax);
            Variable<Integer> raised = builder.createVariable(name, IntRangeDomain.of(lo, hi));
            builder.constraint(PowerVariableConstraint.of(base, exponent, Operator.EQ, raised));
            boundsByName.put(name, new int[]{lo, hi});
            return raised;
        });
    }

    /**
     * {@code term} as one integer variable: a predicate's 0/1 value, a {@code dist} through {@link
     * #distanceAuxiliary}, a {@code min}/{@code max} through {@link #extremumAuxiliary}, arithmetic
     * through {@link #linearAuxiliary}, anything else via {@link #resolveVariable}.
     */
    @SuppressWarnings("unchecked")
    private Variable<Integer> termVariable(XNode<XVarInteger> term, String id) {
        if (term.getType().isPredicateOperator()) {
            return zeroOneVariable(predicateIndicator(term, id));
        }
        Optional<Variable<Integer>> bare = asVariable(term);
        if (bare.isPresent()) {
            return bare.get();
        }
        return switch (term.getType()) {
            case DIST -> distanceAuxiliary(termVariable(term.sons[0], id), termVariable(term.sons[1], id));
            case MIN, MAX -> extremumAuxiliary(term.getType(),
                    Arrays.stream(term.sons).map(operand -> termVariable(operand, id)).toList());
            case ADD, SUB, NEG, MUL, LONG -> linearAuxiliary(foldExpressionTerms(new XNode[]{term}, new int[]{1}, id));
            default -> resolveVariable(term).orElseThrow(() ->
                    new UnsupportedXcsp3ConstraintException("Unsupported sum term " + term + ": " + id));
        };
    }

    /**
     * {@code terms} as one variable: a constant's {@link #constantVariable}, a lone unit-weight
     * variable itself, or a fresh auxiliary linked by a {@link LinearBoundConstraint} and memoized
     * by the folded terms.
     */
    private Variable<Integer> linearAuxiliary(LinearTerms terms) {
        if (terms.coefficients().isEmpty()) {
            return constantVariable(terms.offset());
        }
        Map.Entry<Variable<Integer>, Integer> first = terms.coefficients().entrySet().iterator().next();
        if (terms.coefficients().size() == 1 && first.getValue() == 1 && terms.offset() == 0) {
            return first.getKey();
        }
        String key = terms.coefficients().entrySet().stream()
                .map(e -> e.getKey().getName() + "x" + e.getValue())
                .sorted()
                .collect(Collectors.joining("$", "$lin$", "$plus" + terms.offset()));
        return linearAuxiliaries.computeIfAbsent(key, name -> {
            long lo = terms.offset(), hi = terms.offset();
            for (Map.Entry<Variable<Integer>, Integer> term : terms.coefficients().entrySet()) {
                int[] bounds = boundsByName.get(term.getKey().getName());
                long atLo = (long) term.getValue() * bounds[0], atHi = (long) term.getValue() * bounds[1];
                lo += Math.min(atLo, atHi);
                hi += Math.max(atLo, atHi);
            }
            if (hi - lo + 1 > MAX_MATERIALIZED_DOMAIN_SIZE || lo < Integer.MIN_VALUE || hi > Integer.MAX_VALUE) {
                throw new UnsupportedXcsp3ConstraintException("Expression range too large to materialize: " + name);
            }
            Variable<Integer> value = builder.createVariable(name, IntRangeDomain.of((int) lo, (int) hi));
            Map<Variable<Integer>, Integer> link = new LinkedHashMap<>(terms.coefficients());
            link.merge(value, -1, Integer::sum);
            builder.constraint(LinearBoundConstraint.of(link, Operator.EQ, -terms.offset()));
            boundsByName.put(name, new int[]{(int) lo, (int) hi});
            return value;
        });
    }

    /** Fresh variable equal to the {@code min} or {@code max} of {@code operands}. */
    private Variable<Integer> extremumAuxiliary(TypeExpr type, List<Variable<Integer>> operands) {
        boolean min = type == TypeExpr.MIN;
        IntStream lows = operands.stream().mapToInt(v -> boundsByName.get(v.getName())[0]);
        IntStream highs = operands.stream().mapToInt(v -> boundsByName.get(v.getName())[1]);
        int lo = min ? lows.min().orElseThrow() : lows.max().orElseThrow();
        int hi = min ? highs.min().orElseThrow() : highs.max().orElseThrow();
        String name = "$" + type.lcname + extremumCount++;
        Variable<Integer> value = builder.createVariable(name, IntRangeDomain.of(lo, hi));
        Set<Variable<Integer>> operandSet = new LinkedHashSet<>(operands);
        builder.constraint(min
                ? MinVariableConstraint.of(operandSet, Operator.EQ, value)
                : MaxVariableConstraint.of(operandSet, Operator.EQ, value));
        boundsByName.put(name, new int[]{lo, hi});
        return value;
    }

    /** A fresh indicator reified against {@code predicate}, as recognized by {@link #recognizeConstraint}. */
    private Variable<Boolean> predicateIndicator(XNode<XVarInteger> predicate, String id) {
        Constraint relation = recognizeConstraint(predicate).orElseThrow(() ->
                new UnsupportedXcsp3ConstraintException("No recognizer for sum term " + predicate + ": " + id));
        return newReifiedIndicator(indicatorName("Term" + sumTermCount++, relation), relation);
    }

    /** A {@code 0..1} integer variable equal to 1 exactly when {@code indicator} holds. */
    private Variable<Integer> zeroOneVariable(Variable<Boolean> indicator) {
        String name = indicator.getName() + "$int";
        Variable<Integer> value = builder.createVariable(name, IntRangeDomain.of(0, 1));
        builder.reifyConstraint(indicator, UnaryComparatorConstraint.of(value, Operator.EQ, 1));
        boundsByName.put(name, new int[]{0, 1});
        return value;
    }

    /**
     * When both factors are confirmed {@code {0,1}}-domain, builds a {@link MinVariableConstraint}
     * instead of a {@link ProductVariableConstraint} for exactly the same reason {@link
     * BooleanProductChannelRecognizer} does on the {@code intension} side: {@code a*b ==
     * min(a,b)} for every value in that domain, and {@link ProductVariableConstraint}'s
     * interval-arithmetic propagation bails whenever a factor's domain minimum is {@code <= 0} --
     * true of every 0/1 variable -- so it would silently give zero propagation here otherwise.
     * Confirmed via a real XCSP3 competition instance ({@code Bibd-sum-06-050-25-03-10.xml.lzma}):
     * the same BIBD design as {@code Bibd-sc-06-050-25-03-10} (see {@link
     * BooleanProductChannelRecognizer}'s own Javadoc), but with its pairwise block-intersection
     * (lambda) constraints expressed as a variable-coefficient {@code sum} directly -- {@code
     * Σ_k x[i][k]*x[j][k] == lambda} -- rather than via an auxiliary channeling tensor, so this
     * method (not {@link BooleanProductChannelRecognizer}) is the one that needs strengthening for
     * that instance's 750 boolean product terms.
     */
    private Variable<Integer> productOfPair(XVarInteger a, XVarInteger b, String id, int index) {
        return product(id + "$product" + index, variableFor(a), variableFor(b));
    }

    /**
     * Folds each pair {@link #foldAddTerm(Map, XNode, List)} collected into {@code coefficients}
     * with coefficient {@code 1} on its {@link #productAuxiliary}, merging a repeated pair.
     */
    void foldProducts(Map<Variable<Integer>, Integer> coefficients, List<List<Variable<Integer>>> productPairs) {
        for (List<Variable<Integer>> pair : productPairs) {
            coefficients.merge(productAuxiliary(pair.get(0), pair.get(1)), 1, Integer::sum);
        }
    }

    /**
     * Fresh variable holding {@code a*b}, memoized per unordered pair so a product repeated across
     * constraints shares one auxiliary. Unlike {@link #productOfPair}'s per-position auxiliaries, a
     * shared one is safe here because {@link #foldProducts} merges a repeated pair into its
     * coefficient rather than collecting a set.
     */
    private Variable<Integer> productAuxiliary(Variable<Integer> a, Variable<Integer> b) {
        return productAuxiliaries.computeIfAbsent(Set.of(a, b),
                pair -> product(a.getName() + "$mul$" + b.getName(), a, b));
    }

    private Variable<Integer> product(String name, Variable<Integer> a, Variable<Integer> b) {
        int[] boundsA = boundsByName.get(a.getName());
        int[] boundsB = boundsByName.get(b.getName());
        int p1 = boundsA[0] * boundsB[0], p2 = boundsA[0] * boundsB[1];
        int p3 = boundsA[1] * boundsB[0], p4 = boundsA[1] * boundsB[1];
        int lo = Math.min(Math.min(p1, p2), Math.min(p3, p4));
        int hi = Math.max(Math.max(p1, p2), Math.max(p3, p4));
        Variable<Integer> product = builder.createVariable(name, IntRangeDomain.of(lo, hi));
        Constraint productConstraint = isBooleanBounds(boundsA) && isBooleanBounds(boundsB)
                ? MinVariableConstraint.of(Set.of(a, b), Operator.EQ, product)
                : ProductVariableConstraint.of(Set.of(a, b), Operator.EQ, product);
        builder.constraint(productConstraint);
        boundsByName.put(name, new int[]{lo, hi});
        return product;
    }

    // applySumCondition/applyLinearCondition's final "else" is unreachable through any real XCSP3
    // sum/linear <condition> -- Condition#buildFrom only ever produces ConditionVal/ConditionVar for
    // the relational operators these constraints use (ConditionIntvl/ConditionSet are for
    // in/notin-style set conditions, which sum/linear don't accept). Package-private (not private)
    // so Xcsp3CallbackHandlerTest can still exercise that branch directly with a hand-built
    // Condition, rather than leaving genuinely dead code uncovered.

    void applySumCondition(Set<Variable<Integer>> vars, Condition condition, String id) {
        if (condition instanceof ConditionVal val) {
            addOrReify(SumBoundConstraint.of(vars, mapOperator(val.operator), (int) val.k), id);
        } else if (condition instanceof ConditionVar var) {
            if (currentReification != null) {
                throw new UnsupportedXcsp3ConstraintException("Reified sum with a variable target is not supported: " + id);
            }
            builder.sumConstraint(vars, mapOperator(var.operator), variableFor(var.x));
        } else {
            throw new UnsupportedXcsp3ConstraintException("Unsupported sum condition: " + id);
        }
    }

    void applyLinearCondition(Map<Variable<Integer>, Integer> coefficients, Condition condition, String id) {
        if (condition instanceof ConditionVal val) {
            addOrReify(LinearBoundConstraint.of(coefficients, mapOperator(val.operator), (int) val.k), id);
        } else if (condition instanceof ConditionVar var) {
            if (currentReification != null) {
                throw new UnsupportedXcsp3ConstraintException("Reified linear sum with a variable target is not supported: " + id);
            }
            builder.linearConstraint(coefficients, mapOperator(var.operator), variableFor(var.x));
        } else {
            throw new UnsupportedXcsp3ConstraintException("Unsupported linear condition: " + id);
        }
    }

    private Map<Variable<Integer>, Integer> toCoefficientMap(XVarInteger[] list, int[] coeffs) {
        Map<Variable<Integer>, Integer> coefficients = new LinkedHashMap<>();
        for (int i = 0; i < list.length; i++) {
            coefficients.put(variableFor(list[i]), coeffs[i]);
        }
        return coefficients;
    }

    // ---- count / among --------------------------------------------------------------------------------

    @Override
    public void buildCtrCount(String id, XVarInteger[] list, int[] values, Condition condition) {
        applyCount(toVariableSet(list), values, condition, id);
    }

    /**
     * {@code count} over expressions: each term becomes one variable by {@link #termVariable}. Two
     * terms resolving to the same variable would merge in the counted set, so that is refused.
     */
    @Override
    public void buildCtrCount(String id, XNode<XVarInteger>[] trees, int[] values, Condition condition) {
        Set<Variable<Integer>> vars = new LinkedHashSet<>();
        for (XNode<XVarInteger> tree : trees) {
            vars.add(termVariable(tree, id));
        }
        if (vars.size() < trees.length) {
            throw new UnsupportedXcsp3ConstraintException("count over repeated expressions is not supported: " + id);
        }
        applyCount(vars, values, condition, id);
    }

    private void applyCount(Set<Variable<Integer>> vars, int[] values, Condition condition, String id) {
        if (condition instanceof ConditionVal val) {
            Operator operator = mapOperator(val.operator);
            int n = (int) val.k;
            if (values.length == 1) {
                if (currentReification == null) {
                    pendingSingleValueCounts.computeIfAbsent(vars, key -> new ArrayList<>())
                            .add(new PendingCount(values[0], operator, n));
                } else {
                    addOrReify(CountConstraint.of(vars, values[0], operator, n), id);
                }
            } else {
                Set<Integer> valueSet = Arrays.stream(values).boxed().collect(Collectors.toCollection(LinkedHashSet::new));
                addOrReify(AmongConstraint.of(vars, valueSet, operator, n), id);
            }
        } else if (condition instanceof ConditionVar var) {
            Operator operator = mapOperator(var.operator);
            Variable<Integer> target = variableFor(var.x);
            if (values.length == 1) {
                addOrReify(CountVariableConstraint.of(vars, values[0], operator, target), id);
            } else {
                Set<Integer> valueSet = Arrays.stream(values).boxed().collect(Collectors.toCollection(LinkedHashSet::new));
                addOrReify(AmongVariableConstraint.of(vars, valueSet, operator, target), id);
            }
        } else {
            throw new UnsupportedXcsp3ConstraintException("Unsupported count condition: " + id);
        }
    }

    /** One buffered unreified single-value {@code <count>} constraint, keyed by its shared list in {@link #pendingSingleValueCounts}. */
    private record PendingCount(int value, Operator operator, int n) {
    }

    /**
     * Consolidates every group of {@link #pendingSingleValueCounts} sharing the same list into one
     * {@link GlobalCardinalityConstraint}, when every entry's operator/bound translates cleanly to
     * an occurrence range and no two entries target the same value -- trading N independent {@link
     * CountConstraint}s' purely local counting for Régin's flow-based GAC over the whole group.
     * XCSP3's own {@code <group>} templating of several single-value {@code count(list, v) <op> n}
     * constraints over the same {@code list} (one per tracked value, e.g. an "each value used at
     * most once" requirement) is exactly this shape -- see {@code PrizeCollecting-15-3-5-0.xml.lzma}
     * in the competition corpus, whose 15 separate {@code (leq,1)} counts over the same successor
     * list this was added for. A group with only one entry, or one that can't be translated (a
     * duplicate value, or an operator/bound with no single-range equivalent -- see {@link
     * #toOccurrenceRange}), falls back to exactly the individual {@link CountConstraint}(s) {@link
     * #buildCtrCount} would have added directly; this never changes what's satisfiable, only how
     * strongly it propagates.
     */
    private void flushPendingSingleValueCounts() {
        pendingSingleValueCounts.forEach((vars, specs) -> {
            if (specs.size() > 1) {
                Map<Integer, GlobalCardinalityConstraint.OccurrenceRange> ranges = new LinkedHashMap<>();
                boolean consolidatable = true;
                for (PendingCount spec : specs) {
                    Optional<GlobalCardinalityConstraint.OccurrenceRange> range =
                            toOccurrenceRange(spec.operator(), spec.n(), vars.size());
                    if (range.isEmpty() || ranges.containsKey(spec.value())) {
                        consolidatable = false;
                        break;
                    }
                    ranges.put(spec.value(), range.get());
                }
                if (consolidatable) {
                    builder.constraint(GlobalCardinalityConstraint.ofRange(vars, ranges));
                    return;
                }
            }
            specs.forEach(spec -> builder.constraint(CountConstraint.of(vars, spec.value(), spec.operator(), spec.n())));
        });
    }

    /**
     * Translates {@code count(list, value) <op> n} into the equivalent {@link
     * GlobalCardinalityConstraint.OccurrenceRange}, or {@link Optional#empty()} when {@code
     * operator} has no single-range equivalent ({@code NEQ}, since "not equal to n" isn't an
     * interval unless {@code n} is 0 or {@code groupSize}) or the translated bound is infeasible on
     * its own (e.g. {@code (lt,0)}, an unreachable "count &lt; 0").
     */
    private static Optional<GlobalCardinalityConstraint.OccurrenceRange> toOccurrenceRange(
            Operator operator, int n, int groupSize) {
        int min;
        int max;
        switch (operator) {
            case EQ -> {
                min = n;
                max = n;
            }
            case LEQ -> {
                min = 0;
                max = n;
            }
            case LT -> {
                min = 0;
                max = n - 1;
            }
            case GEQ -> {
                min = n;
                max = groupSize;
            }
            case GT -> {
                min = n + 1;
                max = groupSize;
            }
            default -> {
                return Optional.empty();
            }
        }
        if (min > max) return Optional.empty();
        return Optional.of(new GlobalCardinalityConstraint.OccurrenceRange(min, max));
    }

    // ---- nValues --------------------------------------------------------------------------------------------

    @Override
    public void buildCtrNValues(String id, XVarInteger[] list, Condition condition) {
        applyNValuesCondition(toVariableSet(list), condition, id);
    }

    /**
     * A {@code (gt,1)} condition -- "more than one distinct value" -- is exactly {@code
     * notAllEqualConstraint(vars)}: routed there directly, since {@link NotAllEqualConstraint} is
     * fully arc-consistent for this case and needs neither the auxiliary count variable nor {@link
     * NValueConstraint}'s general bounds-consistency machinery (see that class's own Javadoc,
     * added after profiling {@code Ramsey-12.xml.lzma}, whose triangle constraints are exactly
     * this shape). Every other condition falls back to the general path: {@code
     * nValueConstraint}'s {@code count} parameter is always a genuine {@link Variable}, so a fresh
     * auxiliary variable carries the distinct-value count regardless of whether {@code condition}
     * names one itself; the condition is then applied to that auxiliary via {@link
     * io.github.rcrida.jcsp.constraints.Operator}-based comparison, the same two-step shape {@link
     * #shiftVariable} uses for an index shift. {@code nValueConstraint} itself (the
     * {@code count}-to-distinct-values link) is always added directly, never reified -- only the
     * condition <em>comparing</em> {@code count} is a meaningful thing to reify ({@code b <-> count
     * <op> k}); the link itself is a definition, not a proposition with a truth value of its own.
     * <p>
     * A {@code (ne,1)} condition is logically the same constraint, since {@code count} is bounded
     * {@code [1, vars.size()]} and so cannot be below 1, but it is deliberately not routed here:
     * no bundled instance uses that shape, and this is the one place to extend if one appears.
     */
    void applyNValuesCondition(Set<Variable<Integer>> vars, Condition condition, String id) {
        if (condition instanceof ConditionVal val && mapOperator(val.operator) == Operator.GT && val.k == 1) {
            addOrReify(NotAllEqualConstraint.of(vars), id);
            return;
        }
        Variable<Integer> count = builder.createVariable(id + "$nvalues", IntRangeDomain.of(1, vars.size()));
        builder.nValueConstraint(vars, count);
        if (condition instanceof ConditionVal val) {
            addOrReify(UnaryComparatorConstraint.of(count, mapOperator(val.operator), (int) val.k), id);
        } else if (condition instanceof ConditionVar var) {
            addOrReify(BinaryRelationRecognizer.binaryRelation(count, mapOperator(var.operator), variableFor(var.x)), id);
        } else {
            throw new UnsupportedXcsp3ConstraintException("Unsupported nValues condition: " + id);
        }
    }

    // ---- cardinality (global cardinality constraint) ---------------------------------------------------------

    @Override
    public void buildCtrCardinality(String id, XVarInteger[] list, boolean closed, int[] values, int[] occurs) {
        if (closed && !closedCoveredByEveryDomain(list, values)) {
            throw new UnsupportedXcsp3ConstraintException(
                    "closed cardinality referencing a value outside some variable's domain is not supported: " + id);
        }
        Map<Integer, Integer> cardinalities = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i++) {
            cardinalities.put(values[i], occurs[i]);
        }
        addOrReify(GlobalCardinalityConstraint.of(toVariableSet(list), cardinalities), id);
    }

    /**
     * Fixed values, but the occurrence count of each is itself a variable -- distinct from both the
     * exact-count ({@code int[] occurs}) and range-count ({@code int[] occursMin, occursMax}) forms
     * above, and unlike those two, {@link GlobalCardinalityConstraint} has no variable-target form
     * to route through. Maps directly onto {@link GlobalCardinalityVariableConstraint} -- a single
     * object covering every tracked value jointly (see that class's own Javadoc for why a
     * per-value {@link CountVariableConstraint} decomposition would reintroduce the joint-
     * infeasibility blind spot ADR-0016 fixed for the fixed-count case), so unlike {@link
     * #buildCtrLexMatrix}/{@link #buildCtrAllDifferentMatrix} this needs no {@link AndConstraint}
     * wrapping for reification either. {@code occurs} may (harmlessly) reference the same variables
     * as {@code list} itself -- e.g. a "magic sequence" where {@code occurs == list}.
     */
    @Override
    public void buildCtrCardinality(String id, XVarInteger[] list, boolean closed, int[] values, XVarInteger[] occurs) {
        if (closed && !closedCoveredByEveryDomain(list, values)) {
            throw new UnsupportedXcsp3ConstraintException(
                    "closed cardinality referencing a value outside some variable's domain is not supported: " + id);
        }
        Map<Integer, Variable<Integer>> targets = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i++) {
            targets.put(values[i], variableFor(occurs[i]));
        }
        addOrReify(GlobalCardinalityVariableConstraint.of(toVariableSet(list), targets), id);
    }

    @Override
    public void buildCtrCardinality(String id, XVarInteger[] list, boolean closed, int[] values, int[] occursMin, int[] occursMax) {
        if (closed && !closedCoveredByEveryDomain(list, values)) {
            throw new UnsupportedXcsp3ConstraintException(
                    "closed cardinality referencing a value outside some variable's domain is not supported: " + id);
        }
        Map<Integer, GlobalCardinalityConstraint.OccurrenceRange> ranges = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i++) {
            ranges.put(values[i], new GlobalCardinalityConstraint.OccurrenceRange(occursMin[i], occursMax[i]));
        }
        addOrReify(GlobalCardinalityConstraint.ofRange(toVariableSet(list), ranges), id);
    }

    @Override
    public void buildCtrCardinality(String id, XVarInteger[] list, boolean closed, XVarInteger[] values, XVarInteger[] occurs) {
        throw new UnsupportedXcsp3ConstraintException("cardinality with variable-valued values/occurrences is not supported: " + id);
    }

    @Override
    public void buildCtrCardinality(String id, XVarInteger[] list, boolean closed, XVarInteger[] values, int[] occurs) {
        throw new UnsupportedXcsp3ConstraintException("cardinality with variable-valued values is not supported: " + id);
    }

    @Override
    public void buildCtrCardinality(String id, XVarInteger[] list, boolean closed, XVarInteger[] values, int[] occursMin, int[] occursMax) {
        throw new UnsupportedXcsp3ConstraintException("cardinality with variable-valued values is not supported: " + id);
    }

    /**
     * {@code globalCardinalityConstraint} leaves values outside its map unconstrained (open GCC —
     * see that class's own Javadoc), so a {@code closed="true"} cardinality (values outside the
     * map forbidden) is only safe to accept when every {@code list} variable's declared domain is
     * already a subset of {@code values} -- in which case no other value could ever appear anyway,
     * and open vs. closed is moot. Conservative for a non-contiguous ({@link
     * #buildVarInteger(XVarInteger, int[])}) domain: checks every integer in {@code [min, max]}
     * rather than the domain's actual (possibly sparse) value set, so a sparse domain can be
     * rejected even when every value it actually contains is covered.
     */
    private boolean closedCoveredByEveryDomain(XVarInteger[] list, int[] values) {
        Set<Integer> valueSet = Arrays.stream(values).boxed().collect(Collectors.toSet());
        for (XVarInteger v : list) {
            int[] bounds = boundsByName.get(v.id());
            for (int value = bounds[0]; value <= bounds[1]; value++) {
                if (!valueSet.contains(value)) return false;
            }
        }
        return true;
    }

    // ---- element ------------------------------------------------------------------------------------------

    @Override
    public void buildCtrElement(String id, XVarInteger[] list, int startIndex, XVarInteger index, TypeRank rank, Condition condition) {
        requireAnyRank(rank, id);
        Variable<Integer> result = elementResult(condition, id);
        addOrReify(NaryElementConstraint.of(zeroBasedIndex(index, startIndex), result, toVariableList(list)), id);
    }

    @Override
    public void buildCtrElement(String id, int[] list, int startIndex, XVarInteger index, TypeRank rank, Condition condition) {
        requireAnyRank(rank, id);
        Variable<Integer> result = elementResult(condition, id);
        List<Integer> values = Arrays.stream(list).boxed().toList();
        addOrReify(BinaryElementConstraint.of(zeroBasedIndex(index, startIndex), result, values), id);
    }

    private static void requireAnyRank(TypeRank rank, String id) {
        if (rank != TypeRank.ANY) {
            throw new UnsupportedXcsp3ConstraintException("element with a rank modifier is not supported: " + id);
        }
    }

    private Variable<Integer> elementResult(Condition condition, String id) {
        if (condition instanceof ConditionVar var && var.operator == TypeConditionOperatorRel.EQ) {
            return variableFor(var.x);
        }
        if (condition instanceof ConditionVal val && val.operator == TypeConditionOperatorRel.EQ) {
            return constantVariable((int) val.k);
        }
        throw new UnsupportedXcsp3ConstraintException("element requires an EQ-to-variable or EQ-to-constant condition: " + id);
    }

    // ---- minimum / maximum ----------------------------------------------------------------------------------

    @Override
    public void buildCtrMinimum(String id, XVarInteger[] list, Condition condition) {
        applyMinimumCondition(toVariableSet(list), condition, id);
    }

    @Override
    public void buildCtrMaximum(String id, XVarInteger[] list, Condition condition) {
        applyMaximumCondition(toVariableSet(list), condition, id);
    }

    void applyMinimumCondition(Set<Variable<Integer>> vars, Condition condition, String id) {
        if (condition instanceof ConditionVal val) {
            addOrReify(MinConstraint.of(vars, mapOperator(val.operator), (int) val.k), id);
        } else if (condition instanceof ConditionVar var) {
            addOrReify(MinVariableConstraint.of(vars, mapOperator(var.operator), variableFor(var.x)), id);
        } else {
            throw new UnsupportedXcsp3ConstraintException("Unsupported minimum condition: " + id);
        }
    }

    void applyMaximumCondition(Set<Variable<Integer>> vars, Condition condition, String id) {
        if (condition instanceof ConditionVal val) {
            addOrReify(MaxConstraint.of(vars, mapOperator(val.operator), (int) val.k), id);
        } else if (condition instanceof ConditionVar var) {
            addOrReify(MaxVariableConstraint.of(vars, mapOperator(var.operator), variableFor(var.x)), id);
        } else {
            throw new UnsupportedXcsp3ConstraintException("Unsupported maximum condition: " + id);
        }
    }

    // ---- regular / mdd ------------------------------------------------------------------------------------------

    /**
     * Maps xcsp3-tools' symbolic {@code String} state names (e.g. {@code "q0"}) onto the
     * contiguous {@code 0..numStates-1} integer range {@link Automaton} requires, numbering each
     * distinct name the first time it's encountered while scanning {@code startState}, then every
     * {@link Transition}, then {@code finalStates} -- deterministic since {@code transitions}
     * and {@code finalStates} both arrive as fixed-order collections from the XML. {@link
     * Transition#value} is always a boxed {@link Long} in practice (mirroring {@link
     * #buildCtrIntension}'s own leaf values), never a raw {@code int}. Shared by {@link
     * #buildCtrRegular} and {@link #buildCtrMDD}: an XCSP3 {@code mdd} is a layered, acyclic DAG
     * from a fixed {@code "root"} to a fixed {@code "nodeT"}, but that's just a DFA whose states
     * happen to never be revisited across positions -- {@link RegularConstraint}'s forward-backward
     * DP already handles that correctly with no changes, so {@code mdd} needs no constraint type of
     * its own, only a different {@code startState}/{@code finalStates} pair.
     */
    private void buildRegularOrMdd(String id, XVarInteger[] list, Transition[] transitions, String startState, Set<String> finalStates) {
        Map<String, Integer> stateIndices = new LinkedHashMap<>();
        stateIndices.computeIfAbsent(startState, s -> stateIndices.size());
        for (Transition t : transitions) {
            stateIndices.computeIfAbsent(t.start, s -> stateIndices.size());
            stateIndices.computeIfAbsent(t.end, s -> stateIndices.size());
        }
        for (String finalState : finalStates) {
            stateIndices.computeIfAbsent(finalState, s -> stateIndices.size());
        }
        Map<Integer, Map<Integer, Integer>> automatonTransitions = new LinkedHashMap<>();
        for (Transition t : transitions) {
            checkCancelled();
            int value = ((Long) t.value).intValue();
            automatonTransitions.computeIfAbsent(stateIndices.get(t.start), s -> new LinkedHashMap<>())
                    .put(value, stateIndices.get(t.end));
        }
        Set<Integer> acceptingStates = finalStates.stream()
                .map(stateIndices::get)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Automaton<Integer> automaton = Automaton.of(stateIndices.size(), stateIndices.get(startState), acceptingStates, automatonTransitions);
        addOrReify(RegularConstraint.of(toVariableList(list), automaton), id);
    }

    @Override
    public void buildCtrRegular(String id, XVarInteger[] list, Transition[] transitions, String startState, String[] finalStates) {
        buildRegularOrMdd(id, list, transitions, startState, new LinkedHashSet<>(Arrays.asList(finalStates)));
    }

    /**
     * XCSP3 fixes an {@code mdd}'s source and true-terminal node names to {@code "root"} and {@code
     * "nodeT"} respectively (no {@code "nodeF"} counterpart -- an MDD only ever lists accepting
     * paths, unlike a conflict-mode table). See {@link #buildRegularOrMdd} for why this maps onto
     * {@link RegularConstraint} directly rather than a dedicated MDD propagator.
     */
    @Override
    public void buildCtrMDD(String id, XVarInteger[] list, Transition[] transitions) {
        buildRegularOrMdd(id, list, transitions, "root", Set.of("nodeT"));
    }

    // ---- channel ------------------------------------------------------------------------------------------------

    /**
     * Self-inverse form: {@code list[i] == j <-> list[j] == i} for every {@code i, j} -- an
     * involution over one array. Maps onto {@link InverseConstraint} by pairing the (shifted to
     * 0-based, matching {@link InverseConstraint}'s own convention) list with itself; passing the
     * same shifted list as both {@code f} and {@code invf} is exactly this relation, since {@code
     * InverseConstraint} never assumes its two argument lists are distinct.
     */
    @Override
    public void buildCtrChannel(String id, XVarInteger[] list, int startIndex) {
        List<Variable<Integer>> zeroBased = Arrays.stream(list).map(v -> zeroBasedIndex(v, startIndex)).toList();
        addOrReify(InverseConstraint.of(zeroBased, zeroBased), id);
    }

    /**
     * Two-array form: {@code list1[i] == j <-> list2[j] == i} -- exactly {@link InverseConstraint}'s
     * own definition, once both arrays' values are shifted to 0-based. {@code i} counts {@code list1}
     * from {@code startIndex1} and {@code j} counts {@code list2} from {@code startIndex2}, so a value
     * of {@code list1}, which is a position in {@code list2}, shifts by {@code startIndex2}, and a
     * value of {@code list2} by {@code startIndex1}.
     */
    @Override
    public void buildCtrChannel(String id, XVarInteger[] list1, int startIndex1, XVarInteger[] list2, int startIndex2) {
        List<Variable<Integer>> f = Arrays.stream(list1).map(v -> zeroBasedIndex(v, startIndex2)).toList();
        List<Variable<Integer>> invf = Arrays.stream(list2).map(v -> zeroBasedIndex(v, startIndex1)).toList();
        addOrReify(InverseConstraint.of(f, invf), id);
    }

    /**
     * Single-target form: {@code value} is the unique index {@code i} with {@code list[i] == 1}.
     * Unlike the two overloads above, this isn't a reindexing of {@link InverseConstraint} -- it
     * needs a genuinely different "indexOf" relation this codebase has no existing constraint for,
     * so it's left unsupported rather than approximated.
     */
    @Override
    public void buildCtrChannel(String id, XVarInteger[] list, int startIndex, XVarInteger value) {
        throw new UnsupportedXcsp3ConstraintException("channel with a single hot-index value target is not supported: " + id);
    }

    // ---- noOverlap --------------------------------------------------------------------------------------------

    /**
     * 1D scheduling form: no two tasks {@code [origins[i], origins[i]+lengths[i])} may overlap --
     * a unary resource, routed through {@link DisjunctiveConstraint} rather than {@link
     * CumulativeConstraint} with every resource requirement and the capacity fixed to 1 (the
     * pattern this used before -- see {@link DisjunctiveConstraint}'s own Javadoc for why: {@link
     * CumulativeConstraint#propagate} only performs timetabling, which contributes nothing until
     * tasks' domains have already narrowed enough for compulsory parts to exist, a real gap traced
     * to real competition instances like {@code Taillard-js-015-15-0.xml.lzma}).
     * {@code zeroIgnored} needs no special handling either way: a zero-length task's interval is
     * already empty, so it can never overlap anything under this same modelling regardless of the
     * flag.
     */
    @Override
    public void buildCtrNoOverlap(String id, XVarInteger[] origins, int[] lengths, boolean zeroIgnored) {
        List<Variable<Integer>> starts = toVariableList(origins);
        List<Integer> durations = Arrays.stream(lengths).boxed().toList();
        addOrReify(DisjunctiveConstraint.of(starts, durations), id);
    }

    /**
     * 2D geometric form (rectangle packing): {@code origins[i] = [x[i], y[i]]},
     * {@code lengths[i] = [w[i], h[i]]}, where {@code w[i]}/{@code h[i]} are themselves ordinary
     * XCSP3 variables (e.g. a rotation choice between two fixed orientations, linked elsewhere by
     * its own extension/table constraint -- this callback doesn't need to know about that link at
     * all). Maps onto {@link DiffnVariableConstraint}. Only exactly 2 dimensions are supported --
     * {@link DiffnVariableConstraint} has no higher-dimensional generalisation, and XCSP3's
     * {@code noOverlap} technically permits any dimensionality.
     * <p>
     * Additionally posts two <em>redundant</em> {@link CumulativeVariableConstraint}s -- one per
     * axis projection (Beldiceanu/Carlsson-style: treat the x-axis as "time", each rectangle's
     * width as duration and height as resource demand, and vice versa for the y-axis) -- since
     * {@link DiffnVariableConstraint} only reasons pairwise and structurally cannot catch a group
     * of three or more rectangles that collectively overload a shared strip even when no pair's
     * compulsory parts conflict (see {@link CumulativeVariableConstraint}'s own Javadoc for why
     * that's a real gap, confirmed via profiling {@code StripPacking-C1P1.xml.lzma}: a fixed
     * seed/node-budget comparison found the redundant projections cut wall-clock time by roughly
     * a third at the same node count, via far fewer nogood-rejection cycles -- conflicts get
     * caught directly by the new propagators' own bounds reasoning instead of being rediscovered
     * later by a previously-learned nogood). Sound regardless of the instance: since diffn already
     * guarantees non-overlap, any rectangles sharing an x-slice are necessarily non-overlapping in
     * y, so their combined heights can never exceed the total y-span any rectangle could ever
     * occupy -- any upper bound on that span is therefore a valid capacity for the x-axis
     * projection (symmetrically for {@code capacityX}), with no XML recognition of a "container"
     * needed.
     * <p>
     * How tight that bound is decides whether the projections are worth anything, which is why
     * nothing is posted here: the whole constraint is deferred to {@link #flushPendingNoOverlaps}.
     * Per-variable domain maxima alone give {@code max_i(y_max[i] + h_max[i]) - min_i(y_min[i])},
     * and on a strip-packing instance that is wildly loose -- {@code StripPacking-C1P1} declares
     * {@code y in 0..19} with heights up to 12 and so reports 31 for a strip that is 20 tall,
     * leaving a relaxation with 58% slack on an instance whose rectangles tile their strip exactly.
     * The strip's real height is stated jointly, as the {@code y[i] + h[i] <= 20} constraints that
     * {@link #recordPairSumUpperBound} collects, and those can sit anywhere in the file relative to
     * this constraint -- so the capacities can only be computed once parsing is over.
     */
    @Override
    public void buildCtrNoOverlap(String id, XVarInteger[][] origins, XVarInteger[][] lengths, boolean zeroIgnored) {
        if (Arrays.stream(origins).anyMatch(row -> row.length != 2)) {
            throw new UnsupportedXcsp3ConstraintException("noOverlap with dimensionality other than 2 is not supported: " + id);
        }
        List<Variable<? extends Number>> xs = Arrays.stream(origins).<Variable<? extends Number>>map(row -> variableFor(row[0])).toList();
        List<Variable<? extends Number>> ys = Arrays.stream(origins).<Variable<? extends Number>>map(row -> variableFor(row[1])).toList();
        List<Variable<? extends Number>> ws = Arrays.stream(lengths).<Variable<? extends Number>>map(row -> variableFor(row[0])).toList();
        List<Variable<? extends Number>> hs = Arrays.stream(lengths).<Variable<? extends Number>>map(row -> variableFor(row[1])).toList();
        pendingNoOverlaps.add(new PendingNoOverlap(id, currentReification, xs, ys, ws, hs, origins, lengths));
    }

    /**
     * Posts every deferred 2D {@code noOverlap}'s {@link DiffnVariableConstraint} and its two
     * redundant {@link CumulativeVariableConstraint} projections, once the whole instance has been
     * parsed -- see {@link #buildCtrNoOverlap(String, XVarInteger[][], XVarInteger[][], boolean)}
     * for why the capacities can only be derived at this point.
     */
    private void flushPendingNoOverlaps() {
        for (PendingNoOverlap pending : pendingNoOverlaps) {
            double capacityY = axisCapacity(pending.origins(), pending.lengths(), 1, 1);
            double capacityX = axisCapacity(pending.origins(), pending.lengths(), 0, 0);
            Constraint diffn = DiffnVariableConstraint.of(pending.xs(), pending.ys(), pending.ws(), pending.hs());
            // Each projection's capacity is the *other* axis's extent, and its own axis's extent is
            // exactly the horizon its tasks cannot run past -- the same joint bound, used twice.
            List<Double> energyFloors = taskEnergyFloors(pending.ws(), pending.hs());
            Constraint xProjection = CumulativeVariableConstraint.of(
                    List.copyOf(pending.xs()), List.copyOf(pending.ws()), List.copyOf(pending.hs()),
                    capacityY, energyFloors, capacityX);
            Constraint yProjection = CumulativeVariableConstraint.of(
                    List.copyOf(pending.ys()), List.copyOf(pending.hs()), List.copyOf(pending.ws()),
                    capacityX, energyFloors, capacityY);

            if (pending.reification() == null) {
                builder.constraint(diffn);
                builder.constraint(xProjection);
                builder.constraint(yProjection);
                continue;
            }
            Set<Constraint> conjuncts = new LinkedHashSet<>();
            conjuncts.add(diffn);
            conjuncts.add(xProjection);
            conjuncts.add(yProjection);
            addOrReify(AndConstraint.of(conjuncts), pending.id(), pending.reification());
        }
        pendingNoOverlaps.clear();
    }

    /**
     * {@code max_i(reach_i) - min_i(origins[i][originIdx].min)}, where {@code reach_i} is the
     * furthest point rectangle {@code i} can extend to along this axis -- see
     * {@link #buildCtrNoOverlap(String, XVarInteger[][], XVarInteger[][], boolean)}'s own Javadoc
     * for what this bounds and why it's sound.
     * <p>
     * {@code origins[i].max + lengths[i].max} is the bound available from the two domains alone,
     * and it is loose whenever the two cannot take their maxima together: a strip of width
     * {@code W} is declared as {@code x[i] + w[i] <= W}, which caps every rectangle's reach at
     * {@code W} however wide the individual domains are. {@link #pairSumUpperBounds} carries
     * exactly those joint caps, so the tighter of the two is used.
     */
    private double axisCapacity(XVarInteger[][] origins, XVarInteger[][] lengths, int originIdx, int lengthIdx) {
        double maxReach = Double.NEGATIVE_INFINITY;
        double minStart = Double.POSITIVE_INFINITY;
        for (int i = 0; i < origins.length; i++) {
            int[] originBounds = boundsByName.get(origins[i][originIdx].id());
            int[] lengthBounds = boundsByName.get(lengths[i][lengthIdx].id());
            double reach = originBounds[1] + lengthBounds[1];
            Double jointCap = pairSumUpperBounds.get(Set.copyOf(
                    List.of(variableFor(origins[i][originIdx]), variableFor(lengths[i][lengthIdx]))));
            if (jointCap != null) reach = Math.min(reach, jointCap);
            maxReach = Math.max(maxReach, reach);
            minStart = Math.min(minStart, originBounds[0]);
        }
        return maxReach - minStart;
    }

    // ---- ordered / lex --------------------------------------------------------------------------------------

    @Override
    public void buildCtrOrdered(String id, XVarInteger[] list, TypeOperatorRel operator) {
        addOrReify(OrderedConstraint.of(toVariableList(list), mapOrderingOperator(operator)), id);
    }

    /**
     * For exactly two lists, a single {@link LexConstraint} covers it (and can be reified through
     * {@link #addOrReify} like any other single-object constraint). For more than two, XCSP3 applies
     * {@code operator} to every consecutive pair -- {@code lists[0] <op> lists[1] <op> ... <op>
     * lists[n-1]} -- which decomposes cleanly into {@code lists.length - 1} pairwise {@link
     * LexConstraint}s. Unreified, these are added directly as top-level constraints rather than
     * through {@link #addOrReify} (same reasoning as {@link #buildCtrAllDifferentMatrix}'s unreified
     * case: each stays its own entry in the shared per-CSP propagation fixpoint). Reified, "the whole
     * chain holds" genuinely needs one {@link Constraint} object standing for the conjunction of every
     * pairwise {@link LexConstraint}, so that case wraps the set in an {@link AndConstraint} before
     * routing through {@link #addOrReify}.
     */
    @Override
    public void buildCtrLex(String id, XVarInteger[][] lists, TypeOperatorRel operator) {
        Operator op = mapOrderingOperator(operator);
        if (lists.length == 2) {
            addOrReify(LexConstraint.of(toVariableList(lists[0]), op, toVariableList(lists[1])), id);
            return;
        }
        if (currentReification == null) {
            for (int i = 0; i + 1 < lists.length; i++) {
                builder.constraint(LexConstraint.of(toVariableList(lists[i]), op, toVariableList(lists[i + 1])));
            }
            return;
        }
        Set<Constraint> conjuncts = new LinkedHashSet<>();
        for (int i = 0; i + 1 < lists.length; i++) {
            conjuncts.add(LexConstraint.of(toVariableList(lists[i]), op, toVariableList(lists[i + 1])));
        }
        addOrReify(AndConstraint.of(conjuncts), id);
    }

    /**
     * {@code lexMatrix}: every consecutive pair of rows, and every consecutive pair of columns, must
     * satisfy {@code operator} under lex ordering -- the matrix analogue of {@link #buildCtrLex}'s
     * multi-list decomposition (order matters, so columns are collected into a {@link List} the same
     * shape as a row, not a {@link Set} the way {@link #buildCtrAllDifferentMatrix}'s columns are).
     * Unreified, each pairwise {@link LexConstraint} is added directly (same reasoning as {@link
     * #buildCtrAllDifferentMatrix}/{@link #buildCtrLex}'s own unreified cases); reified, the set is
     * wrapped in one {@link AndConstraint} before routing through {@link #addOrReify}.
     */
    @Override
    public void buildCtrLexMatrix(String id, XVarInteger[][] matrix, TypeOperatorRel operator) {
        Operator op = mapOrderingOperator(operator);
        List<List<Variable<Integer>>> rows = Arrays.stream(matrix).map(this::toVariableList).toList();
        List<List<Variable<Integer>>> columns = new ArrayList<>();
        for (int col = 0; col < matrix[0].length; col++) {
            columns.add(lexMatrixColumn(matrix, col));
        }
        if (currentReification == null) {
            for (int i = 0; i + 1 < rows.size(); i++) {
                builder.constraint(LexConstraint.of(rows.get(i), op, rows.get(i + 1)));
            }
            for (int i = 0; i + 1 < columns.size(); i++) {
                builder.constraint(LexConstraint.of(columns.get(i), op, columns.get(i + 1)));
            }
            return;
        }
        Set<Constraint> conjuncts = new LinkedHashSet<>();
        for (int i = 0; i + 1 < rows.size(); i++) {
            conjuncts.add(LexConstraint.of(rows.get(i), op, rows.get(i + 1)));
        }
        for (int i = 0; i + 1 < columns.size(); i++) {
            conjuncts.add(LexConstraint.of(columns.get(i), op, columns.get(i + 1)));
        }
        addOrReify(AndConstraint.of(conjuncts), id);
    }

    private List<Variable<Integer>> lexMatrixColumn(XVarInteger[][] matrix, int col) {
        List<Variable<Integer>> column = new ArrayList<>();
        for (XVarInteger[] row : matrix) {
            column.add(variableFor(row[col]));
        }
        return column;
    }

    // ---- cumulative -------------------------------------------------------------------------------------------

    @Override
    public void buildCtrCumulative(String id, XVarInteger[] origins, int[] lengths, int[] heights, Condition condition) {
        if (!(condition instanceof ConditionVal val) || val.operator != TypeConditionOperatorRel.LE) {
            throw new UnsupportedXcsp3ConstraintException("cumulative requires a <= constant condition: " + id);
        }
        List<Variable<Integer>> starts = toVariableList(origins);
        List<Integer> durations = Arrays.stream(lengths).boxed().toList();
        List<Integer> resources = Arrays.stream(heights).boxed().toList();
        addOrReify(CumulativeConstraint.of(starts, durations, resources, (int) val.k), id);
    }

    // ---- circuit ----------------------------------------------------------------------------------------------

    /**
     * XCSP3's {@code circuit} is a <em>sub</em>-circuit: a node may sit out by pointing at itself,
     * and only the remaining nodes need form one circuit. It therefore maps to
     * {@link SubCircuitConstraint}, not to {@link CircuitConstraint}, whose Hamiltonian
     * (MiniZinc) reading admits no self-loops and rejects valid instances outright — see
     * <a href="../../../../../../../docs/adr/0027-xcsp3-circuit-is-a-sub-circuit.md">ADR-0027</a>.
     */
    @Override
    public void buildCtrCircuit(String id, XVarInteger[] list, int startIndex) {
        int offset = -startIndex;
        List<Variable<Integer>> successors = Arrays.stream(list).map(v -> shiftVariable(v, offset)).toList();
        addOrReify(SubCircuitConstraint.of(successors), id);
    }

    /**
     * The size-constrained forms of {@code circuit}, which additionally pin how many nodes the
     * circuit runs through. Rejected explicitly rather than left to the library's own
     * "not overridden" failure, so the message names the construct; supporting them needs a
     * circuit-length term {@link SubCircuitConstraint} does not carry.
     */
    @Override
    public void buildCtrCircuit(String id, XVarInteger[] list, int startIndex, int size) {
        throw new UnsupportedXcsp3ConstraintException("circuit with a fixed size is not supported: " + id);
    }

    @Override
    public void buildCtrCircuit(String id, XVarInteger[] list, int startIndex, XVarInteger size) {
        throw new UnsupportedXcsp3ConstraintException("circuit with a variable size is not supported: " + id);
    }

    // ---- binPacking -------------------------------------------------------------------------------------------

    @Override
    public void buildCtrBinPacking(String id, XVarInteger[] list, int[] sizes, Condition condition) {
        if (!(condition instanceof ConditionVal val) || val.operator != TypeConditionOperatorRel.LE) {
            throw new UnsupportedXcsp3ConstraintException("binPacking requires a shared <= constant capacity condition: " + id);
        }
        int minBin = Arrays.stream(list).mapToInt(v -> boundsByName.get(v.id())[0]).min().orElseThrow();
        int maxBin = Arrays.stream(list).mapToInt(v -> boundsByName.get(v.id())[1]).max().orElseThrow();
        if (minBin != 0) {
            throw new UnsupportedXcsp3ConstraintException("binPacking requires 0-indexed bin variables: " + id);
        }
        List<Variable<Integer>> bins = toVariableList(list);
        List<Integer> weights = Arrays.stream(sizes).boxed().toList();
        List<Integer> capacities = Collections.nCopies(maxBin + 1, (int) val.k);
        addOrReify(BinPackingConstraint.of(bins, weights, capacities), id);
    }

    /**
     * {@code binPacking} with one capacity per bin ({@code <limits>}). Exact {@code <loads>}, and a
     * bin variable that can name a bin outside {@code capacities}, are unsupported.
     */
    @Override
    public void buildCtrBinPacking(String id, XVarInteger[] list, int[] sizes, int[] capacities, boolean loads) {
        if (loads) {
            throw new UnsupportedXcsp3ConstraintException("binPacking with exact loads is not supported: " + id);
        }
        int minBin = Arrays.stream(list).mapToInt(v -> boundsByName.get(v.id())[0]).min().orElseThrow();
        int maxBin = Arrays.stream(list).mapToInt(v -> boundsByName.get(v.id())[1]).max().orElseThrow();
        if (minBin < 0 || maxBin >= capacities.length) {
            throw new UnsupportedXcsp3ConstraintException("binPacking bins must index its limits from 0: " + id);
        }
        addOrReify(BinPackingConstraint.of(toVariableList(list), Arrays.stream(sizes).boxed().toList(),
                Arrays.stream(capacities).boxed().toList()), id);
    }

    // ---- instantiation ----------------------------------------------------------------------------------------

    /**
     * Pins {@code list[i] == values[i]} for every {@code i} -- a fixed (possibly partial) assignment,
     * typically used for a puzzle's "givens". Unreified, decomposes into one {@code equalsConstraint}
     * per pair added directly (rather than through {@link #addOrReify}) -- narrowing each variable's
     * domain directly instead isn't an option, since {@link #builder} has already accepted that
     * variable's original declared domain by the time this callback runs. Reified, "the whole fixed
     * assignment holds" genuinely needs one {@link Constraint} object standing for the conjunction of
     * every pin -- {@link ValueConjunctionConstraint} exists specifically for this shape (see its own
     * Javadoc): a single real {@link Propagatable} object, unlike
     * the {@code AndConstraint.of(Set.of(UnaryValueConstraint...))} this used to build, which silently
     * dropped every conjunct's propagation ({@code UnaryConstraint} isn't itself {@code Propagatable},
     * and {@link AndConstraint#propagate} skips any conjunct that isn't).
     */
    @Override
    public void buildCtrInstantiation(String id, XVarInteger[] list, int[] values) {
        List<Variable<Integer>> vars = toVariableList(list);
        if (currentReification == null) {
            for (int i = 0; i < vars.size(); i++) {
                builder.equalsConstraint(vars.get(i), values[i]);
            }
            return;
        }
        Map<Variable<Integer>, Integer> literals = new LinkedHashMap<>();
        for (int i = 0; i < vars.size(); i++) {
            literals.put(vars.get(i), values[i]);
        }
        addOrReify(ValueConjunctionConstraint.of(literals, Operator.EQ), id);
    }

    // ---- objectives -----------------------------------------------------------------------------------------------

    @Override
    public void buildObjToMinimize(String id, XVarInteger x) {
        objective = LinearObjective.builder().coefficient(variableFor(x), 1.0).build();
        maximize = false;
    }

    @Override
    public void buildObjToMaximize(String id, XVarInteger x) {
        // Minimizing -x is the same problem as maximizing x; see buildSumObjective's own Javadoc
        // for why negating the coefficient at construction (keeping this a genuine LinearObjective)
        // rather than wrapping it in a negating lambda is what makes this sound and LP-fast-path-eligible.
        objective = LinearObjective.builder().coefficient(variableFor(x), -1.0).build();
        maximize = true;
    }

    /** A single expression, folded as a one-term sum: every non-linear part becomes an auxiliary variable. */
    @Override
    @SuppressWarnings("unchecked")
    public void buildObjToMinimize(String id, XNodeParent<XVarInteger> tree) {
        objective = buildExpressionObjective(id, TypeObjective.SUM, new XNode[]{tree}, new int[]{1}, false);
        maximize = false;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void buildObjToMaximize(String id, XNodeParent<XVarInteger> tree) {
        objective = buildExpressionObjective(id, TypeObjective.SUM, new XNode[]{tree}, new int[]{1}, true);
        maximize = true;
    }

    @Override
    public void buildObjToMinimize(String id, TypeObjective type, XVarInteger[] list) {
        objective = buildArrayObjective(id, type, list, null, false);
        maximize = false;
    }

    @Override
    public void buildObjToMaximize(String id, TypeObjective type, XVarInteger[] list) {
        objective = buildArrayObjective(id, type, list, null, true);
        maximize = true;
    }

    @Override
    public void buildObjToMinimize(String id, TypeObjective type, XVarInteger[] list, int[] coeffs) {
        objective = buildArrayObjective(id, type, list, coeffs, false);
        maximize = false;
    }

    @Override
    public void buildObjToMaximize(String id, TypeObjective type, XVarInteger[] list, int[] coeffs) {
        objective = buildArrayObjective(id, type, list, coeffs, true);
        maximize = true;
    }

    @Override
    public void buildObjToMinimize(String id, TypeObjective type, XNode<XVarInteger>[] trees) {
        objective = buildExpressionObjective(id, type, trees, unitCoefficients(trees.length), false);
        maximize = false;
    }

    @Override
    public void buildObjToMaximize(String id, TypeObjective type, XNode<XVarInteger>[] trees) {
        objective = buildExpressionObjective(id, type, trees, unitCoefficients(trees.length), true);
        maximize = true;
    }

    @Override
    public void buildObjToMinimize(String id, TypeObjective type, XNode<XVarInteger>[] trees, int[] coeffs) {
        objective = buildExpressionObjective(id, type, trees, coeffs, false);
        maximize = false;
    }

    @Override
    public void buildObjToMaximize(String id, TypeObjective type, XNode<XVarInteger>[] trees, int[] coeffs) {
        objective = buildExpressionObjective(id, type, trees, coeffs, true);
        maximize = true;
    }

    /**
     * A {@code <minimize>}/{@code <maximize>} over expressions. A sum folds each term by {@link
     * #foldExpressionTerm} into a {@link LinearObjective}, negated for {@code maximize} as {@link
     * #buildSumObjective} does; an unweighted maximum turns each term into a variable by {@link
     * #termVariable} for {@link #maxObjective}. Every other aggregation is unsupported.
     */
    private LinearObjective buildExpressionObjective(String id, TypeObjective type, XNode<XVarInteger>[] trees,
                                                     int[] coeffs, boolean maximizing) {
        if (type == TypeObjective.MAXIMUM && Arrays.stream(coeffs).allMatch(c -> c == 1)) {
            return maxObjective(Arrays.stream(trees).map(tree -> termVariable(tree, id)).toList(), maximizing);
        }
        if (type != TypeObjective.SUM) {
            throw new UnsupportedXcsp3ConstraintException(
                    "Only sum-type and unweighted maximum-type expression objectives are supported, got: " + type);
        }
        LinearTerms terms = foldExpressionTerms(trees, coeffs, id);
        double sign = maximizing ? -1.0 : 1.0;
        LinearObjective.LinearObjectiveBuilder linearObjectiveBuilder = LinearObjective.builder().constant(sign * terms.offset());
        terms.coefficients().forEach((variable, coefficient) -> linearObjectiveBuilder.coefficient(variable, sign * coefficient));
        return linearObjectiveBuilder.build();
    }

    /**
     * Dispatches a {@code <minimize>}/{@code <maximize>} array objective by its {@link
     * TypeObjective} aggregation kind: {@link TypeObjective#SUM} via {@link #buildSumObjective},
     * {@link TypeObjective#MAXIMUM} via {@link #buildMaxObjective}. Every other kind ({@code
     * PRODUCT}, {@code MINIMUM}, {@code NVALUES}, {@code LEX}, {@code EXPRESSION}) is out of MVP
     * scope.
     */
    private LinearObjective buildArrayObjective(String id, TypeObjective type, XVarInteger[] list, int[] coeffs, boolean maximizing) {
        return switch (type) {
            case SUM -> buildSumObjective(list, coeffs, maximizing);
            case MAXIMUM -> buildMaxObjective(list, coeffs, maximizing);
            default -> throw new UnsupportedXcsp3ConstraintException(
                    "Only sum/maximum-type array objectives are supported, got: " + type);
        };
    }

    /**
     * Builds a {@link LinearObjective} from a {@code <minimize type="sum">}/{@code <maximize
     * type="sum">} array. For {@code maximize}, negates every coefficient at construction time
     * (minimizing {@code -sum} is the same problem as maximizing {@code sum}) rather than wrapping
     * a positively-signed {@link LinearObjective} in a lambda that negates its <em>result</em>: a
     * lambda is never {@code instanceof LinearObjective}, so {@link BranchAndBoundSolver} would
     * fall back to pruning directly off {@link LinearObjective#applyAsDouble}'s own "unassigned
     * contributes 0" convention -- sound for {@code minimize} under non-negative
     * coefficients/domains, but never sound once negated for {@code maximize} (the fill it would
     * need there is each variable's domain <em>maximum</em>, not zero, to stay a valid bound).
     * Negating the coefficients up front sidesteps that distinction entirely: {@link
     * LpModelBuilder}'s LP relaxation (which {@code instanceof
     * LinearObjective} unlocks in {@link BranchAndBoundSolver}) reads each variable's real domain
     * bounds directly from the {@link io.github.rcrida.jcsp.ConstraintSatisfactionProblem} rather
     * than going through {@code applyAsDouble}'s fill convention at all, so it's sound for any
     * coefficient or domain sign -- no non-negativity precondition needed for either direction.
     */
    private LinearObjective buildSumObjective(XVarInteger[] list, int[] coeffs, boolean maximizing) {
        LinearObjective.LinearObjectiveBuilder linearObjectiveBuilder = LinearObjective.builder();
        for (int i = 0; i < list.length; i++) {
            double coefficient = coeffs == null ? 1.0 : coeffs[i];
            linearObjectiveBuilder.coefficient(variableFor(list[i]), maximizing ? -coefficient : coefficient);
        }
        return linearObjectiveBuilder.build();
    }

    /**
     * Builds a {@link LinearObjective} from a {@code <minimize type="maximum">}/{@code <maximize
     * type="maximum">} array: a fresh auxiliary variable {@code max}, linked to {@code list} via
     * {@code maxConstraint(list, EQ, max)} (added directly to {@link #builder}, the same
     * "definition, not a proposition" pattern {@link #applyNValuesCondition} uses for its own
     * {@code count} auxiliary -- never reified), then minimized/maximized the same way a
     * single-variable objective would be. {@code max}'s own domain bounds are the tightest
     * a-priori range {@code max(list)} can actually take -- {@code [max_i(min_i), max_i(max_i)]},
     * i.e. the largest of every listed variable's own minimum through the largest of every listed
     * variable's own maximum; see {@link MaxVariableConstraint#propagate}'s own Javadoc for why
     * that's the exact achievable range rather than just a loose over-approximation. The auxiliary
     * variable's name is a fixed {@code "$max"} rather than {@code id + "$max"} the way {@link
     * #applyNValuesCondition}'s own auxiliary is derived from its constraint's {@code id} --
     * unlike a constraint, an XCSP3 objective doesn't reliably carry one ({@code id} is {@code
     * null} for an objective with no explicit {@code id} attribute), and a fixed name is safe
     * regardless since XCSP3 permits at most one objective per instance.
     */
    private LinearObjective buildMaxObjective(XVarInteger[] list, int[] coeffs, boolean maximizing) {
        if (coeffs != null) {
            throw new UnsupportedXcsp3ConstraintException("Weighted maximum-type array objectives are not supported");
        }
        return maxObjective(toVariableList(list), maximizing);
    }

    private LinearObjective maxObjective(List<Variable<Integer>> list, boolean maximizing) {
        int maxLo = list.stream().mapToInt(v -> boundsByName.get(v.getName())[0]).max().orElseThrow();
        int maxHi = list.stream().mapToInt(v -> boundsByName.get(v.getName())[1]).max().orElseThrow();
        Variable<Integer> max = builder.createVariable("$max", IntRangeDomain.of(maxLo, maxHi));
        builder.maxConstraint(new LinkedHashSet<>(list), Operator.EQ, max);
        return LinearObjective.builder().coefficient(max, maximizing ? -1.0 : 1.0).build();
    }
}
