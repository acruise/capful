package com.cluonflux.capful

import java.time.Instant
import scala.collection.mutable.ListBuffer

class LoggerSuite extends munit.FunSuite:

  private val at = Instant.parse("2027-01-15T07:30:00Z")

  test("a record is stamped with the logger's clock"):
    val records = ListBuffer[String]()
    val log = Logger("crates", ClockCap.fixed(at), records += _)
    log.info("counted")
    log.infoAt("counted at {now}")
    assertEquals(records.toList, List(
      "2027-01-15T07:30:00Z [crates] counted",
      "2027-01-15T07:30:00Z [crates] counted at 2027-01-15T07:30:00Z"))

  private val prelude = """
    import language.experimental.captureChecking
    import com.cluonflux.capful.*
    def test(clock: ClockCap) =
      val log = Logger("crates")
  """

  private def errorsIn(body: String): List[String] = Compiler.errors(prelude + body)

  test("a closure that logs is still pure"):
    assertEquals(errorsIn("""
      val counted: () -> Int = () => { log.info("counting"); 3 }
    """), Nil)

  test("a message that reads the caller's clock makes the caller capture it"):
    val errors = errorsIn("""
      val counted: () -> Int = () => { log.info(s"counting at ${clock.now}"); 3 }
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("->{clock}"), errors.head)
    assertEquals(errorsIn("""
      val counted: () ->{clock} Int = () => { log.info(s"counting at ${clock.now}"); 3 }
    """), Nil)

  test("a message can borrow the logger's time and stay pure"):
    assertEquals(errorsIn("""
      val counted: () -> Int = () => { log.infoAt("counting at {now}"); 3 }
    """), Nil)

  // Why infoAt takes a template rather than a function of the instant: a function that capture checking calls pure
  // can still assign to a variable that it captures, so an instant lent to it could reach the result.
  test("a pure function can write a variable that it captures, as of 3.7.3"):
    assertEquals(errorsIn("""
      var smuggled: java.time.Instant | Null = null
      val stash: java.time.Instant -> String = t => { smuggled = t; "" }
    """), Nil)
