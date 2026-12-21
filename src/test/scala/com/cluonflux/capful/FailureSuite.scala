package com.cluonflux.capful

import examples.*

class FailureSuite extends munit.FunSuite:

  test("a function that may fail is rejected where no capability of its kind is in scope"):
    val errors = compileErrors("""val n: Int = cast("12")""")
    assert(errors.contains("this expression may fail with"), errors)
    assert(errors.contains("InvalidCast"), errors)
    assert(errors.contains("discharge it with getOrElse, orElse or orNull"), errors)

  test("tryCast exchanges the failure for null, which coalesce discharges"):
    assertEquals(coalesce(tryCast("12"), 0), 12)
    assertEquals(coalesce(tryCast("twelve"), 0), 0)

  test("tryCast alone is rejected where null is not allowed for"):
    val errors = compileErrors("""val n: Int = tryCast("12")""")
    assert(errors.contains("this expression may be absent"), errors)
    assert(errors.contains("CanBeNull"), errors)

  test("tryCast does not discharge a failure in its argument, of another kind or of its own"):
    val other = compileErrors("""val n: Int = coalesce(tryCast(divide(6, 0).toString), 0)""")
    assert(other.contains("this expression may fail with"), other)
    assert(other.contains("DivideByZero"), other)
    val own = compileErrors("""val n: Int = coalesce(tryCast(cast("six").toString), 0)""")
    assert(own.contains("this expression may fail with"), own)
    assert(own.contains("InvalidCast"), own)

  test("orNull discharges the kind that it states and no other"):
    assertEquals(coalesce(orNull[DivideByZero, Int](divide(6, 0)), -1), -1)
    assertEquals(coalesce(orNull[DivideByZero, Int](divide(6, 3)), -1), 2)
    val errors = compileErrors("""val n: Int = coalesce(orNull[InvalidCast, Int](divide(6, 0)), -1)""")
    assert(errors.contains("this expression may fail with"), errors)
    assert(errors.contains("DivideByZero"), errors)

  test("getOrElse discharges the failure with a default and needs no allowance for null"):
    val n: Int = getOrElse[InvalidCast, Int](cast("twelve"), 0)
    assertEquals(n, 0)
    assertEquals(getOrElse[InvalidCast, Int](cast("12"), 0), 12)

  test("getOrElse does not discharge a failure in its default"):
    val errors = compileErrors("""val n: Int = getOrElse[InvalidCast, Int](cast("twelve"), cast("zero"))""")
    assert(errors.contains("this expression may fail with"), errors)
    assert(errors.contains("InvalidCast"), errors)
    // with an outer handler the default's failure is the outer one's to handle
    assertEquals(getOrElse[InvalidCast, Int](getOrElse[InvalidCast, Int](cast("twelve"), cast("zero")), -1), -1)

  test("orElse keeps the effect, whether or not the alternative fails"):
    val errors = compileErrors("""val n: Int = orElse[InvalidCast, Int](cast("twelve"), 12)""")
    assert(errors.contains("this expression may fail with"), errors)
    assert(errors.contains("InvalidCast"), errors)
    def first(a: String, b: String) = getOrElse[InvalidCast, Int](orElse[InvalidCast, Int](cast(a), cast(b)), -1)
    assertEquals(first("12", "13"), 12)
    assertEquals(first("twelve", "13"), 13)
    assertEquals(first("twelve", "thirteen"), -1)

  test("a capability for either of two kinds serves an expression that may fail with both"):
    def quotient(a: String, b: String) =
      coalesce(orNull[InvalidCast | DivideByZero, Int](divide(cast(a), cast(b))), -1)
    assertEquals(quotient("6", "3"), 2)
    assertEquals(quotient("6", "0"), -1)
    assertEquals(quotient("six", "3"), -1)

  test("with a handler for each kind, a failure reaches the handler of its own kind"):
    def quotient(a: String, b: String) =
      coalesce(orNull[InvalidCast, Int](coalesce(orNull[DivideByZero, Int](divide(cast(a), cast(b))), -1)), -2)
    assertEquals(quotient("6", "3"), 2)
    assertEquals(quotient("6", "0"), -1)
    assertEquals(quotient("six", "3"), -2)

  test("the kind that a handler discharges is inferred from its body, and is then every kind that the body has"):
    assertEquals(getOrElse(cast("twelve"), 0), 0)
    assertEquals(coalesce(orNull(cast("twelve")), 0), 0)
    assertEquals(getOrElse(divide(cast("6"), 0), -1), -1)
    assertEquals(getOrElse(divide(cast("six"), 3), -1), -1)
    assertEquals(getOrElse(divide(cast("6"), 3), -1), 2)

  private val prelude = """
    import language.experimental.captureChecking
    import com.cluonflux.capful.*
    import com.cluonflux.capful.examples.*
  """

  // A closure that uses the capability after the handler that supplied it has returned.
  private val leak = """
    import com.cluonflux.capful.*
    import com.cluonflux.capful.examples.*
    def later(using CanBeNull): () => Int = orNull[InvalidCast, () => Int](() => cast("six"))
  """

  test("with capture checking, a capability cannot leave its handler"):
    val errors = Compiler.errors("import language.experimental.captureChecking\n" + leak)
    assert(errors.nonEmpty)
    // the closure's type captures the context parameter of orNull's argument
    assert(errors.exists(e => e.contains("CanFail") && e.contains("() ->{contextual$1} Int")), errors.mkString("\n"))

  test("without capture checking, the same program compiles"):
    assertEquals(Compiler.errors(leak), Nil)

  private def errorsIn(body: String): List[String] =
    Compiler.errors(prelude + "def test(tz: TzCap, clock: ClockCap) =\n" + body)

  test("two effects as the parameters of a context function, beside a capture set, are each checked"):
    val stated = """
      val e: (CanBeNull, CanFail[DivideByZero]) ?->{tz, clock} Int =
        divide(tryCast(tz.zone.toString), clock.now.hashCode)
    """
    assertEquals(errorsIn(stated), Nil)
    val effect = errorsIn("""
      val e: CanBeNull ?->{tz, clock} Int = divide(tryCast(tz.zone.toString), clock.now.hashCode)
    """)
    assertEquals(effect.size, 1, effect.mkString("\n"))
    assert(effect.head.contains("this expression may fail with"), effect.head)
    assert(effect.head.contains("DivideByZero"), effect.head)
    // discharging the failure leaves null, and discharging null leaves the capture set
    assertEquals(errorsIn(stated + """
      val d: () ->{tz, clock} Int = () => coalesce(orNull[DivideByZero, Int](e), 0)
    """), Nil)

  test("the order of the effects in a context function's type does not matter where it is used"):
    assertEquals(errorsIn("""
      val e: (CanBeNull, CanFail[DivideByZero]) ?->{tz} Int = divide(nullIf(tz.zone.hashCode, 0), 2)
      val reordered: (CanFail[DivideByZero], CanBeNull) ?->{tz} Int = e
    """), Nil)

  test("an expression with fewer effects is accepted where more are allowed for"):
    assertEquals(errorsIn("""
      val fewer: CanBeNull ?->{tz} Int = nullIf(tz.zone.hashCode, 0)
      val more: (CanBeNull, CanFail[DivideByZero]) ?->{tz} Int = fewer
      def twice(f: CanBeNull ?=> Int)(using CanBeNull): Int = f + f
      val none: CanBeNull ?->{tz} Int = twice(tz.zone.hashCode)
    """), Nil)

  test("an effectful closure that reads the context passes through a method of the collections library"):
    assertEquals(errorsIn("""
      val xs: CanBeNull ?->{tz, clock} List[Int] =
        List(1, 2).map(x => nullIf(x + tz.zone.hashCode, clock.now.hashCode))
    """), Nil)
    val errors = errorsIn("""
      val xs: CanBeNull ?->{tz} List[Int] =
        List(1, 2).map(x => nullIf(x + tz.zone.hashCode, clock.now.hashCode))
    """)
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("clock"), errors.head)

  test("the raises alias stands for the using clause, in a definition and in the type of a val"):
    def halve(n: Int): Int raises DivideByZero = divide(n, 2)
    def third(n: Int)(using CanFail[DivideByZero]): Int = divide(n, 3)
    val both: Int raises DivideByZero = halve(12) + third(12)
    assertEquals(getOrElse(both, -1), 10)
    val errors = compileErrors("""
      def halve(n: Int): Int raises DivideByZero = divide(n, 2)
      val n: Int = halve(12)
    """)
    assert(errors.contains("this expression may fail with"), errors)
    assert(errors.contains("DivideByZero"), errors)

  test("with capture checking, two aliases cannot be nested, and two effects are two parameters of one type"):
    val nested = Compiler.errors(prelude + """
      type nullable[A] = CanBeNull ?=> A
      def parsed(s: String): nullable[Int raises DivideByZero] = divide(tryCast(s), 2)
    """)
    assert(nested.nonEmpty)
    // the compiler wraps long types across lines, so whitespace is removed before the type is matched
    assert(nested.exists(_.replaceAll("\\s+", "").contains("?->{contextual$")), nested.mkString("\n"))
    assertEquals(Compiler.errors(prelude + """
      def parsed(s: String): (CanBeNull, CanFail[DivideByZero]) ?=> Int = divide(tryCast(s), 2)
      def total(s: String): Int = coalesce(getOrElse(parsed(s), 0), -1)
    """), Nil)

  test("a method declared with raises compiles as one with a using clause, and a handler takes a closure"):
    def erasure(m: java.lang.reflect.Method): (List[Class[?]], Class[?]) =
      (m.getParameterTypes.nn.toList.map(_.nn), m.getReturnType.nn)
    val shapes = Shapes.getClass.getMethods.nn.map(m => m.nn.getName.nn -> m.nn).toMap
    val unboxed = (List(java.lang.Integer.TYPE, classOf[CanFail[?]]), java.lang.Integer.TYPE)
    assertEquals(erasure(shapes("viaAlias")), unboxed)
    assertEquals(erasure(shapes("viaUsing")), unboxed)
    val handler = Class.forName("com.cluonflux.capful.Failure$package$").nn.getMethods.nn.find(_.nn.getName == "getOrElse").get.nn
    assertEquals(erasure(handler), (List(classOf[Function1[?, ?]], classOf[Function0[?]]), classOf[Object]))

// The two spellings of a failing method, whose erasures the test above compares.
object Shapes:
  def viaAlias(a: Int): Int raises DivideByZero = a
  def viaUsing(a: Int)(using CanFail[DivideByZero]): Int = a
