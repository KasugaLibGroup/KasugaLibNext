"""Example GraalPy script package.

Demonstrates the idioms the Python backend supports that the JavaScript backend does not have an
equivalent for: a plain ``import`` of a sibling module, Python's own truthiness rules, and unbounded
integer arithmetic.
"""
import helpers

console.log(f'[graalpy-test] python {__import__("sys").version.split()[0]}')

# require() and import both resolve siblings inside this package.
value = require('helpers').BASE
doubled = helpers.double(value)

console.log(f'[graalpy-test] BASE={value} doubled={doubled}')

# Python truthiness: empty containers and None are false, "false" and "0" are true.
assert not []
assert not {}
assert not set()
assert not None
assert 'false'
assert '0'

# Python integers are unbounded; they survive the boundary as BigInteger, not a saturated long.
big = 2 ** 70
console.log(f'[graalpy-test] 2**70 = {big}')

console.log('[graalpy-test] example package loaded')