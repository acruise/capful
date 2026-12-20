# capful

capful is a small Scala 3 library for tracking, in ordinary types, what an expression reads from its context and what effects it may have. It represents both as capabilities and relies on the compiler's capture checking to infer and check them, so that an expression remains a plain Scala term and is not wrapped in a monad or in a syntax tree.

The library is an experiment. Capture checking is experimental as of Scala 3.7.3, the only version against which the library has been built, and its rules and messages may change between releases. Nothing has been published to a repository of artifacts.

## An example

A context parameter is a class that extends `caps.Capability` and returns its value from a method. An effect is a capability that a handler supplies.

```scala
import language.experimental.captureChecking
import com.cluonflux.capful.*

final class ClockCap(clock: java.time.Clock) extends caps.Capability:
  def now: java.time.Instant = clock.instant()

final class DivideByZero

def divide(a: Int, b: Int): Int raises DivideByZero =
  if b == 0 then fail[DivideByZero] else a / b

def example(clock: ClockCap) =
  // inferred: () ->{clock} Int, a function that reads the clock
  val seconds = () => clock.now.getEpochSecond.toInt

  // may be absent, may divide by zero, and reads the clock
  val ratio: (CanBeNull, CanFail[DivideByZero]) ?->{clock} Int =
    divide(nullIf(seconds(), 0), seconds() % 60)

  // discharging the failure leaves absence, and discharging absence leaves the read
  val total: () ->{clock} Int = () => coalesce(orNull(ratio), 0)
```

The compiler rejects `seconds` where it is declared to be a pure function, rejects `ratio` where either effect is left out of its type, and rejects a closure that would carry a capability out of the handler that created it.

## Contents

| Definition | Purpose |
|---|---|
| `CanBeNull`, `absent`, `nullIf`, `coalesce` | The null effect: an absent value is signalled to the nearest `coalesce` and is never a value of the result type |
| `CanFail[-E]`, `fail`, `raises` | Failure indexed by a kind `E`; `A raises E` is the type of an expression that may fail, in the form of the standard library's `throws` |
| `getOrElse`, `orElse`, `orNull` | Handlers for a failure, named for the methods of `Option` to which they correspond |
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

## Building

The build uses sbt and needs a JDK of version 17 or later; `sbt test` runs the tests. The library is compiled with `-experimental`, which a release compiler requires before it admits the capture checking import and which marks every definition of the library experimental in turn, so a project that uses the library needs the option as well. `-Yexplicit-nulls` is also set.

## Origin

The library was extracted from the `expression-sketch` module of [iceberg-indexing-ecosystem](https://github.com/acruise/iceberg-indexing-ecosystem), where the encoding was compared with several others (context parameters alone, union types, and rows carried in the type parameters of a wrapper). The README of that module records the comparison and the experiments behind the limits listed above.

## License

Apache License 2.0; see [LICENSE](LICENSE).
