package com.cluonflux.capful

class ArithmeticSuite extends munit.FunSuite:

  test("divide returns the quotient, or fails with DivideByZero, on Int and on Long"):
    assertEquals(getOrElse(divide(7, 2), -1), 3)
    assertEquals(getOrElse(divide(7, 0), -1), -1)
    assertEquals(getOrElse(divide(7L, 2L), -1L), 3L)
    assertEquals(getOrElse(divide(7L, 0L), -1L), -1L)

  test("divide is rejected where its failure is neither discharged nor declared"):
    val errors = compileErrors("val n: Int = divide(7, 0)")
    assert(errors.contains("this expression may fail with"), errors)
    assert(errors.contains("DivideByZero"), errors)
