// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// A chart of one or more series, drawn as connected points. The value scale is the range of the
// values shown; a series keeps at most the last MAX_POINTS values.
public class LineChart extends Widget {
    private static final int MAX_POINTS = 64;
    private static final int BACKGROUND = 0xF3EDF7;
    private static final int GRID = 0xCAC4D0;
    private static final int ON_SURFACE = 0x1D1B20;

    private final String title;
    private final ArrayList<int[]> colors = new ArrayList<int[]>();
    private final ArrayList<ArrayList<Float>> series = new ArrayList<ArrayList<Float>>();

    public LineChart(int x, int y, int width, int height, String title) {
        super(x, y, width, height);
        this.title = title;
    }

    // Adds a series in the color rgb (0xRRGGBB); returns its index.
    public int addSeries(int rgb) {
        colors.add(new int[] {rgb});
        series.add(new ArrayList<Float>());
        return series.size() - 1;
    }

    public void addValue(int index, float value) {
        ArrayList<Float> s = series.get(index);
        s.add(value);
        if (s.size() > MAX_POINTS) s.remove(0);
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, 12, BACKGROUND);
        Canvas.text(Canvas.BODY, title, absX + 10, absY + 6, ON_SURFACE);
        int top = absY + 28;
        int bottom = absY + height - 10;
        int left = absX + 10;
        int right = absX + width - 10;
        Canvas.fillRect(left, bottom, right - left, 1, GRID);

        float lo = Float.MAX_VALUE;
        float hi = -Float.MAX_VALUE;
        for (ArrayList<Float> s : series) {
            for (Float v : s) {
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
        }
        if (lo > hi) return;
        if (hi == lo) hi = lo + 1f;

        for (int k = 0; k < series.size(); k++) {
            ArrayList<Float> s = series.get(k);
            int color = colors.get(k)[0];
            int n = s.size();
            for (int i = 0; i < n; i++) {
                float v = s.get(i);
                int px = left + (n > 1 ? i * (right - left) / (n - 1) : (right - left) / 2);
                int py = bottom - (int) ((v - lo) / (hi - lo) * (bottom - top));
                if (i > 0) {
                    float pv = s.get(i - 1);
                    int ppx = left + (i - 1) * (right - left) / (n - 1);
                    int ppy = bottom - (int) ((pv - lo) / (hi - lo) * (bottom - top));
                    drawLine(ppx, ppy, px, py, color);
                }
                Canvas.fillRoundRect(px - 2, py - 2, 5, 5, 2, color);
            }
        }
    }

    // A line of small squares between two points.
    private void drawLine(int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int i = 0; i <= steps; i++) {
            int px = steps == 0 ? x0 : x0 + (x1 - x0) * i / steps;
            int py = steps == 0 ? y0 : y0 + (y1 - y0) * i / steps;
            Canvas.fillRect(px, py, 2, 2, color);
        }
    }
}
