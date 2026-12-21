package com.cluonflux.capful

import language.experimental.captureChecking

// A double that is neither infinite nor NaN. Floating point arithmetic on the JVM does not fail: a division by
// zero, an overflow or an invalid operation produces an infinity or NaN in silence, and every later result
// inherits it. A Finite is checked once, where it is made, and every operation on it declares the kinds of
// failure by which it could produce a non-finite result from finite operands, and only those. So `sin`, `cos`
// and `tan`, which are finite for every finite argument, declare nothing, while `+` declares Overflow and `/`
// declares all three kinds.
//
// The type is opaque and has no upper bound: were it a subtype of Double, Double's own operators would be
// found before the checked ones, and `a + b` would compile to unchecked arithmetic. `toDouble` leaves the
// checked arithmetic explicitly.
opaque type Finite = Double

object Finite:
  // Checks a double at run time.
  def apply(d: Double): Finite raises NotFinite =
    if d.isNaN || d.isInfinite then fail[NotFinite] else d

  // Checks a constant at compile time, and so needs no handler: `Finite.literal(1.5)` is a Finite, and
  // `Finite.literal(Double.NaN)` and `Finite.literal(x)` for a variable x are compile errors.
  inline def literal(inline d: Double): Finite = ${ FiniteLiteral.check('d) }

  val Zero: Finite = 0.0
  val One: Finite = 1.0
  val MaxValue: Finite = Double.MaxValue

  // A result of finite operands whose only way to be non-finite is to overflow.
  private def overflowing(r: Double)(using CanFail[Overflow]): Finite =
    if r.isInfinite then fail[Overflow] else r

  extension (a: Finite)
    def toDouble: Double = a

    def +(b: Finite)(using CanFail[Overflow]): Finite = overflowing(a + b)
    def -(b: Finite)(using CanFail[Overflow]): Finite = overflowing(a - b)
    def *(b: Finite)(using CanFail[Overflow]): Finite = overflowing(a * b)

    // Zero over zero is invalid, anything else over zero is an exact infinity, and a quotient of a nonzero
    // divisor can still overflow: the largest double divided by a half.
    def /(b: Finite)(using CanFail[DivideByZero], CanFail[InvalidOperation], CanFail[Overflow]): Finite =
      if b == 0.0 then
        if a == 0.0 then fail[InvalidOperation] else fail[DivideByZero]
      else overflowing(a / b)

    def unary_- : Finite = -a
    def abs: Finite = math.abs(a)
    def <(b: Finite): Boolean = a < b
    def <=(b: Finite): Boolean = a <= b
    def >(b: Finite): Boolean = a > b
    def >=(b: Finite): Boolean = a >= b

  // Each of the three is finite for every finite argument. tan has poles in mathematics, but no double is an odd
  // multiple of π/2, and the largest value it takes is about 1.6e16.
  def sin(a: Finite): Finite = math.sin(a)
  def cos(a: Finite): Finite = math.cos(a)
  def tan(a: Finite): Finite = math.tan(a)

  def sqrt(a: Finite)(using CanFail[InvalidOperation]): Finite =
    if a < 0.0 then fail[InvalidOperation] else math.sqrt(a)

  // The logarithm of zero is negative infinity exactly, and that of a negative number is undefined.
  def log(a: Finite)(using CanFail[DivideByZero], CanFail[InvalidOperation]): Finite =
    if a == 0.0 then fail[DivideByZero] else if a < 0.0 then fail[InvalidOperation] else math.log(a)

  def exp(a: Finite)(using CanFail[Overflow]): Finite = overflowing(math.exp(a))

  // Zero to a negative power is an exact infinity, a negative number to a fractional power is undefined, and
  // anything else may overflow.
  def pow(a: Finite, b: Finite)(using CanFail[DivideByZero], CanFail[InvalidOperation], CanFail[Overflow]): Finite =
    val r = math.pow(a, b)
    if r.isNaN then fail[InvalidOperation]
    else if r.isInfinite then
      if a == 0.0 then fail[DivideByZero] else fail[Overflow]
    else r
