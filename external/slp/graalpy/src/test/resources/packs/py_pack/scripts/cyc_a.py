"""First half of a circular pair.

``require('cyc_b')`` runs while this module is still mid-execution, so cyc_b sees a
partially-built cyc_a. MARK is therefore set after the require returns, and cyc_b
reads it lazily through a function rather than at import time.
"""
B = require('cyc_b')
MARK = 'set-in-a'


def seen():
    return B.A.MARK