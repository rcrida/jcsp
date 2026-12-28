# 0096. A constraint derives what it needs when it is built

**Status**: Accepted

## Context

A constraint belongs to a problem, and problems share it: every problem derived from one, and every
solve running at the same time over them. Yet seventeen constraint classes built derived structures
on first use (a table's support index, an automaton's transition arrays, a reified body's negation)
and kept them in `AtomicReference` fields. `AllDiffConstraint` went further and kept its last
matching on itself, a hint each call overwrote. A race there costs time, not correctness, but the
class was no longer what it claimed to be, and the hint followed whichever node the constraint last
ran at rather than the search tree.

About twenty other fields were mutable by accident. They were written in the `@Value` style, with no
modifiers, in classes that use `@SuperBuilder` and `@EqualsAndHashCode` instead of `@Value`, so they
were package-private and not final.

## Decision

A constraint changes nothing after construction.

- What a propagation learns goes in an `IncrementalPropagatable` state, kept with the domains
  ([ADR-0085](0085-incremental-propagator-state-is-handed-over-with-the-domains.md)).
  `AllDiffConstraint`'s matching moved there.
- What a constraint derives from its own fields is computed when it is built. A field derived from
  superclass fields alone, such as `CountConstraint`'s scope, is a field initialiser: the superclass
  constructor has set them by then. A field derived from one builder field is set by that field's
  setter, through a setter the builder declares private
  ([ADR-0097](0097-variable-target-constraints-share-a-base.md)). Any other derived field is set by
  the class's own `BuilderImpl.build()`. That method builds a draft to read the normalised fields
  from, passes what they determine to the private setter, and builds again. Lombok generates neither
  the setter nor `build()` when the class declares them.
- `constraints/lombok.config` makes every field in the package private and final unless marked
  `@NonFinal` or `@PackagePrivate`. Those markers now say where mutation is meant: propagator states,
  flow and matching scratch, the table residues.
- `ArchitectureTest#constraintsHoldNoMutableState` rejects a non-final, volatile, atomic or
  concurrent-map field on any `Constraint`, wherever it is declared. Lombok's `$hashCodeCache` is
  exempt: it is an idempotent write of a value equality already fixes.

## Rejected alternatives

- **A hand-written builder constructor.** `@SuperBuilder` always generates
  `protected Foo(FooBuilder<?, ?> b)`, and a second one with that signature does not compile.
- **A field initialiser for every derived field.** It runs before the generated constructor assigns
  the class's own fields, so it sees only the superclass's.
- **A memoising supplier.** It is the same lazy mutation behind another name.
- **Moving derived structures into the propagator state.** A state is read afresh wherever the domains
  carry none, so a table's index would be rebuilt there; derived data needs no undo, only one build.

## Consequences

- Building is eager: a constraint that is never propagated still pays for its index, and a reified
  constraint builds its body's negation. Negating is bounded, since each negation is of a strictly
  smaller part. On table-, reified-, count- and regular-heavy instances (Spot5, CrosswordDesign,
  WarOrPeace, PegSolitaireTable, Pentominoes, Slant, ItemsetMining, RotatingRostering, Rlfap) the
  answers and node counts were unchanged and times were equal or slightly better: Spot5-mini-0054
  16.8s → 16.3s, from reading a field instead of an `AtomicReference`.
- One exception stands: the residues of `TupleSupportIndex` and `BinaryTableSupport`, the word where
  each value last found support and the tuple last found live. Each is a hint, only ever where a
  search starts, so a stale or raced one costs time and never an answer. Neither class is a
  `Constraint`, so the rule does not see them; their fields say `@NonFinal`. The cells
  `TupleSupportIndex#noneLive` tests that tuple by are read through the table's own tuples, built
  with it, rather than a row array built on first use; Slant's node rate was unchanged.

## Residues in the propagator state: measured and rejected

Moving the residues into the tables' `IncrementalPropagatable` state, with reified and implication
constraints carrying their body's state, kept every answer and node count, but cost throughput:

- A hint pays only when every call updates the same one. Copied into each node's state, each copy
  drifts on its own, and a state that is not carried (a restart's root, a subproblem's) starts again
  from nothing. Slant-07, whose reified tables test violation through the tuple last found live,
  explored 0.5–0.9M nodes in 60s against 2.1–2.4M.
- Sharing the hints between copies instead recovered most of that (1.7M), but only if two- and
  three-variable tables keep a state, and handing thousands of states over at every node cost more
  than the tables' own work: Takuzu-mini-120 +55%, Spot5-mini-0054 +25%, PegSolitaireTable +10%,
  with `PropagatorStates#handOver` and `DomainMap#withAll` taking a fifth of Takuzu's samples. That
  bookkeeping is why small tables never kept a state.
- Without hints at all, value residues are worth 0.5% over the table-heavy instances (Pentominoes-05-24
  9%), and the tuple last found live about half of Slant-07's node rate.
