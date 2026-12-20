package com.cluonflux.capful.annotations

import scala.quoted.*

// Reads back what is declared at the binding of a val, as a macro sees it: the annotations of the definition,
// the annotations of its type, outermost first, and the type beneath them. A capture set that is written in the
// type appears among the second as `retains[...]`, which is the annotation that the syntax `T^{...}` stands for.
// A capture set that the compiler infers does not appear, because capture checking runs after macros expand.
// A later checker would begin from this information; the macro itself checks nothing.
object Declared:

  inline def of(inline x: Any): (List[String], List[String], String) = ${ impl('x) }

  private def impl(x: Expr[Any])(using Quotes): Expr[(List[String], List[String], String)] =
    import quotes.reflect.*

    def reference(t: Term): Term = t match
      case Inlined(_, _, u) => reference(u)
      case Typed(u, _)      => reference(u)
      case u                => u

    def short(t: TypeRepr): String = Printer.TypeReprShortCode.show(t)

    def render(annotation: Term): String =
      def arguments(t: Term): List[Term] = t match
        case Apply(f, as) => arguments(f) ++ as.flatMap:
          case Typed(Repeated(xs, _), _) => xs
          case Repeated(xs, _)           => xs
          case a                         => List(a)
        case _ => Nil
      val as = arguments(annotation).map(_.show(using Printer.TreeShortCode))
      short(annotation.tpe) + (if as.isEmpty then "" else as.mkString("(", ", ", ")"))

    def layers(t: TypeRepr): (List[String], String) = t match
      case AnnotatedType(underlying, annotation) =>
        val (inner, base) = layers(underlying)
        (render(annotation) :: inner, base)
      case _ => (Nil, short(t))

    val symbol = reference(x.asTerm).symbol
    val declared = symbol.tree match
      case v: ValDef => v.tpt.tpe
      case _         => report.errorAndAbort("Declared.of expects a reference to a val")
    val (onType, underlying) = layers(declared)
    Expr((symbol.annotations.map(render), onType, underlying))
