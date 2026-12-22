// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// The icon of a WiFi network in a list: the signal strength as four bars of rising height (the bars of
// WifiNetwork.bars() filled, the others grey), and a padlock before them when the network is secured.
public class WifiSignalIcon implements Menu.Icon {
    private static final int EMPTY = 0xCAC4D0;
    private static final int BAR_WIDTH = 3;
    private static final int GAP = 2;

    private final int bars;
    private final boolean secure;

    public WifiSignalIcon(WifiNetwork network) {
        this(network.bars(), network.secure);
    }

    public WifiSignalIcon(int bars, boolean secure) {
        this.bars = bars;
        this.secure = secure;
    }

    @Override
    public void paint(int right, int centerY, int color) {
        int bottom = centerY + 7;
        int left = right - 4 * BAR_WIDTH - 3 * GAP;
        for (int i = 0; i < 4; i++) {
            int h = 4 + 3 * i;
            Canvas.fillRect(left + i * (BAR_WIDTH + GAP), bottom - h, BAR_WIDTH, h, i < bars ? color : EMPTY);
        }
        if (secure) {
            // the padlock: a body and the shackle above it
            int lx = left - 16;
            Canvas.fillRect(lx, centerY, 10, 7, color);
            Canvas.fillRect(lx + 1, centerY - 5, 2, 5, color);
            Canvas.fillRect(lx + 7, centerY - 5, 2, 5, color);
            Canvas.fillRect(lx + 1, centerY - 6, 8, 2, color);
        }
    }
}
