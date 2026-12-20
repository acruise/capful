package com.cluonflux.capful
package examples

import java.time.{Instant, LocalDate, ZoneOffset}

class ContextSuite extends munit.FunSuite:

  test("castDate reads the zone and the release that its caller binds"):
    given TzCap = TzCap(ZoneOffset.UTC)
    given TzdbCap["2026b"] = TzdbCap(_.getRules.nn)
    assertEquals(castDate(Instant.parse("2027-01-15T07:30:00Z").nn), LocalDate.of(2027, 1, 15))

  test("castDate is rejected where the zone is unbound"):
    val errors = compileErrors("""
      given TzdbCap["2026b"] = TzdbCap(_.getRules.nn)
      val day = castDate(Instant.EPOCH.nn)
    """)
    assert(errors.contains("this expression reads the time zone"), errors)
    assert(errors.contains("TzCap"), errors)

  test("a missing release is reported with the release that the expression reads"):
    val errors = compileErrors("""
      given TzCap = TzCap(ZoneOffset.UTC)
      val day = castDate["2026b"](Instant.EPOCH.nn)
    """)
    assert(errors.contains("""this expression reads release ("2026b" : String) of the time zone database"""), errors)

  test("the release of a capability is in its type, which the capture set reaches through the reference"):
    val errors = compileErrors("""val db: TzdbCap["2026a"] = TzdbCap["2026b"](_.getRules.nn)""")
    assert(errors.contains("Required"), errors)

  test("the read of a pure val of a capability is not a use of the capability"):
    assertEquals(Compiler.errors("""
      import language.experimental.captureChecking
      final class Open(val n: Int) extends caps.Capability { def m: Int = n }
      def test(open: Open) =
        val read: () -> Int = () => open.n
        val called: () ->{open} Int = () => open.m
    """), Nil)
    val errors = Compiler.errors("""
      import language.experimental.captureChecking
      final class Open(val n: Int) extends caps.Capability { def m: Int = n }
      def test(open: Open) =
        val called: () -> Int = () => open.m
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{open} Int"), errors.head)
