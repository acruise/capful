package com.cluonflux.capful

import language.experimental.captureChecking

import java.time.Instant

// An opt-in prototype: evaluation that records whether it read the time, and in which window.
//
// A capture set is a static upper bound on what an expression may read. `recording` finds what one evaluation did
// read. It makes a fresh view of the source for the evaluation, passes it to the body, and asks it afterwards what
// it handed out. The view pins the time: every read in one evaluation sees the same instant, as SQL's
// current_timestamp does within a statement. The body is a pure function of the view, `TimeSource^ -> A`, so
// capture checking rejects a body that reads the source itself, or any other clock, behind the recorder's back,
// and the view cannot leave the evaluation, so no read can follow the question of what was read.
//
// The prototype covers one clock source. Settings need no recording for memoization, since a capability's value is
// fixed; recording them for a report, and recording several capabilities of different kinds at once, needs a type
// class over capability types, which capture checking in 3.7.3 does not admit: a type variable cannot be
// instantiated to a capturing type, and a collection of closures over capabilities is rejected.

// The window in which an evaluation read the time.
final case class Window(start: Instant, until: Instant)

// The result of an evaluation, and the window in which it read the time, or None if it did not read it.
def recording[A](source: TimeSource^)(body: TimeSource^ -> A): (A, Option[Window]) =
  val view = Pinned(source)
  val result = body(view)
  (result, view.reading.map(Window(_, _)))

// `memoize` keyed on what each evaluation read: a cached result stays valid while the window that its evaluation
// read is still current, and for good if it did not read the time at all, so unlike `memoize`, a branch that does
// not read the time is not re-evaluated when the window turns. The window is the source's: to cache by the day,
// pass a view truncated to days, since a body that truncates a finer source still reads it at its own grain.
def memoizeRecorded[A](source: TimeSource^)(body: TimeSource^ -> A): () ->{source} A =
  val memo = RecordedMemo(source, body)
  () => memo.get

private final class RecordedMemo[A](source: TimeSource^, body: TimeSource^ -> A):
  private var cached: Option[(A, Option[Window])] = None

  def get: A = synchronized:
    cached match
      case Some((value, None)) => value
      case Some((value, Some(window))) if source.now == window.start => value
      case _ =>
        val fresh = recording(source)(body)
        cached = Some(fresh)
        fresh._1
