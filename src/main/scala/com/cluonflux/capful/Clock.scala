package com.cluonflux.capful

import language.experimental.captureChecking

import java.time.{Clock, Duration, Instant, ZoneOffset}
import scala.annotation.implicitNotFound

// The clock as a context parameter: an expression that reads the current time does so through a TimeSource,
// and every closure that reads it captures the capability. This is the tracked replacement for
// System.currentTimeMillis and Instant.now, which read the clock without a trace in any capture set.
//
// A TimeSource is the clock itself, a ClockCap, or a Granular view of another TimeSource that reads the time
// only to a unit, such as the hour or the day, from an optional offset. A view's type says that it captures the
// source it was made from, so a closure that reads `days` is accepted where one that reads `hours` or `clock` is
// allowed, and not the other way around. A read at a finer granularity absorbs a read at a coarser one, which is
// the order of information: knowing the time to the second determines the day.
//
// The values are read through methods, because the compiler does not count the read of a pure val of a
// capability as a use of it. The zone of the underlying java.time.Clock is not exposed: the time zone is a context
// of its own, and an expression that reads both should say so.
sealed trait TimeSource extends caps.Capability:
  // The current time, to this source's granularity: the start of the current window.
  def now: Instant

  // The length of a window and the offset of its boundaries from the epoch. A ClockCap's windows are a
  // nanosecond long, the precision of an Instant.
  def unit: Duration
  def offset: Duration

@implicitNotFound("this expression reads the clock: bind a ClockCap, or require one of the caller with `using ClockCap`")
final class ClockCap(clock: Clock) extends TimeSource:
  def now: Instant = clock.instant()
  def millis: Long = clock.millis()
  def unit: Duration = Duration.ofNanos(1).nn
  def offset: Duration = Duration.ZERO.nn

object ClockCap:
  // The system's clock, in UTC.
  def system(): ClockCap = ClockCap(Clock.systemUTC())

  // A clock that always reads `instant`, for tests and for evaluating an expression as of a given time.
  def fixed(instant: Instant): ClockCap = ClockCap(Clock.fixed(instant, ZoneOffset.UTC))

// A view of a TimeSource that reads the time only to a unit, from an offset. Its constructor is private: a view is
// made by `truncatedTo`, which checks that its windows nest in those of its source. The source is a val so that
// the type of a view can name it, and it is private to the library so that code holding a view cannot reach the
// finer source through it.
final class Granular private[capful] (private[capful] val source: TimeSource^, val unit: Duration,
    val offset: Duration) extends TimeSource:
  def now: Instant = Granular.start(source.now, unit, offset)

  // The end of the current window, exclusive: the instant at which `now` will next change.
  def until: Instant = now.plus(unit).nn

extension (s: TimeSource^)
  // A view of `s` that reads the time only to `unit`, with windows that begin at `offset` past a multiple of
  // `unit` since the epoch: days that begin at 08:00 UTC are `truncatedTo(Duration.ofDays(1),
  // Duration.ofHours(8))`. The windows must be unions of those of `s`, so that the view's reading is determined
  // by the reading of `s`: `unit` must be a multiple of the unit of `s`, and `offset` must fall on one of its
  // boundaries.
  //
  // The result type names `s` in a refinement, which is what lets a capture set {days} be kept apart from
  // {hours}. The construction of a capability gives it a fresh capability of its own as well, which the type
  // leaves out: a view has no state but its source, so it can do nothing that its source cannot.
  def truncatedTo(unit: Duration, offset: Duration = Duration.ZERO): Granular{val source: TimeSource^{s}}^{s} =
    require(!unit.isNegative && !unit.isZero, s"the unit $unit is not positive")
    require(Granular.divides(s.unit, unit), s"the unit $unit is not a multiple of ${s.unit}")
    require(Granular.divides(s.unit, offset.minus(s.offset).nn),
      s"the offset $offset does not fall on a boundary of windows of ${s.unit} from ${s.offset}")
    caps.unsafe.unsafeAssumePure(Granular(s, unit, Granular.normalize(offset, unit)))
      .asInstanceOf[Granular{val source: TimeSource^{s}}^{s}]

object Granular:
  // The start of the window of `unit` from `offset` that contains `t`.
  private[capful] def start(t: Instant, unit: Duration, offset: Duration): Instant =
    val since = Duration.between(Instant.EPOCH, t).nn.minus(offset).nn
    val q = since.dividedBy(unit)
    val floor = if since.isNegative && !since.minus(unit.multipliedBy(q)).nn.isZero then q - 1 else q
    Instant.EPOCH.nn.plus(offset).nn.plus(unit.multipliedBy(floor)).nn

  private[capful] def divides(d: Duration, n: Duration): Boolean =
    n.toNanos % d.toNanos == 0

  // The offset as the least non-negative duration that gives the same boundaries.
  private[capful] def normalize(offset: Duration, unit: Duration): Duration =
    Duration.ofNanos(Math.floorMod(offset.toNanos, unit.toNanos)).nn

// A view of a TimeSource for one evaluation: the first read of the time is kept, and every later read returns it,
// so that the evaluation sees one instant, as SQL's current_timestamp does within a statement. After the
// evaluation, `reading` says whether the time was read and, if so, the window it fell in. See Recording.scala.
private[capful] final class Pinned(source: TimeSource^) extends TimeSource:
  private var pinned: Instant | Null = null
  def now: Instant =
    if pinned == null then pinned = source.now
    pinned.nn
  def unit: Duration = source.unit
  def offset: Duration = source.offset
  def reading: Option[(Instant, Instant)] =
    val p = pinned
    if p == null then None else Some((p, p.plus(unit).nn))

// The current time, read from the clock in scope.
def now(using clock: ClockCap): Instant = clock.now

// A function whose result depends on the time only through `source` is constant within each of its windows, so it
// can be evaluated once per window. The type of `body` says that it reads nothing else that could change: a body
// that reads a finer source, or the clock itself, is rejected. The cached result is kept until the window that it
// was computed in has passed, and is recomputed at the first call after.
def memoize[A](source: Granular^)(body: () ->{source} A): () ->{source} A =
  val memo = Memo(source, body)
  () => memo.get

private final class Memo[A](source: Granular^, body: () => A):
  private var window: Instant | Null = null
  private var value: A | Null = null

  def get: A = synchronized:
    val current = source.now
    if window != current then
      value = body()
      window = current
    value.asInstanceOf[A]
