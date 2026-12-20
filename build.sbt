scalaVersion := "3.7.3"
organization := "com.cluonflux"
name := "capful"
version := "0.1.0-SNAPSHOT"
licenses := Seq("Apache-2.0" -> url("https://www.apache.org/licenses/LICENSE-2.0"))

// Capture checking is experimental as of Scala 3.7.3, and a release compiler admits its import only under
// -experimental, which marks every definition of the library experimental in turn: a project that uses the
// library needs the option as well. Under -Yexplicit-nulls a reference type excludes null.
scalacOptions ++= Seq("-deprecation", "-feature", "-release:17", "-experimental", "-Yexplicit-nulls")

Test / fork := true
libraryDependencies ++= Seq(
  "org.scalameta" %% "munit" % "1.2.3" % Test,
  // The suites of capture checking run the whole compiler, since capture checking follows the phase that
  // munit's compileErrors observes.
  "org.scala-lang" %% "scala3-compiler" % scalaVersion.value % Test
)
