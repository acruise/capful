package com.cluonflux.capful

import java.nio.file.{Files, Paths}

// The README's example is checked against the library in three ways: it compiles, with capture checking; each
// call in the block that follows it returns the value its comment gives; and each line in the block after that is
// rejected with the message its comment gives. The tests run with the project's directory as working directory.
class ReadmeSuite extends munit.FunSuite:

  private val blocks: List[String] =
    val readme = Files.readString(Paths.get("README.md")).nn
    "(?s)```scala\n(.*?)```".r.findAllMatchIn(readme).map(_.group(1)).toList

  private val example = blocks(0)
  private val runs = blocks(1)
  private val rejections = blocks(2)

  // A line of the example's body, before which the rejected lines are inserted.
  private val anchor = "  val total:"

  test("the example in the README compiles"):
    assertEquals(Compiler.errors(example), Nil)

  test("each call of the example returns the value that the README gives"):
    val calls = runs.linesIterator.filter(_.contains("//")).toList.map: line =>
      val (call, comment) = line.splitAt(line.indexOf("//"))
      (call.trim, comment.drop(2).trim.takeWhile(c => c.isDigit || c == '-').toInt)
    assert(calls.nonEmpty)
    val source = example + "\nobject ReadmeRuns:\n  def results: List[Int] = List(" + calls.map(_._1).mkString(", ") + ")\n"
    val (errors, dir) = Compiler.compile(source)
    assertEquals(errors, Nil)
    val loader = java.net.URLClassLoader(Array(dir.toUri.nn.toURL.nn), getClass.getClassLoader)
    val runsObject = loader.loadClass("ReadmeRuns$").nn
    val module = runsObject.getField("MODULE$").nn.get(null)
    val results = runsObject.getMethod("results").nn.invoke(module).asInstanceOf[List[Int]]
    assertEquals(results, calls.map(_._2))

  test("each line that the README says is rejected is rejected with the message given"):
    val cases = rejections.split("\n\n").nn.toList.map: group =>
      val lines = group.nn.linesIterator.toList
      val code = lines.filterNot(_.trim.startsWith("//")).mkString("\n")
      val message = lines.find(_.startsWith("// error: ")).get.stripPrefix("// error: ")
      (code, message)
    assertEquals(cases.size, 4)
    assert(example.contains(anchor), anchor)
    for (code, message) <- cases do
      val errors = Compiler.errors(example.replace(anchor, "  " + code + "\n" + anchor))
      assertEquals(errors.size, 1, s"$code\n${errors.mkString("\n")}")
      assert(errors.head.contains(message), s"$code\n${errors.head}")
