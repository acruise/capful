package com.cluonflux.capful

import java.time.Instant

class ClockSuite extends munit.FunSuite:

  private val instant = Instant.parse("2027-01-15T07:30:00Z")

  test("a fixed clock reads the instant that it was given"):
    val clock = ClockCap.fixed(instant)
    assertEquals(clock.now, instant)
    assertEquals(clock.millis, instant.toEpochMilli)

  test("now reads the clock in scope"):
    given ClockCap = ClockCap.fixed(instant)
    assertEquals(now, instant)

  test("the system clock reads the current time"):
    val before = System.currentTimeMillis
    val read = ClockCap.system().millis
    assert(before <= read && read <= System.currentTimeMillis, read)

  test("now is rejected where no clock is in scope"):
    val errors = compileErrors("val t = now")
    assert(errors.contains("this expression reads the clock"), errors)
    assert(errors.contains("ClockCap"), errors)

  test("a closure that reads the clock captures it"):
    val source = """
      import language.experimental.captureChecking
      import com.cluonflux.capful.*
      def test(clock: ClockCap) =
        val viaMethod: () ->{clock} Long = () => clock.millis
        val viaFunction: () ->{clock} java.time.Instant = () => now(using clock)
    """
    assertEquals(Compiler.errors(source), Nil)
    val errors = Compiler.errors(source.replace("() ->{clock} Long", "() -> Long"))
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{clock} Long"), errors.head)

  // offsetAt reads the zone, and stamp reads the clock itself and the zone through offsetAt.
  private val nested = """
    import language.experimental.captureChecking
    import com.cluonflux.capful.*
    def test(tz: TzCap, clock: ClockCap) =
      val offsetAt = (millis: Long) => tz.zone.getRules.nn.getOffset(java.time.Instant.ofEpochMilli(millis)).nn.getTotalSeconds
      val stamp = () => offsetAt(clock.millis)
  """

  test("a closure's capture set accumulates the capabilities of what it calls"):
    // the set may be stated by the capabilities or by the closure through which one of them is reached, and a
    // value that the closure has produced does not carry it
    assertEquals(Compiler.errors(nested + """
      val byCapability: () ->{clock, tz} Int = stamp
      val byClosure: () ->{offsetAt, clock} Int = stamp
      val n: Int = stamp()
      val pure: () -> Int = () => n
    """), Nil)
    val errors = Compiler.errors(nested + "      val stated: () ->{clock} Int = stamp\n")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{offsetAt, clock} Int"), errors.head)

  test("a capability created inside an expression is not removed from its capture set"):
    // the counterpart of a binding: the zone is fixed locally, and the set still records an unnamed capability
    val errors = Compiler.errors("""
      import language.experimental.captureChecking
      import com.cluonflux.capful.*
      def test(clock: ClockCap) =
        val bound = { val utc = TzCap(java.time.ZoneOffset.UTC); () => clock.millis + utc.zone.getId.nn.length }
        val stated: () ->{clock} Long = bound
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("{clock, cap"), errors.head)

  // A hole. The test above makes its capability with the constructor. Where a factory method makes it, the val
  // that holds it is tracked only if its type is written, and a closure that calls the factory itself is pure.
  private def unbound(body: String): List[String] = Compiler.errors("""
    import language.experimental.captureChecking
    import com.cluonflux.capful.*
    def test() =
  """ + body)

  test("a capability from a factory method is tracked only through a val whose type is written, as of 3.7.3"):
    val constructed = unbound("""
      val f: () -> Long = { val c = ClockCap(java.time.Clock.systemUTC().nn); () => c.millis }
    """)
    assertEquals(constructed.size, 1, constructed.mkString("\n"))
    assert(constructed.head.contains("() ->{cap"), constructed.head)
    val ascribed = unbound("""
      val f: () -> Long = { val c: ClockCap = ClockCap.system(); () => c.millis }
    """)
    assertEquals(ascribed.size, 1, ascribed.mkString("\n"))
    assert(ascribed.head.contains("() ->{cap"), ascribed.head)
    // a given has a written type, so the usual way of binding a clock is tracked
    val bound = unbound("""
      val f: () -> java.time.Instant = { given ClockCap = ClockCap.system(); () => now }
    """)
    assertEquals(bound.size, 1, bound.mkString("\n"))
    // with the type inferred, the same closure is accepted as pure, and so is a set that names the val
    assertEquals(unbound("""
      val f: () -> Long = { val c = ClockCap.system(); () => c.millis }
      val c = ClockCap.system()
      val stated: () ->{c} Long = () => c.millis
      val g: () -> Long = stated
    """), Nil)

  test("a closure that makes its own clock reads the time and is pure, as of 3.7.3"):
    assertEquals(unbound("""
      val viaFactory: () -> Long = () => ClockCap.system().millis
      val viaConstructor: () -> Long = () => ClockCap(java.time.Clock.systemUTC().nn).millis
    """), Nil)

  // A clock that a test moves by hand.
  private final class Manual(var at: Instant) extends java.time.Clock:
    def getZone: java.time.ZoneId = java.time.ZoneOffset.UTC
    override def withZone(zone: java.time.ZoneId | Null): java.time.Clock = this
    def instant(): Instant = at

  private val hour = java.time.Duration.ofHours(1).nn
  private val day = java.time.Duration.ofDays(1).nn

  test("a granular view reads the start of its window, from its offset"):
    val clock = ClockCap.fixed(instant)
    assertEquals(clock.truncatedTo(hour).now, Instant.parse("2027-01-15T07:00:00Z"))
    assertEquals(clock.truncatedTo(day).now, Instant.parse("2027-01-15T00:00:00Z"))
    // days that begin at 08:00 UTC: 07:30 is still in the day that began the morning before
    val shifted = clock.truncatedTo(day, java.time.Duration.ofHours(8).nn)
    assertEquals(shifted.now, Instant.parse("2027-01-14T08:00:00Z"))
    assertEquals(shifted.until, Instant.parse("2027-01-15T08:00:00Z"))
    // a negative offset names the same boundaries as its complement
    assertEquals(clock.truncatedTo(day, java.time.Duration.ofHours(-16).nn).now, shifted.now)

  test("windows before the epoch round down"):
    val clock = ClockCap.fixed(Instant.parse("1969-12-31T23:30:00Z"))
    assertEquals(clock.truncatedTo(hour).now, Instant.parse("1969-12-31T23:00:00Z"))
    assertEquals(clock.truncatedTo(day).now, Instant.parse("1969-12-31T00:00:00Z"))

  test("a view of a view must nest in it"):
    val hours = ClockCap.fixed(instant).truncatedTo(hour)
    assertEquals(hours.truncatedTo(day).now, Instant.parse("2027-01-15T00:00:00Z"))
    intercept[IllegalArgumentException](hours.truncatedTo(java.time.Duration.ofMinutes(90).nn))
    intercept[IllegalArgumentException](hours.truncatedTo(day, java.time.Duration.ofMinutes(30).nn))
    intercept[IllegalArgumentException](hours.truncatedTo(java.time.Duration.ZERO.nn))

  test("a memoized function is evaluated once in each window of its source"):
    val manual = Manual(instant)
    val days = ClockCap(manual).truncatedTo(day)
    var evaluations = 0
    val today = memoize(days) { () => evaluations += 1; days.now.toString }
    assertEquals(today(), "2027-01-15T00:00:00Z")
    manual.at = Instant.parse("2027-01-15T23:59:59Z")
    assertEquals(today(), "2027-01-15T00:00:00Z")
    assertEquals(evaluations, 1)
    manual.at = Instant.parse("2027-01-16T00:00:00Z")
    assertEquals(today(), "2027-01-16T00:00:00Z")
    assertEquals(evaluations, 2)

  private val lattice = """
    import language.experimental.captureChecking
    import com.cluonflux.capful.*
    import java.time.Duration
    def test(clock: ClockCap) =
      val hours = clock.truncatedTo(Duration.ofHours(1).nn)
      val days = hours.truncatedTo(Duration.ofDays(1).nn)
  """

  test("a coarser read is accepted where a finer one is allowed"):
    assertEquals(Compiler.errors(lattice + """
      val read: () ->{days} java.time.Instant = () => days.now
      val underHours: () ->{hours} java.time.Instant = () => days.now
      val underClock: () ->{clock} java.time.Instant = () => days.now
      val memo: () ->{days} String = memoize(days)(() => days.now.toString)
    """), Nil)

  test("a finer read is rejected where only a coarser one is allowed"):
    val errors = Compiler.errors(lattice + """
      val hourly: () ->{days} java.time.Instant = () => hours.now
      val exact: () ->{days} java.time.Instant = () => clock.now
    """)
    assertEquals(errors.size, 2, errors.mkString("\n"))
    assert(errors.exists(_.contains("() ->{hours}")), errors.mkString("\n"))
    assert(errors.exists(_.contains("() ->{clock}")), errors.mkString("\n"))

  test("memoize rejects a body that reads a finer source than the one it is keyed on"):
    val errors = Compiler.errors(lattice + """
      val stale = memoize(days)(() => clock.now.toString)
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("clock"), errors.head)

  test("memoize rejects a body that reaches the finer source through the view"):
    val errors = Compiler.errors(lattice + """
      val reached = memoize(days)(() => days.source.now.toString)
    """)
    assert(errors.nonEmpty)

  test("memoize rejects a body that reads an intermediate source"):
    val errors = Compiler.errors(lattice + """
      val hourly = memoize(days)(() => hours.now.toString)
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("hours"), errors.head)
