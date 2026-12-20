package com.cluonflux.capful
package annotations

import language.experimental.captureChecking

import examples.*
import examples.Spellings.spellings

import java.time.{Clock, Instant, LocalDate, ZoneOffset}

// What the compiler retains, infers and checks of the spellings in examples/Spellings.scala. Retention is observed
// through Declared.of, which sees a binding as a macro does. Rejections by the type checker are observed with
// compileErrors, and those of capture checking, which is a later phase, by compiling a source whole.
class AnnotationsSuite extends munit.FunSuite:

  private val tz = TzCap(ZoneOffset.UTC)
  private val clock = ClockCap(Clock.fixed(Instant.parse("2027-01-15T07:30:00Z"), ZoneOffset.UTC).nn)
  private val flag = true

  // The fixtures above are members of the suite and the compiler prints names in full, so both are shortened.
  private def plain(s: String): String =
    s.replace("AnnotationsSuite.this.", "").replace("com.cluonflux.capful.examples.", "")
      .replace("com.cluonflux.capful.annotations.", "").replace("com.cluonflux.capful.", "").replaceAll("\\s+", " ").nn

  private inline def declared(inline x: Any): (List[String], List[String], String) =
    val (onDefinition, onType, underlying) = Declared.of(x)
    (onDefinition.map(plain), onType.map(plain), plain(underlying))

  test("the value that a coeffect selects arrives through the capability, in every spelling"):
    val db = TzdbCap["2026b"](_.getRules.nn)
    assertEquals(spellings(tz, db, clock), List.fill(8)(LocalDate.of(2027, 1, 15)))

  test("an annotation on a definition belongs to the symbol and leaves the type alone"):
    @reads(tz, clock) @raises[MayBeNull] val a: Int = 1
    val (onDefinition, onType, underlying) = declared(a)
    assertEquals(onDefinition.toSet, Set("reads(tz, clock)", "raises[MayBeNull]"))
    assertEquals(onType, Nil)
    assertEquals(underlying, "Int")

  test("an annotation on a type belongs to the type, and an annotated expression gives it to its val"):
    val b: Int @reads(tz, clock) @raises[MayBeNull] = 1
    val c = (flag.hashCode: @reads(tz, clock) @raises[MayBeNull])
    val expected = (Nil, List("raises[MayBeNull]", "reads(tz, clock)"), "Int")
    assertEquals(declared(b), expected)
    assertEquals(declared(c), expected)
    // a literal is the exception: its annotation is lost when the type of the val is inferred
    val literal = (1: @reads(tz, clock))
    assertEquals(declared(literal), (Nil, Nil, "Int"))

  test("inference keeps a type's annotations through an alias, a generic call and a constructor"):
    val b: Int @reads(tz) = 1
    val alias = b
    val called = identity(b)
    val listed = List(b)
    val paired = (b, 2)
    assertEquals(declared(alias), (Nil, List("reads(tz)"), "Int"))
    assertEquals(declared(called), (Nil, List("reads(tz)"), "Int"))
    assertEquals(declared(listed)._3, "List[Int @reads(tz)]")
    assertEquals(declared(paired)._3, "Tuple2[Int @reads(tz), Int]")

  test("an operator drops them, since its result type is that of its declaration"):
    val b: Int @reads(tz) = 1
    val sum = b + 1
    assertEquals(declared(sum), (Nil, Nil, "Int"))

  test("where two branches differ, the annotation of the first is inferred for both"):
    val b: Int @reads(tz) = 1
    val k: Int @reads(clock) = 2
    val joined = if flag then b else k
    val reversed = if flag then k else b
    assertEquals(declared(joined), (Nil, List("reads(tz)"), "Int"))
    assertEquals(declared(reversed), (Nil, List("reads(clock)"), "Int"))

  test("a static annotation is not checked: a type conforms to the same type annotated otherwise"):
    val b: Int @raises[MayBeNull] = 1
    val none: Int @raises[Nothing] = b
    val other: Int @reads(clock) = none
    assertEquals(declared(other), (Nil, List("reads(clock)"), "Int"))

  private def nullable(a: Int) = a.asInstanceOf[Int @strict.raises[MayBeNull]]
  private def failing(a: Int) = a.asInstanceOf[Int @strict.raises[MayFail[InvalidCast]]]
  private def generic[A](a: Int) = a.asInstanceOf[Int @strict.raises[A]]

  test("a refining annotation is kept by an alias and dropped where two branches differ"):
    val b = nullable(1)
    val k = failing(2)
    val alias = b
    val joined = if flag then b else k
    assertEquals(declared(alias), (Nil, List("raises[MayBeNull]"), "Int"))
    assertEquals(declared(joined), (Nil, Nil, "Int"))

  test("a refining annotation is forgotten freely and acquired only by a cast"):
    val b = nullable(1)
    val forgotten: Int = b
    assertEquals(forgotten, 1)
    val errors = plain(compileErrors("val bare: Int @strict.raises[MayBeNull] = 1"))
    assert(errors.contains("Required: Int @raises[MayBeNull]"), errors)
    val ascribed =
      plain(compileErrors("val x: Int @strict.raises[MayBeNull] = (flag.hashCode: @strict.raises[MayBeNull])"))
    assert(ascribed.contains("Required: Int @raises[MayBeNull]"), ascribed)

  test("refining annotations are compared by equality: a larger effect set does not admit a smaller"):
    val b = nullable(1)
    val same: Int @strict.raises[MayBeNull] = b
    assertEquals(same, 1)
    val errors = plain(compileErrors("val wider: Int @strict.raises[MayBeNull | MayFail[InvalidCast]] = b"))
    assert(errors.contains("Found: (b : Int @raises[MayBeNull])"), errors)

  test("the equality is of the annotation as written: one reached through a type parameter does not match"):
    val errors = plain(compileErrors("val same: Int @strict.raises[MayBeNull] = generic[MayBeNull](1)"))
    assert(errors.contains("Found: Int @raises[MayBeNull]"), errors)
    assert(errors.contains("Required: Int @raises[MayBeNull]"), errors)

  test("a capture set written in a type is an annotation that a macro can read"):
    val tagged: Tagged[Int]^{tz, clock} = Tagged(1)
    val (_, onType, underlying) = declared(tagged)
    assertEquals(underlying, "Tagged[Int]")
    assertEquals(onType.size, 1)
    assert(onType.head.startsWith("retains["), onType.head)
    assert(onType.head.contains("tz") && onType.head.contains("clock"), onType.head)

  test("a capture set that the compiler infers is not visible to a macro"):
    val closure = () => tz.zone
    assertEquals(declared(closure)._2, Nil)

  private val prelude = """
    import language.experimental.captureChecking
    import com.cluonflux.capful.*
    import com.cluonflux.capful.examples.*
    import com.cluonflux.capful.annotations.{reads, raises, strict}
  """

  private def errorsIn(body: String): List[String] =
    Compiler.errors(prelude + "def test(tz: TzCap, clock: ClockCap) =\n" + body)

  test("naming a capability in an annotation does not add it to a capture set"):
    assertEquals(errorsIn("""
      val onType = () => { val x: Int @reads(tz, clock) = 1; x }
      val onDefinition = () => { @reads(tz, clock) val x: Int = 1; x }
      val pure: List[() -> Int] = List(onType, onDefinition)
    """), Nil)

  test("an annotation beside a capture set leaves the check of the capture set in force"):
    assertEquals(errorsIn("""
      val stated: (() ->{tz, clock} Int) @raises[MayBeNull] = () => tz.zone.hashCode + clock.now.hashCode
    """), Nil)
    val errors = errorsIn("""
      val stated: (() ->{clock} Int) @raises[MayBeNull] = () => tz.zone.hashCode + clock.now.hashCode
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{tz, clock} Int"), errors.head)

  test("a capture set is rejected on a type that the compiler knows to be pure"):
    val errors = errorsIn("      val n: Int^{tz} = tz.zone.hashCode\n")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("Int is a pure type"), errors.head)

  test("a capture set declared on a result is enforced on its later uses"):
    val errors = errorsIn("""
      val tagged: Tagged[Int]^{tz, clock} = Tagged(tz.zone.hashCode + clock.now.hashCode)
      val fewer: Tagged[Int]^{clock} = tagged
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("Tagged[Int]^{tz, clock}"), errors.head)

  test("a capture set on a result is not inferred, and one that states too little is accepted"):
    assertEquals(errorsIn("""
      val inferred = Tagged(tz.zone.hashCode + clock.now.hashCode)
      val pure: Tagged[Int] = inferred
      val understated: Tagged[Int]^{clock} = Tagged(tz.zone.hashCode + clock.now.hashCode)
    """), Nil)

  private val contextual = """
      val e: CanBeNull ?->{tz, clock} Int = nullIf(tz.zone.hashCode, clock.now.hashCode)
  """

  test("an effect as a context function's parameter and coeffects as its capture set are both checked"):
    assertEquals(errorsIn(contextual), Nil)
    val coeffect = errorsIn("""
      val e: CanBeNull ?->{tz} Int = nullIf(tz.zone.hashCode, clock.now.hashCode)
    """)
    assertEquals(coeffect.size, 1, coeffect.mkString("\n"))
    assert(plain(coeffect.head).contains("(contextual$1: CanBeNull^?) ?->{tz, clock} Int"), coeffect.head)
    val effect = errorsIn(contextual + "      val undischarged: () ->{tz, clock} Int = () => e\n")
    assertEquals(effect.size, 1, effect.mkString("\n"))
    assert(effect.head.contains("this expression may be absent"), effect.head)

  test("coalesce discharges the effect and leaves the capture set"):
    assertEquals(errorsIn(contextual + "      val d: () ->{tz, clock} Int = () => coalesce(e, 0)\n"), Nil)
    val errors = errorsIn(contextual + "      val d: () ->{tz} Int = () => coalesce(e, 0)\n")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{e} Int"), errors.head)
