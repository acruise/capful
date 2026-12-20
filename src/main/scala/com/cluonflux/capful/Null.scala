package com.cluonflux.capful

import language.experimental.captureChecking

import scala.annotation.implicitNotFound

// The null effect as a capability. An expression that may be absent requires a CanBeNull in scope, as a context
// parameter, and `coalesce` discharges the effect by supplying the capability to its first argument. An absent
// value is signalled to the nearest coalesce and is never a value of the result type, so a function that only
// propagates absence is declared without reference to it.
//
// The scheme is sound only if a capability cannot outlive the coalesce that created it, which capture checking
// establishes for code that is compiled with it.
@implicitNotFound(
  "this expression may be absent: discharge it with coalesce, or require a CanBeNull of the caller with `using CanBeNull`")
final class CanBeNull extends caps.Capability:
  private val key = new Object
  private[capful] def signal(): Nothing = throw Absent(key)
  private[capful] def raised(s: Absent): Boolean = s.key eq key

// Carries the identity of the capability that raised it, so that nested coalesces do not catch each other's.
private[capful] final class Absent(val key: Object) extends RuntimeException(null, null, false, false)

def absent(using n: CanBeNull): Nothing = n.signal()

// A function with the null effect of its own: it declares the capability.
def nullIf[A](a: A, b: A)(using CanBeNull): A = if a == b then absent else a

// Discharge: the capability is created here and supplied to `first`. `last` is evaluated in the caller's
// context, so if it has the effect the caller must hold a capability and the effect is not discharged.
def coalesce[A](first: CanBeNull ?=> A, last: => A): A =
  val n = CanBeNull()
  try first(using n)
  catch case s: Absent if n.raised(s) => last
