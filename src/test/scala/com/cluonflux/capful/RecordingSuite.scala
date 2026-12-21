package com.cluonflux.capful

import java.time.{Duration, Instant}

class RecordingSuite extends munit.FunSuite:

  private final class Manual(var at: Instant) extends java.time.Clock:
    def getZone: java.time.ZoneId = java.time.ZoneOffset.UTC
    override def withZone(zone: java.time.ZoneId | Null): java.time.Clock = this
    def instant(): Instant = at

  private val start = Instant.parse("2027-01-15T07:30:00Z")
  private val day = Duration.ofDays(1).nn

  test("recording reports the window that an evaluation read, or none"):
    val days = ClockCap.fixed(start).truncatedTo(day)
    val (read, window) = recording(days)(view => view.now.toString)
    assertEquals(read, "2027-01-15T00:00:00Z")
    assertEquals(window, Some(Window(Instant.parse("2027-01-15T00:00:00Z"), Instant.parse("2027-01-16T00:00:00Z"))))
    val (constant, none) = recording(days)(_ => 42)
    assertEquals((constant, none), (42, None))

  test("every read in one evaluation sees the same instant"):
    val manual = Manual(start)
    val (pair, _) = recording(ClockCap(manual)) { view =>
      val first = view.now
      manual.at = start.plusSeconds(5)
      (first, view.now)
    }
    assertEquals(pair, (start, start))

  test("a memoized branch that reads the time is re-evaluated when its window turns, and one that does not is not"):
    val manual = Manual(start)
    val days = ClockCap(manual).truncatedTo(day)
    var evaluations = 0
    var readClock = true
    val f = memoizeRecorded(days) { view =>
      evaluations += 1
      if readClock then view.now.toString else "constant"
    }
    assertEquals(f(), "2027-01-15T00:00:00Z")
    manual.at = Instant.parse("2027-01-15T23:00:00Z")
    assertEquals(f(), "2027-01-15T00:00:00Z")
    assertEquals(evaluations, 1)
    readClock = false
    manual.at = Instant.parse("2027-01-16T01:00:00Z")
    assertEquals(f(), "constant")
    assertEquals(evaluations, 2)
    manual.at = Instant.parse("2027-01-20T01:00:00Z")
    assertEquals(f(), "constant")
    assertEquals(evaluations, 2)

  test("the body must read the time through the view it is given"):
    val source = """
      import language.experimental.captureChecking
      import com.cluonflux.capful.*
      def test(clock: ClockCap) =
        val days = clock.truncatedTo(java.time.Duration.ofDays(1).nn)
        val f = memoizeRecorded(days)(view => view.now.toString)
    """
    assertEquals(Compiler.errors(source), Nil)
    val behind = Compiler.errors(source.replace("view => view.now.toString", "view => days.now.toString"))
    assertEquals(behind.size, 1, behind.mkString("\n"))
    assert(behind.head.contains("days"), behind.head)
    val finer = Compiler.errors(source.replace("view => view.now.toString", "view => clock.now.toString"))
    assertEquals(finer.size, 1, finer.mkString("\n"))
