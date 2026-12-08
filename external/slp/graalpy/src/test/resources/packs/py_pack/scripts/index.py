"""Test package entry point.

Exercises the three ways a GraalPy script reaches a sibling module: a direct
``require`` call, a plain ``import``, and a ``from ... import``.
"""
import shared
from shared import double

A = double(21)
B = shared.VALUE
L = require('leaf').LEAF

PUB = 1
_priv = 2


def greet(name):
    return f'hello {name}'


def add(a, b):
    return a + b