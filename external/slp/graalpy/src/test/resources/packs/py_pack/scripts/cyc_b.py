"""Second half of a circular pair.

cyc_a is already registered in sys.modules when this runs, so the require returns the
partially-built module instead of re-entering the loader.
"""
A = require('cyc_a')


def seen():
    return A.MARK