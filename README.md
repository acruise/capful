# capful

capful is a small Scala 3 library for tracking, in ordinary types, what an expression reads from its context and what effects it may have. It represents both as capabilities and relies on the compiler's capture checking to infer and check them, so that an expression remains a plain Scala term and is not wrapped in a monad or in a syntax tree.

The library is an experiment. Capture checking is experimental as of Scala 3.7.3, the only version against which the library has been built, and its rules and messages may change between releases. Nothing has been published to a repository of artifacts.

## An example

A context parameter is a class that extends `caps.Capability` and returns its value from a method. An effect is a capability that a handler supplies.

```scala
import language.experimental.captureChecking   // turns on capture checking for this file
import com.cluonflux.capful.*

// A context parameter particular to this application: the stock on hand at a warehouse. Extending
// caps.Capability makes the compiler track every closure that uses a Warehouse. The counts are held
// privately and read through a method, because the read of a public val of a capability does not
// count as a use.
final class Warehouse(counts: Map[String, Int]) extends caps.Capability:
  def onHand(sku: String): Int = counts.getOrElse(sku, 0)

// A scope in which a Warehouse is bound, as an ordinary parameter. Every value below that reads the
// stock captures `warehouse`, and its type says so, the result's included.
def example(warehouse: Warehouse): () ->{warehouse} Int =
  // `String ->{warehouse} Int` is a function from String to Int that captures `warehouse`. A pure
  // function would be `String -> Int`. The compiler infers the capture set from the body.
  val stock = (sku: String) => warehouse.onHand(sku)

  // Widgets per crate. `(A, B) ?->{warehouse} Int` is a context function: it produces an Int once a
  // CanBeNull and a CanFail[DivideByZero] are in scope, and it captures `warehouse`. CanBeNull is
  // required by `nullIf`, which makes the value absent when there are no widgets. CanFail is required
  // by the library's `divide(a: Int, b: Int): Int raises DivideByZero`, which fails when there are no
  // crates: `A raises E` is an alias for `CanFail[E] ?=> A`, and `fail[E]` inside it abandons the
  // computation and returns control to the nearest handler.
  val perCrate: (CanBeNull, CanFail[DivideByZero]) ?->{warehouse} Int =
    divide(nullIf(stock("widget"), 0), stock("crate"))

  // Handlers supply a capability and so remove an effect from the type. `orNull` supplies the
  // CanFail and turns a failure into an absent value, so it requires a CanBeNull in turn. `coalesce`
  // supplies that CanBeNull and replaces an absent value with 0. What is left is the read of the stock.
  val total: () ->{warehouse} Int = () => coalesce(orNull(perCrate), 0)
  total
```

Run against three warehouses, the example gives:

```scala
example(Warehouse(Map("widget" -> 12, "crate" -> 4)))()  // 3: twelve widgets in four crates
example(Warehouse(Map("widget" -> 12)))()                // 0: no crates, so divide fails; orNull makes that absent
example(Warehouse(Map("crate" -> 4)))()                  // 0: no widgets, so nullIf makes the count absent
```

Each of these, added to the body of `example`, is rejected by the compiler with the message shown:

```scala
// The closure reads the warehouse, so it is not a pure function.
val pureStock: String -> Int = (sku: String) => warehouse.onHand(sku)
// error: Found:    (sku: String) ->{warehouse} Int

// The failure is left out of the type, but `divide` still requires a CanFail.
val unhandled: CanBeNull ?->{warehouse} Int = divide(nullIf(stock("widget"), 0), stock("crate"))
// error: this expression may fail with com.cluonflux.capful.DivideByZero

// Absence is discharged, and the failure is not.
val forgotten: () ->{warehouse} Int = () => coalesce(perCrate, 0)
// error: this expression may fail with com.cluonflux.capful.DivideByZero

// The closure would use the capability that coalesce supplies after coalesce has returned.
val later: () ->{warehouse} Int = coalesce(() => nullIf(stock("widget"), 0), () => 0)
// error: cannot be included in outer capture set
```


## Why track this at all

What a piece of code reads and what it may do decide what you can safely do with it. A function that depends only on its arguments can be memoized, run in parallel, retried, moved, or tested without a fixture. One that reads the clock, the locale, a configuration or a connection can do none of those without care, and the care depends on knowing what it reads. One that may fail or return nothing cannot be hoisted out of the branch that guarded it.

In most code bases these facts live in names, comments and conventions: a function called `pure…`, a note that something is "safe to cache", a rule that tests inject the clock. They are as accurate as the last person who edited the implementation. A helper that starts to consult the default time zone keeps its old reputation until someone notices, and the error shows up as a flaky test or a stale cache rather than as a failure to compile.

capful makes the compiler derive these facts from the code itself. A read of the clock is a use of the clock's capability, so it appears in the type of every closure that makes it, directly or through a call; a possible failure is a required context parameter, so it cannot be dropped without a handler. For reads that go through a capability, the description and the implementation cannot drift apart, because there is no separate description. Reads that bypass capabilities, such as a direct call of `System.currentTimeMillis`, are a gap; see limit 7 below.

The library grew out of work on expression evaluation for table indexing in [iceberg-indexing-ecosystem](https://github.com/acruise/iceberg-indexing-ecosystem), where the stakes are concrete. Query engines record these facts by hand as flags on each operator (`deterministic`, `nullable`, `foldable` and the like), and a wrong flag means an index or a partition transform built from an expression that is not, in fact, a function of its input. The test fixtures keep that domain as a worked example, but nothing in the library is specific to it.

## Why not monads

The established way to track context and effects in Scala is to wrap the result: `Reader` or a function for what an expression reads, `Option` for absence, `Either` for failure, or an effect type such as `ZIO[R, E, A]` that carries all three. That works, and it is the better choice for most programs today.

Scala's capabilities-and-effects work, including the Caprese project and the [capture checking](https://docs.scala-lang.org/scala3/reference/experimental/cc.html) it builds on, is a principled attempt to solve the same problems in direct style. An effect is a capability that the code must hold, rather than a type that wraps its result, and the type system tracks which capabilities a value retains. capful is a small application of that design to one question: what an expression reads and what it may do. Measured against monads, the design aims to avoid these costs.

1. **Every expression changes form.** A wrapped expression is no longer an `Int` but an `F[Int]`, so arithmetic, a call of an ordinary function, and a method of the collections library each need `map`, `flatMap` or `traverse`. In the example above, `divide` takes two `Int`s and is passed `nullIf(stock("widget"), 0)` as it is, though that argument may be absent; with `Option` the call would be `nullIf(...).map(divide(_, ...))`, and with a second effect a `flatMap` as well.
2. **Effects stack in an order.** `Option[Either[E, A]]` and `Either[E, Option[A]]` are different types, and code written against one does not accept the other without a conversion. A context function's parameters, by contrast, can be listed in either order, and the compiler accepts either where the function is used.
3. **Reads are declared, not inferred.** A `Reader` or an `R` parameter records the environment that someone wrote down. Capture checking infers the set a closure actually uses, and reports the difference where a declaration is narrower.
4. **Scope is not enforced.** A wrapper can be returned, stored, or run later in a context other than the one it was built for. A capability cannot leave the handler that created it, so a closure that still needs a handler's capability cannot be returned past that handler.
5. **A syntax tree is a language of its own.** The other common alternative, building the expression as data and interpreting it, gives full control over analysis but gives up the host language: every function must be reimplemented as a node, and the compiler checks the tree's shape rather than its meaning.

The trade is that capful depends on an experimental feature of the compiler, has the limits listed below, and implements its handlers with exceptions. The [comparison](#origin) in the module it came from weighs these encodings against each other in more detail.

## Contents

| Definition | Purpose |
|---|---|
| `CanBeNull`, `absent`, `nullIf`, `coalesce` | The null effect: an absent value is signalled to the nearest `coalesce` and is never a value of the result type |
| `CanFail[-E]`, `fail`, `raises` | Failure indexed by a kind `E`; `A raises E` is the type of an expression that may fail, in the form of the standard library's `throws` |
| `getOrElse`, `orElse`, `orNull` | Handlers for a failure, named for the methods of `Option` to which they correspond |
| `DivideByZero`, `InvalidOperation`, `Overflow` | Kinds of arithmetic failure, after the exceptions of IEEE 754 |
| `NotFinite` | A double that is already infinite or NaN where a `Finite` is made from it |
| `divide` | Integer division that declares its failure rather than throwing `ArithmeticException` |
| `Finite`, `Finite(d)`, `Finite.literal`, `Finite.sin`, `sqrt`, `log`, `exp`, `pow` and the like | A double that is neither infinite nor NaN, made from a double checked at run time, which may fail with `NotFinite`, or from a constant checked at compile time, which needs no handler. Its arithmetic declares the kinds of failure by which each operation could leave the finite numbers: `+` declares `Overflow`, `/` all three, and `sin`, `cos` and `tan` none |
| `ClockCap`, `now` | The clock as a context parameter, in place of `System.currentTimeMillis` and `Instant.now`, with a system clock and a fixed one |
| `TzCap`, `LocaleCap`, `TzdbCap[V]`, `TzdbVersion` | The session's time zone and locale, and the release of the time zone database as a type (`TzdbCap["2026b"]`), each a capability in place of `ZoneId.systemDefault`, `Locale.getDefault` and the JVM's own rules; `TzdbCap.installed` checks the JVM's release against the type |
| `TimeSource`, `truncatedTo`, `Granular`, `memoize` | A view of the clock that reads the time only to a unit, from an optional offset, such as days that begin at 08:00 UTC. A coarser view's capture set is accepted where a finer one's is allowed, and not the reverse, and `memoize` evaluates a function of a view once per window, rejecting a body that reads a finer source |
| `recording`, `memoizeRecorded`, `Window` | An opt-in prototype. An evaluation gets a view of a clock source that pins the time on first read and reports afterwards whether, and in which window, the time was read; the body takes the view as its parameter and cannot read the source behind it. A result memoized this way is re-evaluated only if its evaluation read the time and the window has turned |
| `Logger`, `info`, `infoAt` | Logging with a hall pass: a logger reads the clock and writes to its sink without appearing in any capture set, so a function that logs keeps its type. A message that reads the caller's clock is the caller's read, and `infoAt("... {now}")` borrows the logger's own timestamp without handing it to user code |
| `FieldCap[A]`, `Lifted[T]` | The read of a field as a capability, and a record derived from any case class with selection by name and by position |
| `Tagged[A]` | A result on which a capture set can be declared |
| `annotations.reads`, `annotations.raises`, `annotations.strict` | Annotations that record a coeffect set and an effect set at a binding, for results of pure type |
| `annotations.Declared.of` | A macro that reads back the annotations and the declared capture set of a `val` |

The fixtures of the tests, under `src/test/scala/com/cluonflux/capful/examples`, are a worked domain: the conversion of an instant to a local date, which reads a time zone and a release of the time zone database, with a cast and a division that may fail and the discharge of SQL's `try_cast`.

## What the compiler checks, and what it does not

Each statement in this section is exercised by a test.

1. The set of capabilities that a closure reads is inferred, and it accumulates through calls, a call of a method of the collections library included.
2. An effect is required as a context parameter and is reported, where it is neither discharged nor declared, by a message that the capability's `implicitNotFound` annotation supplies.
3. A handler discharges the kind of failure that its body has, which is inferred, and a capability cannot leave its handler.
4. The order in which a context function's type lists its effects does not matter where the function is used.

The following are limits as of Scala 3.7.3.

1. The read of a pure `val` of a capability is not counted as a use, so a capability has to return its value from a method and keep the field private. The compiler does not enforce the convention.
2. A definition outside the lexical scope of a binding declares what it requires, in a `using` clause or with `raises`. Only a closure has its set inferred.
3. Two `raises` aliases cannot be nested, so an expression with two effects has a context function type with two parameters.
4. An evaluated result of a pure type cannot carry a capture set. `Tagged` and the annotations are the available substitutes, and neither is verified against the computation.
5. A record derived with `Lifted` tracks a read as a use of the whole record. A capture set for each field requires a class written by hand, with each field a `val` of type `FieldCap`.
6. The handlers are implemented with exceptions, and code compiled without capture checking can carry a capability out of its handler.
7. Nothing stops code from reaching ambient state directly: `System.currentTimeMillis`, `Instant.now()`, `ZoneId.systemDefault`, `Locale.getDefault`, `System.getenv`, `Random` and the like are undeclared context parameters, and calling one leaves no trace in a capture set. The library's `ClockCap`, `TzCap`, `LocaleCap` and `TzdbCap` are tracked alternatives for the clock, the zone, the locale and the time zone rules, but nothing makes code use them. Closing the gap would take a separate, optional check that flags references to a curated list of such symbols, and there are two places to look. For the code being compiled, a compiler plugin with a phase after the typer sees every reference already resolved, by Java's rules where they apply, to a symbol with its owner, and can report a use with its source position; a macro could do the same within the trees passed to it, but not in the definitions those trees call. For dependencies, the class files name each called method in the constant pool with its owning class, name and descriptor, so `invokestatic java/lang/System.currentTimeMillis()J` needs no name resolution. Either way part of the JVM's method resolution has to be recapitulated, because a virtual or interface call names the static type of its receiver, which may be a subclass of the listed owner or a supertype whose implementation is chosen at run time. Reflection and method handles built from strings are out of reach. No such check exists yet.
8. A method declared with `raises` costs nothing at run time: the compiler turns a method's context function result into a further parameter, so `def f(a: Int): Int raises E` compiles to the same `int f(int, CanFail)` as `def f(a: Int)(using CanFail[E]): Int`. A value of a context function type is a closure, though. A `val` of type `Int raises E` is one, and so is the body passed to `getOrElse`, `orNull` or `coalesce`, which are generic in their result, so each call of a handler allocates a closure and boxes a primitive result. `javap` without `-s` misleads here: it prints the generic signature that the compiler records, `Function1<CanFail<E>, Object> f(int)`, rather than the method's descriptor. The signature is wrong, and Java code compiled against it fails at run time; 3.9.0 corrects it.
9. Capture checking does not track a local `var`. A closure that writes or reads a variable it captures can still have a pure type, so a value can leave a computation through a variable, and a function memoized with `memoize` or `memoizeRecorded` returns a stale result if its body reads a variable that changes. `Logger.infoAt` takes a template rather than a function of the time for this reason.
10. A capability is tracked from the place where it is bound, and there are two ways of obtaining one that the compiler does not track. The first is a `val` whose type is inferred from a call of a factory method, as in `val c = ClockCap.system()`: its capture set is empty, so a closure that reads `c` is accepted as pure. The same `val` with its type written is tracked, as are a `given`, a parameter and a `val` initialized by the constructor. The second is a closure that makes its own capability, as in `() => ClockCap.system().millis`, which is accepted as pure because the closure does not use a capability from outside itself. This is an instance of limit 7, since `ClockCap.system` and the `systemDefault` methods of `TzCap` and `LocaleCap` read ambient state and do not require anything of their caller. As the library stands, a program should bind each of these once, at its entry point, as a `given` or as a `val` with a written type.

## Possible directions

These are speculative and nothing in this section is implemented.

**One capability for every exit.** An early return, a failure and an absent value all leave the computation with a value and resume at an enclosing handler; they differ only in what the handler does with the value. A single capability `Exit[-T]`, with `exit(t)` to leave and `handle(body)(h: T => A)` to discharge, would cover all three: an early return is an `Exit[A]` handled by `identity`, a failure of kind `E` is an `Exit[E]` handled by a default, and `CanBeNull` is an `Exit` of a marker type. By contravariance an `Exit[A | E1 | E2]` serves wherever any one of them is required, so one handler could discharge several kinds and match on the one that arrived, and the limit on nesting `raises` would no longer arise. A failure would carry a value, so `fail[DivideByZero]` would become `exit(DivideByZero())`. The costs are that kinds would be distinguished by type alone, and that `implicitNotFound` messages, which belong to a class, would be generic unless each kind kept a class of its own.

The implementation would naturally be `scala.util.boundary`, whose `Break` is the same stackless exception keyed by identity that capful's handlers use. As of Scala 3.7.3, however, `boundary.Label` does not extend `caps.Capability`, and a closure that breaks to a label is accepted as pure, so `Exit` would wrap a label rather than expose one. From 3.9.0 a label is a `caps.Control` and is tracked; see "Scala versions".

**More on `Finite`.** Three extensions, none of them designed yet.

- *Pseudo-infinite bounds.* An open-ended range, such as the bounds of a partition or the default of a running minimum, wants an infinity, which `Finite` excludes. `Finite.MaxValue` and its negation could stand in as named bounds, `Finite.Top` and `Finite.Bottom`, that compare as the largest and smallest values. The question is what arithmetic on them means: as plain doubles, `Top + 1` is `Top` and `Top * 2` overflows, which is consistent but not the arithmetic of infinity.
- *Equality within a tolerance.* `==` on doubles is exact, and results that are equal in mathematics often differ in the last bits. An approximate comparison, `a ~= b` within an absolute, a relative or a number-of-ulps tolerance, would be more useful, but it is not transitive, so it cannot be `equals` or back a hash, and the tolerance is itself a context the comparison reads, perhaps as a capability.
- *Commutativity.* On finite operands, `+` and `*` are exactly commutative, and so is their failure: `a + b` overflows exactly when `b + a` does. They are not associative: `(Top + Top) - Top` overflows and `Top + (Top - Top)` does not. An evaluator that reorders expressions, which is one of the reasons for tracking effects at all, could rely on the first and must not assume the second. Whether to record such laws in types, and how, is open.

**Recording every capability an evaluation reads.** `recording` covers one clock source. Recording settings as well, for a report of exactly what a result depended on, and several capabilities of different kinds at once, would take a type class over capability types, whose instances make a recording copy and query it afterwards. Capture checking in 3.7.3 rejects that at several points: a type variable cannot be instantiated to a capturing type, an instance cannot override a method whose parameter is a capability, and a collection of closures over capabilities is rejected. A macro that generates the overloads, or a later compiler, may lift the restriction; neither has been tried.

**More escape analysis.** Capture sets say what a closure may reach, which is also what it would take with it if it escaped its scope. Two uses of that are not yet tried.

- *Closures handed to other threads.* A function that starts a thread or submits a task could require its argument to capture only capabilities that are safe to share. The clock and the session settings are; a pinned view from `recording`, a recording copy, or a memo's cache are not, since each belongs to one evaluation or holds unsynchronised state. `caps.Sharable` in 3.7.3, and the classifiers of later versions, may be enough to state the requirement. A captured local `var`, the classic source of a data race, is not tracked in 3.7.3 (limit 9), so it would go undetected.
- *Caches that refresh exactly when stale.* A cache with a time to live either refreshes too often, recomputing values that have not changed, or keeps a stale value too long, so as to refresh less often. `memoizeRecorded` is exact for the clock: it knows which window its value read and refreshes only when that window has passed. The same holds for any capability that can say whether what it handed out has changed. A capability over mutable data, such as the warehouse's stock, could expose a version that a recording copy notes when it is read. A cached value would then be stale exactly when a capability it read has moved past the version it saw, and a capability it did not read could not invalidate it. Change notification would let the cache be refreshed when that happens, rather than checked on each use.
- *Invalidation by what was read, not only by time.* A signal such as "flush everything cached for tenant 337" is precise only if the cache knows which entries depended on the tenant. If the tenant is a capability, an entry's recording says whether its evaluation read the tenant and which one, so the flush can drop exactly the entries that read tenant 337. An entry that read no tenant at all was computed from shared data, can be shared between tenants in the first place, and survives every tenant's flush. The capture set gives the same answer statically: a function whose type does not capture the tenant cannot depend on it. The pattern is general: a new release of the time zone database invalidates what read a `TzdbCap`, and a change of locale what read a `LocaleCap`, and nothing else.

**Integer overflow.** `Finite` treats an overflow of a double as a failure, but integer arithmetic still wraps in silence, and `divide(Int.MinValue, -1)` returns `Int.MinValue`. Checked integer operations could declare `Overflow` as `Math.addExact` and its relatives throw it, at the cost of a second kind on `divide` and on every sum.

**Other refined types.** `Finite` is a pattern rather than a special case: an opaque type for the values of an underlying type that satisfy a predicate, a checked constructor that fails with a kind of its own, a macro for constants, and operations that declare a failure only where they can leave the set. A non-empty list fits it. `NonEmptyList.of(a, rest*)` is non-empty by construction and needs no check, `NonEmptyList(xs)` fails with `Empty`, `head`, `map` and `++` declare nothing, and `filter` and `tail` either declare `Empty` or return an ordinary `List`. Positive and non-zero numbers, which would let `divide` take a `NonZero` divisor and declare nothing, fit it too.

## Building

The build uses sbt and needs a JDK of version 17 or later; `sbt testFull` runs the tests. The library is compiled with `-experimental`, which a release compiler requires before it admits the capture checking import and which marks every definition of the library experimental in turn, so a project that uses the library needs the option as well. `-Yexplicit-nulls` is also set.

## Scala versions

The library is built against Scala 3.7.3. Capture checking changes from release to release, so moving to a later version is a decision with costs as well as benefits, and this register records both as they are found.

Reasons to move:

| Since | Change | What it would mean for capful |
|---|---|---|
| 3.9.0 | `boundary.Label` implements `caps.Control`, so capture checking tracks it | The single `Exit` capability under "Possible directions" could expose a label instead of wrapping one |
| 3.9.0 | A method whose result type is a context function gets a correct Java generic signature | A function declared with `raises` can be called from Java, and `javap` stops misreporting its signature (limit 8) |
| 3.9.0 | A refinement that names `this` in a capture set is rejected with an error instead of crashing the compiler | A user who writes one gets an error instead of a crash (see [docs/compiler-bug-report.md](docs/compiler-bug-report.md)) |

Still to check on a later version: whether capture checking tracks a captured local `var` (limit 9), whether a `val` whose type is inferred from a factory method keeps the capability (limit 10), and whether a type class over capability types is admitted (see "Recording every capability an evaluation reads").

Costs of moving:

| Since | Change | What it would mean for capful |
|---|---|---|
| 3.9.0 | `caps.Capability` is sealed: a capability class extends `caps.SharedCapability` or `caps.ExclusiveCapability` instead | Every capability class in the library, the tests and the README changes its parent, and so does every user's |

If the library comes to support more than one version at a time, the differences should live in small version-specific source trees, such as `src/main/scala-3.7` and `src/main/scala-3.9`, which define aliases and adapters that the rest of the sources use, so that the shared sources name no version-specific API. The sealing of `caps.Capability` is the first candidate: an alias for the parent of a capability class would cover the library's own classes, though not those that users write.

## Origin

The library was extracted from the `expression-sketch` module of [iceberg-indexing-ecosystem](https://github.com/acruise/iceberg-indexing-ecosystem), where the encoding was compared with several others (context parameters alone, union types, and rows carried in the type parameters of a wrapper). The README of that module records the comparison. [Notes on the experiments](docs/experiments.md) records what was tried here, with the ergonomic costs of the encoding and the support from the compiler that would remove them.

## License

Apache License 2.0; see [LICENSE](LICENSE).
