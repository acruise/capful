package com.cluonflux.capful

import Finite.{sin, cos, tan, sqrt, log, exp, pow}

class FiniteSuite extends munit.FunSuite:

  // The kind of failure with which an expression fails, if any, with a handler for each of the three arithmetic kinds.
  private def outcome(body: (CanFail[DivideByZero], CanFail[InvalidOperation], CanFail[Overflow]) ?=> Finite)
      : Double | String =
    getOrElse[DivideByZero, Double | String](
      getOrElse[InvalidOperation, Double | String](
        getOrElse[Overflow, Double | String](body.toDouble, "Overflow"),
        "InvalidOperation"),
      "DivideByZero")

  private def f(d: Double): Finite = getOrElse(Finite(d), Finite.Zero)

  test("a double is checked at run time where a Finite is made, and fails with NotFinite"):
    def made(d: Double): Double | String = getOrElse[NotFinite, Double | String](Finite(d).toDouble, "NotFinite")
    assertEquals(made(1.5), 1.5)
    assertEquals(made(Double.NaN), "NotFinite")
    assertEquals(made(Double.PositiveInfinity), "NotFinite")
    assertEquals(made(Double.NegativeInfinity), "NotFinite")
    val errors = compileErrors("val x: Finite = Finite(1.5)")
    assert(errors.contains("this expression may fail with"), errors)
    assert(errors.contains("NotFinite"), errors)

  test("a constant is checked at compile time, and needs no handler"):
    val x: Finite = Finite.literal(1.5)
    assertEquals(x.toDouble, 1.5)
    assertEquals(Finite.literal(-0.0).toDouble, -0.0)
    // compileErrors checks its snippet in the scope of the val that it initializes, so the vals are typed
    val ofNaN: String = compileErrors("Finite.literal(Double.NaN)")
    assert(ofNaN.contains("the constant is not a finite number"), ofNaN)
    val ofInfinity: String = compileErrors("Finite.literal(1.0 / 0.0)")
    assert(ofInfinity.contains("the constant is not a finite number"), ofInfinity)
    val ofVariable: String = compileErrors("val d = 1.5; Finite.literal(d)")
    assert(ofVariable.contains("Finite.literal takes a constant"), ofVariable)

  test("addition, subtraction and multiplication fail only by overflow"):
    assertEquals(outcome(f(1.5) + f(2.0)), 3.5)
    assertEquals(outcome(Finite.MaxValue + Finite.MaxValue), "Overflow")
    assertEquals(outcome(-Finite.MaxValue - Finite.MaxValue), "Overflow")
    assertEquals(outcome(Finite.MaxValue * f(2.0)), "Overflow")

  test("division distinguishes zero over zero, division by zero and overflow"):
    assertEquals(outcome(f(1.0) / f(4.0)), 0.25)
    assertEquals(outcome(Finite.Zero / Finite.Zero), "InvalidOperation")
    assertEquals(outcome(Finite.One / Finite.Zero), "DivideByZero")
    assertEquals(outcome(Finite.MaxValue / f(0.5)), "Overflow")

  test("sin, cos and tan declare nothing, and tan is finite at its poles"):
    val half = f(math.Pi / 2)
    val values: List[Finite] = List(sin(half), cos(half), tan(half))
    assert(values.forall(v => !v.toDouble.isNaN && !v.toDouble.isInfinite), values.map(_.toDouble))
    assert(tan(half).toDouble > 1e16, tan(half).toDouble)

  test("sqrt, log, exp and pow fail with the kinds that they declare"):
    assertEquals(outcome(sqrt(f(4.0))), 2.0)
    assertEquals(outcome(sqrt(f(-1.0))), "InvalidOperation")
    assertEquals(outcome(log(Finite.Zero)), "DivideByZero")
    assertEquals(outcome(log(f(-1.0))), "InvalidOperation")
    assertEquals(outcome(exp(f(1000.0))), "Overflow")
    assertEquals(outcome(pow(f(2.0), f(10.0))), 1024.0)
    assertEquals(outcome(pow(Finite.Zero, f(-1.0))), "DivideByZero")
    assertEquals(outcome(pow(f(-8.0), f(1.0 / 3))), "InvalidOperation")
    assertEquals(outcome(pow(f(10.0), f(400.0))), "Overflow")

  test("an operation is rejected where a kind that it declares is not discharged"):
    val errors = compileErrors("""
      val a = Finite.One
      val q: Finite = getOrElse[Overflow, Finite](a / a, Finite.Zero)
    """)
    assert(errors.contains("this expression may fail with"), errors)

  test("sin of a Finite needs no capability, and Double's operators are not found on a Finite"):
    assertEquals(compileErrors("val s: Finite = Finite.sin(Finite.One)"), "")
    val errors = compileErrors("val d: Double = Finite.One + 1.0")
    assert(errors.nonEmpty, errors)

  test("the kinds of failure cannot be instantiated"):
    assert(compileErrors("DivideByZero()").nonEmpty)
    assert(compileErrors("InvalidOperation()").nonEmpty)
    assert(compileErrors("Overflow()").nonEmpty)
