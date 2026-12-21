package com.cluonflux.capful

import java.time.{ZoneId, ZoneOffset}
import java.util.Locale

class SessionSuite extends munit.FunSuite:

  test("the constructors give the zone and the locale that they name"):
    assertEquals(TzCap.utc.zone, ZoneOffset.UTC)
    assertEquals(TzCap.systemDefault().zone, ZoneId.systemDefault())
    assertEquals(LocaleCap.root.locale, Locale.ROOT)
    assertEquals(LocaleCap.systemDefault().locale, Locale.getDefault(Locale.Category.FORMAT))

  test("the installed release of the time zone database is checked against the type"):
    val version = TzdbCap.installedVersion
    assert(version.matches("""\d{4}[a-z]"""), version)
    intercept[IllegalArgumentException](TzdbCap.installed["1970a"])

  test("each setting is reported where it is read and not bound"):
    val zone = compileErrors("def f(using TzCap) = 1; f")
    assert(zone.contains("this expression reads the time zone"), zone)
    val locale = compileErrors("def f(using LocaleCap) = 1; f")
    assert(locale.contains("this expression reads the locale"), locale)
    val release = compileErrors("""def f(using TzdbCap["2026b"]) = 1; f""")
    assert(release.contains("""this expression reads release ("2026b" : String) of the time zone database"""), release)

  test("a closure that reads a setting captures it"):
    val source = """
      import language.experimental.captureChecking
      import com.cluonflux.capful.*
      def test(tz: TzCap, locale: LocaleCap) =
        val upper: String ->{locale} String = s => s.toUpperCase(locale.locale).nn
        val zoned: () ->{tz} String = () => tz.zone.getId.nn
    """
    assertEquals(Compiler.errors(source), Nil)
    val errors = Compiler.errors(source.replace("String ->{locale} String", "String -> String"))
    assertEquals(errors.size, 1, errors.mkString("\n"))
    assert(errors.head.contains("->{locale} String"), errors.head)
