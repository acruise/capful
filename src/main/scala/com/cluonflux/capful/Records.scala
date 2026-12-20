package com.cluonflux.capful

import language.experimental.captureChecking

// The read of a field as a capability. A record that holds each field as a val of this type has a capture set
// for each field, as a path (`{event.city}`), and is declared by hand for each record type.
final class FieldCap[A](value: A) extends caps.Capability:
  def get: A = value

// A record derived for any case class, without a macro: the fields of T, as the library computes them
// for a named tuple, each wrapped in FieldCap. A field is selected by name through Selectable or by position
// through `at`, and either is a call of a method of the record, so a capture set records the record and not
// the field. The record holds the plain values and makes a capability at each selection, because capture
// checking rejects a collection whose elements are capabilities.
final class Lifted[T <: Product](record: T) extends Selectable, caps.Capability:
  type Fields = NamedTuple.Map[NamedTuple.From[T], FieldCap]
  private val names: List[String] = record.productElementNames.toList
  private val values: List[Any] = record.productIterator.toList

  def selectDynamic(name: String): FieldCap[Any] = FieldCap(values(names.indexOf(name)))

  def at[I <: Int & Singleton](index: I): FieldCap[Tuple.Elem[NamedTuple.DropNames[NamedTuple.From[T]], I]] =
    FieldCap(values(index).asInstanceOf[Tuple.Elem[NamedTuple.DropNames[NamedTuple.From[T]], I]])

// A result that may carry a capture set, `Tagged[A]^{tz, clock}`. The compiler rejects a capture set on a type
// that it knows to be pure and accepts one on a class such as this. The set is declared and is enforced on
// later uses of the result, but it is not inferred from the computation.
final class Tagged[A](val value: A)
