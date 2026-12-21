package com.cluonflux.capful

import language.experimental.captureChecking

// Arithmetic failures as effects. The kinds are those of the exceptions of IEEE 754, less the inexact result
// and underflow, whose results are still finite numbers. Each kind is a class that serves only as a label in
// types, and its constructor is private because no instance is ever made: a failure carries its kind in the
// type of its capability and nothing else.

// A finite operand yields an infinite result exactly: an integer divided by zero, a nonzero double divided
// by zero, the logarithm of zero.
final class DivideByZero private ()

// An operation has no meaningful result: zero divided by zero, the square root or the logarithm of a negative
// number, a negative number raised to a fractional power.
final class InvalidOperation private ()

// A result is finite in mathematics but too large in magnitude to represent.
final class Overflow private ()

// Not one of IEEE 754's kinds: a double that arrives already infinite or NaN, where a Finite is made from it.
// Where it came from, and which operation made it non-finite, is not known.
final class NotFinite private ()

// Integer division. The JVM throws ArithmeticException on division by zero, which no type records; `divide`
// declares the failure instead, so a caller must discharge it or declare it in turn.
def divide(a: Int, b: Int): Int raises DivideByZero = if b == 0 then fail[DivideByZero] else a / b

def divide(a: Long, b: Long): Long raises DivideByZero = if b == 0L then fail[DivideByZero] else a / b
