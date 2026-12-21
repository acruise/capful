package com.cluonflux.capful

import language.experimental.captureChecking

import java.time.Instant

// Logging with a hall pass. A logger reads the clock, to stamp each record, and writes to a sink, and both are
// effects that capful would otherwise track. Tracking them would put the logger, or the clock, in the capture set
// of every function that logs, so that adding a line of logging to a pure function would change its type and the
// type of everything that calls it. A Logger is instead a pure value: its type captures nothing, and a closure that
// logs keeps the type it had.
//
// The pass is an assertion, made with caps.unsafe where the logger is constructed, that the logger's effects do
// not reach the result of the computation that logs. It holds because nothing comes back from a logger: every
// method returns Unit. The clock that the logger reads therefore cannot make a result depend on the time.
//
// A message that needs the time has two ways to get it. `info` takes a String, which the caller evaluates in its
// own context, so a message that reads the caller's clock makes the caller capture it, as any other read would.
// `infoAt` lends the message the logger's own time, the instant with which the record is stamped, by filling it
// into a template: `infoAt("counted at {now}")`. The instant is never handed to code outside the logger. Handing it
// to a function, even a pure `Instant -> String`, would not be safe: capture checking in 3.7.3 does not track a
// local var, so the function could assign the instant to one and the time would reach the result after all.
final class Logger private (name: String, clock: () => Instant, sink: String => Unit):

  def info(message: String): Unit = write(clock(), message)

  // Each `{now}` in the template is replaced by the instant with which the record is stamped.
  def infoAt(template: String): Unit =
    val t = clock()
    write(t, template.replace("{now}", t.toString).nn)

  private def write(t: Instant, message: String): Unit = sink(s"$t [$name] $message")

object Logger:
  // A logger on the system clock that writes to standard error. It is made without a ClockCap: this is the pass.
  def apply(name: String): Logger = make(name, ClockCap.system(), System.err.nn.println(_))

  // A logger on a given clock and sink, for tests and for collecting records. The clock is given, and hidden.
  def apply(name: String, clock: ClockCap, sink: String => Unit): Logger = make(name, clock, sink)

  private def make(name: String, clock: ClockCap, sink: String => Unit): Logger =
    caps.unsafe.unsafeAssumePure(new Logger(name, () => clock.now, sink))
