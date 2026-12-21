package com.cluonflux.capful

import scala.quoted.*

// The implementation of Finite.literal. It is kept apart from Finite.scala, which is compiled with capture
// checking, and returns the constant as a Double, which the inline method in Finite's companion, where Finite is
// Double, gives the type Finite.
private[capful] object FiniteLiteral:

  def check(d: Expr[Double])(using Quotes): Expr[Double] =
    import quotes.reflect.report
    d.value match
      case None =>
        report.errorAndAbort("Finite.literal takes a constant; check a value at run time with Finite(d)", d)
      case Some(v) if v.isNaN || v.isInfinite =>
        report.errorAndAbort(s"Finite.literal($v): the constant is not a finite number", d)
      case Some(v) => Expr(v)
