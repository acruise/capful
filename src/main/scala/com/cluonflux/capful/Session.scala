package com.cluonflux.capful

import language.experimental.captureChecking

import java.time.{ZoneId, ZoneOffset}
import java.time.zone.{ZoneRules, ZoneRulesProvider}
import java.util.Locale
import scala.annotation.implicitNotFound

// Settings of a session as context parameters: the time zone, the locale, and the release of the time zone
// database. Each is a value that an expression reads without receiving it as an argument, so each is a
// capability, and an expression that reads one captures it. They are the tracked replacements for
// ZoneId.systemDefault, Locale.getDefault and the JVM's own time zone rules, which read the same settings without
// a trace in any capture set; the `systemDefault` constructors read those once, where the capability is made.
//
// Each capability gives up its value through a method and keeps the field private. The compiler does not count
// the read of a pure val of a capability as a use of it, so a public field would be read untracked.

@implicitNotFound("this expression reads the time zone: bind a TzCap, or require one of the caller with `using TzCap`")
final class TzCap(id: ZoneId) extends caps.Capability:
  def zone: ZoneId = id


object TzCap:
  def utc: TzCap = TzCap(ZoneOffset.UTC)
  def systemDefault(): TzCap = TzCap(ZoneId.systemDefault())

@implicitNotFound(
  "this expression reads the locale: bind a LocaleCap, or require one of the caller with `using LocaleCap`")
final class LocaleCap(l: Locale) extends caps.Capability:
  def locale: Locale = l


object LocaleCap:
  // Locale.ROOT, the neutral locale, for output that must not vary with the session.
  def root: LocaleCap = LocaleCap(Locale.ROOT)
  // The JVM's default locale for formatting.
  def systemDefault(): LocaleCap = LocaleCap(Locale.getDefault(Locale.Category.FORMAT))

// A release of the time zone database, such as "2026b", as a type: a capability's release is part of its type, so
// an expression that was written against one release does not accept a capability for another.
type TzdbVersion = String & Singleton

@implicitNotFound(
  "this expression reads release ${V} of the time zone database: bind a TzdbCap[${V}], or require one of the caller")
final class TzdbCap[V <: TzdbVersion](rules: ZoneId => ZoneRules) extends caps.Capability:
  def rulesOf(zone: ZoneId): ZoneRules = rules(zone)


object TzdbCap:
  // The release of the database that the JVM has installed.
  def installedVersion: String = ZoneRulesProvider.getVersions("Europe/London").nn.lastKey().nn

  // The JVM's own rules, as release V. The release is checked when the capability is made: the type states a
  // release, and the JVM may have another.
  def installed[V <: TzdbVersion](using v: ValueOf[V]): TzdbCap[V] =
    require(installedVersion == v.value, s"the installed time zone database is $installedVersion, not ${v.value}")
    TzdbCap[V](_.getRules.nn)
