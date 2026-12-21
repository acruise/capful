package com.cluonflux.capful

// The figure "Requirements and effects as capabilities" of the paper on stored expressions, in
// docs/proposals/stored-expressions-paper.tex of iceberg-indexing-ecosystem. The source below is that of the
// figure; keep the two in step. The paper states that the figure compiles and that each of the lines below it is
// rejected.
class PaperFigureSuite extends munit.FunSuite:

  private val figure = """
import language.experimental.captureChecking
import com.cluonflux.capful.*
import java.time.{Duration, Instant, LocalDate}

// Declaration: a method outside the scope of a binding lists what it reads.
def castDate[V <: TzdbVersion](ts: Instant)(using tz: TzCap, db: TzdbCap[V]): LocalDate =
  LocalDate.ofInstant(ts, db.rulesOf(tz.zone).getOffset(ts))

def sketch(start: Instant, n: Long)(using tz: TzCap, db: TzdbCap["2026b"], clock: ClockCap) =
  // App: the compiler infers what a closure reads, through the closures that it calls.
  val day   = (ts: Instant) => castDate(ts)
  val today = () => day(clock.now)
  val stated: () ->{tz, db, clock} LocalDate = today

  // Effects: nullIf may yield null and divide may fail, and each requires a capability.
  val mean: (CanBeNull, CanFail[DivideByZero]) ?->{clock} Long =
    divide(clock.millis - start.toEpochMilli, nullIf(n, 0L))

  // Discharge: orNull exchanges the failure for null, coalesce removes null, the read remains.
  val meanOrZero: () ->{clock} Long = () => coalesce(orNull(mean), 0L)

  // Coarsening: a view that reads the clock to the day, and a result kept until the day ends.
  val days   = clock.truncatedTo(Duration.ofDays(1))
  val cutoff = memoize(days)(() => days.now.minus(Duration.ofDays(7)))
  val both: () ->{clock} Boolean = () => cutoff().isBefore(clock.now)
"""

  private def withLine(line: String): List[String] = Compiler.errors(figure + "  " + line + "\n")

  test("the figure compiles"):
    assertEquals(Compiler.errors(figure), Nil)

  test("a closure that reads the context is not pure"):
    val errors = withLine("val pure: () -> LocalDate = today")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{day, clock}"), errors.head)

  test("a declared set that omits the zone is rejected"):
    val errors = withLine("val fewer: () ->{db, clock} LocalDate = today")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    // the message gives the set as the compiler inferred it, through the closure `day`, and does not mention tz
    assert(errors.head.contains("() ->{day, clock}"), errors.head)

  test("null is discharged and the failure is not"):
    val errors = withLine("val forgotten: () ->{clock} Long = () => coalesce(mean, 0L)")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("this expression may fail with com.cluonflux.capful.DivideByZero"), errors.head)

  test("a result kept for the day cannot read the clock to the instant"):
    val errors = withLine("val stale = memoize(days)(() => clock.now)")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{clock}") && errors.head.contains("() ->{days}"), errors.head)

  test("a read to the day is accepted where a read to the instant is allowed, and not the reverse"):
    assertEquals(withLine("val coarse: () ->{clock} Instant = () => days.now"), Nil)
    val errors = withLine("val fine: () ->{days} Instant = () => clock.now")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{clock}"), errors.head)

  test("another release is reported by name"):
    val errors = Compiler.errors(figure + """
def reader(ts: Instant)(using TzCap, TzdbCap["2026a"]): LocalDate = castDate["2026b"](ts)
""")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("""this expression reads release ("2026b" : String) of the time zone database"""), errors.head)
