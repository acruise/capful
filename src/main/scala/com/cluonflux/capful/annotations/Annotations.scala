package com.cluonflux.capful.annotations

import scala.annotation.{RefiningAnnotation, StaticAnnotation}

// Effect and coeffect sets written at a binding, for results of pure type, on which the compiler rejects a
// capture set, and for tools that read a declaration back (Declared.of). The compiler preserves these
// annotations and does not interpret them: nothing verifies one against the expression that it describes.

// The coeffect set, as references to capabilities, in the manner of a capture set.
final class reads(capabilities: Any*) extends StaticAnnotation

// The effect set, as a union of labels. It shares its name with the type alias com.cluonflux.capful.raises, so
// a file that uses both imports this one by name.
final class raises[E] extends StaticAnnotation

// The same two as refining annotations, under which `T @ann` is a proper subtype of T. A value enters the
// annotated type by a cast, and two annotations are compared by equality of what is written.
object strict:
  final class reads(capabilities: Any*) extends RefiningAnnotation
  final class raises[E] extends RefiningAnnotation
