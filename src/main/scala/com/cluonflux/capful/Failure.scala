package com.cluonflux.capful

import language.experimental.captureChecking

import scala.annotation.implicitNotFound

// An effect with a parameter, as a capability: failure, indexed by its kind. A kind is any type, and is usually
// a class declared for the purpose. An expression that may fail with kind E requires a CanFail[E] in scope, and
// a handler discharges the effect by supplying one.
//
// A discharge does not always make the expression total. With orNull a handled failure becomes an absent value,
// so the handler requires a CanBeNull of its caller: one effect is exchanged for another, which coalesce can
// then discharge.

// Contravariant in the kind, as scala.CanThrow is in the exception: a capability for failures of either of
// two kinds serves where a capability for one of them is required.
@implicitNotFound(
  "this expression may fail with ${E}: discharge it with getOrElse, orElse or orNull, or declare its type as `A raises ${E}`")
final class CanFail[-E] extends caps.Capability:
  private val key = new Object
  private[capful] def signal(): Nothing = throw Failed(key)
  private[capful] def raised(s: Failed): Boolean = s.key eq key

// Carries the identity of the capability that raised it, so that nested handlers do not catch each other's.
private[capful] final class Failed(val key: Object) extends RuntimeException(null, null, false, false)

def fail[E](using f: CanFail[E]): Nothing = f.signal()

// The type of an expression that may fail with kind E, in the form of the standard library's `throws`. As the
// result type of a definition it stands for the using clause, so `Int raises DivideByZero` declares what
// `(using CanFail[DivideByZero]): Int` declares. The alias covers one effect. Two aliases cannot be nested
// under capture checking, because the inner context function captures the parameter of the outer, so an
// expression with two effects has a context function type with two parameters, written out.
//
// The two are the same in the bytecode as well: the compiler turns the context function result of a method into
// a further parameter, so `def f(a: Int): Int raises E` takes an int and a CanFail and returns an int. A value of
// the type is another matter: a val of type `Int raises E`, or a handler's argument, is a closure.
infix type raises[A, E] = CanFail[E] ?=> A

// The discharges, named for the methods of Option to which they correspond. Each takes the kind that it
// handles, creates the capability and supplies it to `body`; a failure of another kind in `body` still
// requires its capability of the caller.

// The primitive: a failure is replaced by `default`, and the effect is discharged. `default` is evaluated in
// the caller's context, so if it may fail itself the caller must hold a capability and the effect remains.
def getOrElse[E, A](body: CanFail[E] ?=> A, default: => A): A =
  val f = CanFail[E]()
  try body(using f)
  catch case s: Failed if f.raised(s) => default

// A failure is replaced by an alternative that may fail in the same way, and the effect is kept: the caller
// must hold the capability whether or not the alternative uses it, as Option.orElse returns an Option. The
// definition adds nothing to getOrElse except that declaration.
def orElse[E, A](body: CanFail[E] ?=> A, alternative: CanFail[E] ?=> A)(using CanFail[E]): A =
  getOrElse[E, A](body, alternative)

// A failure becomes an absent value in the caller's context: one effect is exchanged for another.
def orNull[E, A](body: CanFail[E] ?=> A)(using CanBeNull): A = getOrElse[E, A](body, absent)
