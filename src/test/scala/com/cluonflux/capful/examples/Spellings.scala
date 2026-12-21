package com.cluonflux.capful
package examples

import language.experimental.captureChecking

import annotations.{reads, raises, strict}

import java.time.LocalDate

// Effect and coeffect sets written at the binding of a val, by annotations and by capture sets. `spellings`
// states one fact about one expression in each form that the compiler accepts, and AnnotationsSuite records
// what the compiler retains, infers and checks of each.
object Spellings:

  // One fact in each spelling: the expression reads the zone, the release and the clock, and may be null. The
  // capabilities are parameters of this method and of nothing beneath it. The result is the value of each
  // spelling in turn, for the test that the clock supplied here is the clock that was read.
  def spellings[V <: TzdbVersion](tz: TzCap, db: TzdbCap[V], clock: ClockCap): List[LocalDate | Null] =
    val epoch = LocalDate.EPOCH
    def day: LocalDate =
      val now = clock.now
      LocalDate.ofInstant(now, db.rulesOf(tz.zone).getOffset(now))
    def today: LocalDate | Null = { val d = day; if d == epoch then null else d }

    // 1. On the definition. The annotations belong to the symbol and its type is unchanged.
    @reads(tz, db, clock) @raises[MayBeNull] val onDefinition = today

    // 2. On the type. The annotations belong to the type and follow the value where the type is inferred.
    val onType: (LocalDate | Null) @reads(tz, db, clock) @raises[MayBeNull] = today

    // 3. On the expression, which gives the val the annotated type of (2) by inference.
    val onExpression = (today: @reads(tz, db, clock) @raises[MayBeNull])

    // 4. As refining annotations. A value enters the annotated type by a cast and by no other means.
    val refined = today.asInstanceOf[(LocalDate | Null) @strict.reads(tz, db, clock) @strict.raises[MayBeNull]]

    // 5. A capture set on an evaluated result: declared, and enforced on later uses, but not inferred.
    val tagged: Tagged[LocalDate | Null]^{tz, db, clock} = Tagged(today)

    // 6. A capture set on the unevaluated expression, which the compiler infers; the type is stated here only
    // to show it. The effect is in the result type, as a union with Null.
    val closure: () ->{tz, db, clock} LocalDate | Null = () => today

    // 7. Both: the coeffects in the capture set, which is checked, and the effects in an annotation, which is not.
    val mixed: (() ->{tz, db, clock} LocalDate) @raises[MayBeNull] = () => day

    // 8. Without annotations: the effect is the parameter of a context function, as the library has it,
    // and the coeffects are the function's capture set. Both are checked, and coalesce discharges the first.
    val contextual: CanBeNull ?->{tz, db, clock} LocalDate = nullIf(day, epoch)
    val discharged: () ->{tz, db, clock} LocalDate = () => coalesce(contextual, epoch)

    List(onDefinition, onType, onExpression, refined, tagged.value, closure(), mixed(), discharged())
