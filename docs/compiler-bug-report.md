# Draft: compiler bug report for scala/scala3

Status, checked on 2026-12-21 against 3.7.3, 3.8.4, 3.9.0 and 3.10.1:

| Problem | 3.7.3 | 3.8.4 | 3.9.0 | 3.10.1 |
|---|---|---|---|---|
| Crash pickling a refinement that refers to `this` in a capture set | crash | crash | fixed | fixed |
| Wrong Java generic signature for a method with a context function result | wrong | wrong | fixed | fixed |
| Unreadable diagnostic for the same refinement | n/a (crash) | n/a (crash) | yes | yes |

Only the third is still open, so the draft below reports that one. The two fixed problems are recorded after it, with their reproductions, in case a backport is wanted or they recur. A search of scala/scala3's issues for each found no existing report.

---

## Capture checking: "Illegal capture reference" prints a self-referential refinement unrolled to eight levels

### Compiler version

3.10.1. Also 3.9.0.

### Minimized code

```scala
import language.experimental.captureChecking

trait T extends caps.SharedCapability:
  def view: G{val parent: T^{this}}^{this} = ???

final class G(val parent: T^) extends T
```

Compiled with `-experimental`.

### Output

```
-- Warning: Crash.scala:3:29
3 |  def view: G{val parent: T^{this}}^{this} = ???
  |                             ^^^^
  |                             self reference in refinement is deprecated
-- Error: Crash.scala:3:12
3 |  def view: G{val parent: T^{this}}^{this} = ???
  |            ^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^
  |Illegal capture reference: ({...}.this :
  |  {z1 =>
  |    G{
  |      val parent:
  |        T^{
  |          (z1 :
  |            {z2 =>
  |              G{
  |                val parent:
  |                  T^{
  |                    (z1 :
  |                      {z3 =>
  ... (the pattern repeats to z8; the message is about 130 lines)
```

### Expectation

The rejection is right: inside the refinement, `this` is the refinement's own self, not the enclosing trait's. The message should say so briefly instead of printing the recursive type unrolled. For example:

```
Illegal capture reference: `this` in a refinement refers to the refined type itself.
To refer to the enclosing T, give it a self alias (`trait T ...: self =>`) and write `T^{self}`.
```

The deprecation warning on the same `this` could carry the same hint.

---

## Fixed in 3.9.0: for the record

### Crash in `TreePickler.pickleNewType`

On 3.7.3 and 3.8.4, using the method above crashes the compiler, because the inferred type of a `val` is then the recursive refinement:

```scala
package p
import language.experimental.captureChecking

trait T extends caps.Capability:
  def view: G{val parent: T^{this}}^{this} = ???

final class G(val parent: T^) extends T

def use(t: T) =
  val v = t.view
```

```
error when pickling type ({...}.this : ...
Exception in thread "main" java.lang.AssertionError: assertion failed: RecType(RefinedType(TypeRef(ThisType(
  TypeRef(NoPrefix,module class p)),class G),parent,AnnotatedType(...retains...SingletonTypeTree(This(Ident()))...
	at scala.runtime.Scala3RunTime$.assertFailed(Scala3RunTime.scala:8)
	at dotty.tools.dotc.core.tasty.TreePickler.pickleNewType(TreePickler.scala:262)
	at dotty.tools.dotc.core.tasty.TreePickler.pickleType(TreePickler.scala:183)
```

Without the `val`, the same code gets the "Illegal capture reference" error, because capture checking runs after pickling. Without capture checking, it compiles.

### Generic signature of a method with a context function result

Not specific to capture checking. On 3.7.3 and 3.8.4:

```scala
package p

final class Cap
object Api:
  def f(a: Int): Cap ?=> Int = a
```

`javap -s` on `Api$` shows a generic signature that disagrees with the descriptor:

```
public scala.Function1<p.Cap, java.lang.Object> f(int);
  descriptor: (ILp/Cap;)I
```

javac trusts the signature, so a Java caller can't make the real call, and the call it accepts fails when run:

```java
Api.f(1, new Cap());                          // error: required: int, found: int,Cap
(Integer) Api.f(1).apply(new Cap());          // compiles; NoSuchMethodError: 'scala.Function1 p.Api.f(int)'
```

From 3.9.0 the signature is `public int f(int, p.Cap)`. It also misled the investigation that found it: plain `javap` suggested that a method declared with capful's `raises` alias returns a boxed closure, when it takes the capability as a parameter and returns an `int`.
