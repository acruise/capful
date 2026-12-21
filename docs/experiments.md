# Notes on the experiments

These notes record the experiments from which the library was extracted: what the Scala compiler retains, infers and checks of each way of writing down what an expression reads and what effects it has, what the encoding by capabilities costs and gains at the point of use, and what further support from the compiler would remove the costs. The experiments were made against Scala 3.7.3. Every statement below about what the compiler accepts, rejects, infers or prints is checked by a test of the library unless it is marked as not exercised.

The experiments began in the `expression-sketch` module of [iceberg-indexing-ecosystem](https://github.com/acruise/iceberg-indexing-ecosystem), whose README compares the encoding with context parameters alone, with union types and with rows carried in the type parameters of a wrapper.

## The encoding

The library is the encoding in which both sets are checked, which is spelling 8 of [Annotations and capture sets at a binding](#annotations-and-capture-sets-at-a-binding) with the effects of [An effect with a parameter](#an-effect-with-a-parameter) and the records of [Records](#records). An expression is an ordinary Scala term. What it reads from its context is a capability that holds the value read, and the set of those capabilities is the capture set of the expression. Each effect is a capability as well, required as a context parameter and supplied by the handler that discharges it. The type `(CanBeNull, CanFail[DivideByZero]) ?->{tz, clock} Int` therefore states that an expression may be null, may fail by division, and reads the zone and the clock.

## Capture sets

`ClockSuite` records the mechanism on which the library rests, which the compiler provides under capture checking. If a context parameter is made a capability, the compiler infers for each closure the set of capabilities that it uses, and the set accumulates through calls: a closure that reads the clock and calls a closure that reads the zone has both in its capture set, and it is rejected where it is declared to use the clock alone. A value that the closure has produced does not carry the set. The requirement of an application is thereby inferred as the union of the requirements of its parts, for expressions written as ordinary closures, without a wrapper and without a declaration at each level.

The correspondence stops in three places.

1. A capture set holds references to particular capabilities, not types, so a grade or a release cannot be recorded in it.
2. A capability created inside an expression, which would be the counterpart of a binding, is not removed from the capture set. The set records an unnamed capability in its place. This holds where the capability is made by its constructor; one that a factory method returns to a `val` of inferred type leaves the set empty, which the README records as limit 10.
3. Effects appear in a capture set only when they are encoded as capabilities, as `Null.scala` encodes null.

## Annotations and capture sets at a binding

`examples/Spellings.scala`, among the fixtures of the tests, is an experiment in syntax for an arrangement in which an expression remains an ordinary Scala term and its sets are written where the expression is bound to a `val`. The package `annotations` defines two annotations. `@reads(...)` holds the coeffect set, and its arguments are references to capabilities, as the elements of a capture set are; `@raises[...]` holds the effect set, and its argument is a union of labels. A nested object, `strict`, defines the same pair as refining annotations, under which an annotated type is a proper subtype of the type beneath it.

The method `spellings` states one fact about one expression (it reads the zone, the release and the clock, and it may be null) in each form that the compiler accepts. The library does not verify an annotation against the expression that it describes. That verification would be a flow-sensitive analysis, which has not been attempted, and the purpose of the experiment is to establish what such an analysis would find already in place as of Scala 3.7.3.

| | Spelling | Example | Inferred by the compiler | Checked by the compiler |
|---|---|---|---|---|
| 1 | Annotation on the definition | `@reads(tz, db, clock) @raises[MayBeNull] val e = …` | No | No |
| 2 | Annotation on the type | `val e: A @reads(tz, db, clock) @raises[MayBeNull] = …` | For later bindings, with the exceptions below | No |
| 3 | Annotation on the expression | `val e = (… : @reads(tz, db, clock))` | As 2 | No |
| 4 | Refining annotation on the type | `A @strict.raises[MayBeNull]` | For an alias | By equality of the annotation as written |
| 5 | Capture set on a result | `Tagged[A]^{tz, db, clock}` | No | On later uses of the result |
| 6 | Capture set on a closure | `() ->{tz, db, clock} A` | Yes | Yes |
| 7 | Capture set with an effect annotation | `(() ->{tz, db, clock} A) @raises[MayBeNull]` | The coeffects | The coeffects |
| 8 | Context function with a capture set | `CanBeNull ?->{tz, db, clock} A` | The coeffects | Both sets |

### Retention

All of the annotations are available to a later analysis. `Declared.of` is a macro that returns, for a reference to a `val`, the annotations of its definition, the annotations of its type and the type beneath them, and the tests use it to observe each of the following.

- An annotation on a definition belongs to the symbol and does not change the type, so it does not accompany the value into another binding.
- An annotation on a type, or on an expression whose type is then inferred for the `val`, belongs to the type. An annotation on a literal is the exception, since it is lost when the type of the `val` is inferred.
- A capture set that is written in a type is itself an annotation, `retains`, with the union of the captured references as its argument, and the macro reads it as it reads the others. A capture set that the compiler infers is not visible to a macro, because capture checking runs after macros expand.
- A reference to a capability in an annotation does not add the capability to the capture set of an enclosing closure, so the annotations can be written under capture checking without affecting it.

### Inference of annotated types

An ordinary annotation on a type is preserved where the type is inferred through an alias, a call of a generic method or a constructor such as `List` or a tuple. It is dropped by an operator, whose result type is that of its declaration: for `b` of type `Int @reads(tz)`, the type of `b + 1` is `Int`. Neither behavior depends on what the annotation means.

The case that a flow-sensitive analysis would have to correct is a conditional. For `b` of type `Int @reads(tz)` and `k` of type `Int @reads(clock)`, the type inferred for `if flag then b else k` is `Int @reads(tz)`, and with the branches exchanged it is `Int @reads(clock)`. The compiler treats the two annotated types as equivalent and keeps the first, where the set of a conditional ought to be the union of the sets of its branches. For the same reason an ordinary annotation is not checked at all: a value of type `Int @raises[MayBeNull]` is accepted where `Int @raises[Nothing]` is declared.

A refining annotation behaves differently in each respect, and none of the differences supplies the missing rule.

1. A conditional whose branches carry different refining annotations has the unannotated type, which loses both sets but does not assert a wrong one.
2. A value acquires a refining annotation only by a cast. An unannotated value, or an expression ascribed with the annotation, is rejected where the annotated type is required, and an annotated value is accepted where the unannotated type is required.
3. Two refining annotations are compared by equality. `Int @strict.raises[MayBeNull]` is rejected where `Int @strict.raises[MayBeNull | MayFail[InvalidCast]]` is required, so the subset order on effect sets is not available.
4. The equality is that of the annotation as written. An annotation that was reached by instantiating a type parameter is rejected where the same annotation is written out, in a message whose found and required types print identically.

### Capture sets on values

`ClockSuite` records that an evaluated result does not carry the capture set of the closure that produced it. That holds for what the compiler infers, but a capture set may be declared on a result if the type of the result is not one that the compiler knows to be pure. `Int^{tz}` is rejected with the message that a capture set on a pure type "makes no sense", while `Tagged[Int]^{tz, clock}`, for a class `Tagged` declared in the module, is accepted and is enforced where the result is used later. The declaration is not verified against the computation, since a result declared with `{clock}` alone is accepted when the zone was read as well.

Spelling 8 is the only one in which the compiler checks both sets. The effect is the parameter of a context function, as in `Null.scala`, and the coeffects are the capture set of that function. An expression that reads a capability outside the declared set is rejected, as is a use of the expression where a `CanBeNull` is not in scope, and `coalesce` discharges the effect and leaves the capture set as it was.

### Selection of a value

An annotation or a capture set describes a read, and a coeffect that selects a value (the clock, the zone, a field of a record) also needs a route by which the value arrives. The library's `TzCap`, `TzdbCap` and `ClockCap` hold the values, so the route is the capability: it is a parameter of `spellings`, where it is bound, and every definition beneath that captures it lexically. The label in a capture set is then the reference through which the value is obtained, and the release, which a capture set cannot hold as a type, is available in the type of the capability to which the set refers, `TzdbCap["2026b"]`. This qualifies the first of the three limits listed under [Capture sets](#capture-sets). A definition outside the lexical scope of the binding still has to take the capability as a parameter.

The selection has to be a call of a method. The compiler does not count the read of a pure `val` of a capability as a use of the capability: `() => open.n` is accepted as a pure function where `n` is a public `val` of type `Int`, and `() => open.m` has the capture set `{open}` where `m` is a method that returns the same field. The library's capabilities therefore keep their values private and return them from methods.

### Records

The read of a field needs the record as the read of the clock needs the clock, and it raises the further question of granularity, since the useful coeffect is the field that was read, which a reference to the whole record does not identify. Three representations were tried.

- A class that holds each field as a `val` whose type is a capability. A capture set may then contain a path to a field: `() => event.city.get` has the type `() ->{event.city} String` and is rejected where `{event.ts}` is declared. Selection is by name only, and the class is declared by hand for each record type.
- A named tuple of capabilities, which permits selection by name and by position. Its reads are not tracked: `() => row.ts.get` and `() => row(0).get` are accepted as pure functions, and a capture set that refers to the tuple is rejected because "its capture set is empty".

- `Lifted[T]`, which derives the first representation's interface for any case class `T` without a macro. It is a `Selectable` whose fields are those that the library computes for `T` as a named tuple, each wrapped in `FieldCap`, so that `rec.city` has the type `FieldCap[String]`, and a method `at` selects by position with the type of the field at that position. A read through it is tracked, by name and by position, but as a use of the record: the closure has the capture set `{rec}`, and `{rec.city}` is rejected because a selection through `Selectable` is "not an immutable path". The record holds the plain values and makes a capability at each selection, because capture checking rejects a collection whose elements are capabilities.

| Representation | Selection | Reads tracked | Granularity of the capture set | Declared |
|---|---|---|---|---|
| Class with a `val` for each field | By name | Yes | The field | By hand for each record type |
| Named tuple of capabilities | By name and by position | No | | By its type |
| `Lifted[T]` | By name and by position | Yes | The record | Derived from the case class |

A record abstraction with selection by name or by position and a coeffect for each field is therefore not obtained from any of the three under capture checking at present. The first representation has the granularity and would have to be generated for each record type, which the library does not attempt.

## An effect with a parameter

Failure is the library's example of an effect that takes a parameter, which is the kind of the failure. `Failure.scala` declares the capability `CanFail[-E]` in the manner of `Null.scala`: a function that may fail with kind `E` requires a `CanFail[E]`, and a handler discharges the effect by supplying one. The kind `DivideByZero` and the function `divide` that fails with it are the library's, in `Arithmetic.scala`; the kind `InvalidCast` and its `cast` are among the fixtures of the tests.

The discharge is modeled on SQL's `try_cast`, which has two properties.

1. The discharge exchanges one effect for another. A handled failure becomes an absent value, so the result has the null effect, which `coalesce` can then discharge, and the handler requires a `CanBeNull` of its caller.
2. The discharge covers the conversion and does not cover its argument. `tryCast` takes its argument by value, so the argument is evaluated in the caller's context, and a failure in it (an invalid cast included) still requires a capability of the caller.

`Failure.scala` defines the general handlers from which `tryCast` is built. Each discharges a failure of a stated kind raised anywhere in its body, and they are named for the methods of `Option` to which they correspond.

| Handler | A failure in the body becomes | Required of the caller |
|---|---|---|
| `getOrElse[E, A](body, default)` | The default, evaluated in the caller's context | A `CanFail[E]` only if the default may itself fail |
| `orElse[E, A](body, alternative)` | The alternative, which may fail in the same way | A `CanFail[E]`, whether or not the alternative uses it |
| `orNull[E, A](body)` | An absent value | A `CanBeNull` |

`getOrElse` is the primitive. `orNull` is `getOrElse` with `absent` as the default, and `tryCast` is `orNull[InvalidCast, Int]` around the conversion alone. `orElse` adds only a declaration to `getOrElse`: because the default is evaluated in the caller's context, `getOrElse` already admits a default that fails, and `orElse` differs in requiring the capability unconditionally, as `Option.orElse` returns an `Option` whatever its argument.

The parameter behaves as follows.

- The capability is contravariant in the kind, as `scala.CanThrow` is in the exception, so one capability of type `CanFail[InvalidCast | DivideByZero]` serves an expression that may fail with both kinds.
- A handler is selective. `orNull[InvalidCast, Int](divide(6, 0))` is rejected because a `CanFail[DivideByZero]` is not in scope.
- With a handler for each kind, one nested inside the other, a failure reaches the handler of its own kind and passes through the other, because each failure carries the identity of the capability that raised it.
- Under capture checking a closure that uses the capability cannot leave its handler, as with `coalesce`. Two effects may be the parameters of one context function beside a capture set, `(CanBeNull, CanFail[DivideByZero]) ?->{tz, clock} Int`, and each is checked: the expression is rejected where only `CanBeNull` is declared, and discharging the failure and then null leaves a function with the capture set alone.

## Ergonomics

The following properties favor the encoding. Each is exercised by a test.

1. An expression is not wrapped. A function that only propagates an effect or a requirement, such as `lower` or `castDate`, is declared without reference to either and is called on an argument that has them.
2. The coeffect set of a closure is inferred and accumulates through calls, a call of a method of the collections library such as `map` included.
3. Both sets are checked, in one type. The order in which a context function's type lists its effects does not matter where the function is used, and an expression with fewer effects is accepted where more are allowed for.
4. A discharge is a library function of a few lines, which a user can write for a new effect, and capture checking confines the capability to the handler that created it. The kind that a handler discharges is inferred from its body.
5. The vocabulary is open. Any class may be declared a capability, with a type parameter where the effect or the context parameter has one.
6. The value that an expression selects from its context travels with the label that records the read, since both are the capability.

The costs are these. Each is exercised by a test unless it is marked otherwise.

1. A definition outside the lexical scope of a binding repeats, in a `using` clause, the capabilities that it and its callees require, for effects and for context parameters alike. Only a closure has its coeffect set inferred.
2. The effect half of a type is written by hand. An expression that has an effect is rejected where the capability is not in scope, so a `val` that holds such an expression unevaluated needs a declared context function type. The alias `raises` shortens the declaration of one effect, so that `Int raises DivideByZero` stands for the `using` clause in the result type of a definition or the type of a `val`, in the form of the standard library's `throws`. Two aliases cannot be nested under capture checking, because the inner context function captures the parameter of the outer, so an expression with two effects has a context function type with two parameters, written out.
3. A read has to be a call of a method. The read of a pure `val` of a capability is not tracked, so the encoding depends on a convention, private fields, which the compiler does not enforce.
4. A capture set refers to variables and cannot refer to types. A signature states its set in terms of the names of its parameters, and a capability that is created inside an expression, as a binding would create one, is not removed from the set and appears there as an unnamed capability.
5. An evaluated result does not carry the set under which it was computed, unless its type is a class that the compiler does not know to be pure and the set is declared by hand.
6. A record has a capture set for each field only where a class is written by hand for the record type. The derived record tracks a read as a use of the whole record.
7. The scope of a discharge depends on how the handler takes its argument. `tryCast` takes a value, and `orNull` takes a context function, and the difference is not visible at a call.
8. A rejection for an excess coeffect prints two function types, with notation internal to capture checking (`^?`, `cap.rd`, `contextual$1`) among them. A rejection for a missing effect or an unbound context parameter is better served: each capability of the library carries an `implicitNotFound` annotation, so the report states what the expression reads or may do and how to proceed, for example "this expression may fail with … DivideByZero: discharge it with getOrElse, orElse or orNull, or declare its type as `A raises … DivideByZero`". The message is the library's and a user's capability can carry its own.
9. The handlers are implemented with exceptions, and code that is compiled without capture checking can carry a capability out of its handler. (The consequence at run time, an exception raised after the handler that would have caught it has returned, follows from the implementation and is not among the tests.)
10. Capture checking rejects a collection whose elements are capabilities, which is why the derived record makes a capability at each selection. (This was met while the library was being written and is not among its tests.)

## Support from the compiler

The core of the encoding needs nothing from the compiler beyond capture checking itself, which is experimental as of Scala 3.7.3 and is enabled here by an import and the `-experimental` option. Inference of coeffects for closures, checked discharge and parameterized effects are all obtained from the language as it is. The further support that would remove the costs above is listed in the order in which the encoding at present depends on convention or on handwritten declarations.

1. Tracking of the read of a `val` of a capability, or a way to declare a field whose read is tracked, so that cost 3 does not rest on a convention.
2. Removal of a capability from a capture set where the capability is created inside the expression and does not leave it, which is the counterpart of a binding (cost 4).
3. Paths through a `Selectable` or a named tuple as elements of a capture set, so that a record derived from a case class has a set for each field (cost 6).
4. Inference of the capabilities that a local or private definition requires, as the capture set of a closure is inferred (costs 1 and 2). For a public definition the requirement to declare follows from the language's design, which this list does not propose to change.
5. A capture set on a result whose type is pure, inferred from the computation, so that a stored result carries what was read to compute it (cost 5). `Tagged` and the annotations are the substitutes at present, and neither is inferred.
6. Diagnostics for an excess coeffect stated in terms of the capability that is missing from the declared set, as the library's annotations already state a missing effect (cost 8).

Two matters are outside what support for capture checking would supply. A grade drawn from an open domain is not expressible in a capture set, although a release is available in the type of the capability to which the set refers. A check within one compilation does not connect a writer of a stored expression to a reader compiled separately, and a capture set that is written in a type is preserved for later tools only as the `retains` annotation that `Declared.of` reads.

