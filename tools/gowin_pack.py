#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Phil Schatzmann
"""gowin_pack (apycula) with one fix, same command line.

apycula 0.33 cannot pack a GW2A design that uses the left-hand rPLL
(X0Y45): GW2A.get_pll_bels sets the cell step only for the right-hand
one and fails with "UnboundLocalError: offx". The HDMI build needs both
PLLs (rtl/pll.v for the system clock, rtl/hdmi_phy.v for the pixel
clock). The fix steps right for the left PLL, as apycula's GW1N_9 does.
The installed package is not changed: the method is replaced at run time.
"""
import sys

from apycula import gowin_pack as gp


def _get_pll_bels(self, bel):
    """PLL occupies four cells, towards the middle of the chip."""
    offx = -1 if bel.x > 27 else 1
    for off in range(4):
        yield (bel.x + offx * off, bel.y)


if hasattr(gp, "GW2A"):
    gp.GW2A.get_pll_bels = _get_pll_bels

if __name__ == "__main__":
    sys.exit(gp.main())
