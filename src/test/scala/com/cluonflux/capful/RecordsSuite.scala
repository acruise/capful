package com.cluonflux.capful

import examples.*

import language.experimental.captureChecking

import java.time.Instant

// A plain record, for the tests of Lifted.
final case class Reading(ts: Instant, city: String)

class RecordsSuite extends munit.FunSuite:

  private val prelude = """
    import language.experimental.captureChecking
    import com.cluonflux.capful.*
    import com.cluonflux.capful.examples.*
  """

  private def errorsOver(body: String): List[String] =
    Compiler.errors(prelude + "def test(event: Event) =\n" + body)

  test("a record of capabilities held as vals has a capture set for each field"):
    assertEquals(cityOf(Event(FieldCap(Instant.EPOCH.nn), FieldCap("victoria")))(), "victoria")
    assertEquals(errorsOver("      val city: () ->{event.city} String = () => event.city.get\n"), Nil)
    val errors = errorsOver("      val city: () ->{event.ts} String = () => event.city.get\n")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{event.city} String"), errors.head)

  test("a named tuple of capabilities selects by name and by position, and its reads are not tracked"):
    assertEquals(Compiler.errors(prelude + """
      def test(row: (ts: FieldCap[Int], city: FieldCap[String])) =
        val byName: () -> Int = () => row.ts.get
        val byPosition: () -> Int = () => row(0).get
    """), Nil)
    val errors = Compiler.errors(prelude + """
      def test(row: (ts: FieldCap[Int], city: FieldCap[String])) =
        val stated: () ->{row} Int = () => row.ts.get
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("cannot be tracked since its capture set is empty"), errors.head)

  test("a lifted case class selects each field by name, as a capability of the field's type"):
    val rec = Lifted(Reading(Instant.EPOCH.nn, "victoria"))
    val city: FieldCap[String] = rec.city
    val ts: FieldCap[Instant] = rec.ts
    assertEquals(city.get, "victoria")
    assertEquals(ts.get, Instant.EPOCH)

  test("a lifted case class selects each field by position"):
    val rec = Lifted(Reading(Instant.EPOCH.nn, "victoria"))
    val ts: FieldCap[Instant] = rec.at(0)
    val city: FieldCap[String] = rec.at(1)
    assertEquals(city.get, "victoria")
    assertEquals(ts.get, Instant.EPOCH)

  test("a field that the case class does not have is rejected, by name and by position"):
    val byName = compileErrors("""Lifted(Reading(Instant.EPOCH.nn, "victoria")).country""")
    assert(byName.contains("country is not a member"), byName)
    val byPosition = compileErrors("""val f: FieldCap[String] = Lifted(Reading(Instant.EPOCH.nn, "victoria")).at(2)""")
    assert(byPosition.nonEmpty)

  private def errorsLifted(body: String): List[String] =
    Compiler.errors(prelude + """
      final case class Reading(ts: Long, city: String)
      def test(rec: Lifted[Reading]) =
    """ + body)

  test("a read through a lifted record is tracked, by name and by position, as a use of the record"):
    assertEquals(errorsLifted("""
        val byName: () ->{rec} String = () => rec.city.get
        val byPosition: () ->{rec} String = () => rec.at(1).get
    """), Nil)
    val errors = errorsLifted("        val pure: () -> String = () => rec.city.get\n")
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("() ->{rec} String"), errors.head)
    val positional = errorsLifted("        val pure: () -> String = () => rec.at(1).get\n")
    assertEquals(positional.size, 1, positional.mkString("\n"))
    assert(positional.head.contains("() ->{rec} String"), positional.head)

  test("a field of a lifted record is not a path, so a capture set cannot refer to it"):
    val errors = errorsLifted("        val city: () ->{rec.city} String = () => rec.city.get\n")
    assert(errors.exists(_.contains("not an immutable path")), errors.mkString("\n"))
    assert(errors.exists(_.contains("is not a legal element of a capture set")), errors.mkString("\n"))
