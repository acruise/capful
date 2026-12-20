package com.cluonflux.capful
package examples

import language.experimental.captureChecking

import java.time.{Clock, Instant, LocalDate, ZoneId}
import java.time.zone.ZoneRules
import scala.annotation.implicitNotFound

// The domain in which the library was worked out, kept as the fixtures of its tests: the conversion of an
// instant to a local date, which reads a time zone, a release of the time zone database and sometimes the
// clock, together with a conversion and a division that may fail.

// Context parameters as capabilities. An annotation or a capture set describes a read, and the value that the
// expression selects still has to arrive by some route. Here the route is the capability, which is a parameter
// where it is bound and is captured lexically below that, so the label in a capture set is the reference by
// which the value travels. The release of the time zone database is in the type of its capability.
//
// Each capability gives up its value through a method and keeps the field private. The compiler does not count
// the read of a pure val of a capability as a use of it, so a public field would be read untracked.
type Rel = String & Singleton

@implicitNotFound("this expression reads the time zone: bind a TzCap, or require one of the caller with `using TzCap`")
final class TzCap(id: ZoneId) extends caps.Capability:
  def zone: ZoneId = id

@implicitNotFound(
  "this expression reads release ${V} of the time zone database: bind a TzdbCap[${V}], or require one of the caller")
final class TzdbCap[V <: Rel](rules: ZoneId => ZoneRules) extends caps.Capability:
  def rulesOf(zone: ZoneId): ZoneRules = rules(zone)

@implicitNotFound("this expression reads the clock: bind a ClockCap, or require one of the caller with `using ClockCap`")
final class ClockCap(clock: Clock) extends caps.Capability:
  def now: Instant = clock.instant()

// A definition outside the lexical scope of a binding takes the capabilities that it reads as context parameters.
def castDate[V <: Rel](ts: Instant)(using tz: TzCap, db: TzdbCap[V]): LocalDate =
  LocalDate.ofInstant(ts, db.rulesOf(tz.zone).getOffset(ts))

// A function that only propagates null declares nothing. `lower(nullIf(a, b))` needs the capability because
// its argument does, and the compiler reports the requirement at the call.
def lower(s: String): String = s.toLowerCase(java.util.Locale.ROOT).nn

// A requirement and an effect on one expression, both in the using clause. castDate is unchanged: propagation
// of null needs no lifted version of it.
def castDateOrAbsent[V <: Rel](ts: Instant)(using TzCap, TzdbCap[V], CanBeNull): LocalDate =
  castDate(ts)

// Discharging the effect leaves the requirement in place.
def castDateOr[V <: Rel](ts: CanBeNull ?=> Instant, default: LocalDate)(using TzCap, TzdbCap[V]): LocalDate =
  coalesce(castDate(ts), default)

// Kinds of failure, and labels for the effect annotations.
final class InvalidCast
final class DivideByZero
final class MayBeNull
final class MayFail[+E]

// Functions with a failure of their own: each declares its kind, the first with the alias and the second with
// the using clause for which the alias stands.
def cast(s: String): Int raises InvalidCast = s.toIntOption.getOrElse(fail[InvalidCast])

def divide(a: Int, b: Int)(using CanFail[DivideByZero]): Int = if b == 0 then fail[DivideByZero] else a / b

// SQL's try_cast: the discharge covers the conversion and nothing else. The argument is evaluated by the
// caller, in the caller's context, so a failure in the argument is not discharged, an invalid cast included.
def tryCast(s: String)(using CanBeNull): Int = orNull[InvalidCast, Int](cast(s))

// A record written by hand, with each field a capability held as a val, has a capture set for each field.
final class Event(val ts: FieldCap[Instant], val city: FieldCap[String]) extends caps.Capability

def cityOf(event: Event): () ->{event.city} String = () => event.city.get
