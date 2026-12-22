// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann

/** multianewarray (tinyjvm.Rt traps) with 2, 3 and 4 dimensions, partial dimensions and an operand below. */
public class MultiArray {
    static int sum(int base, int[][] g) {
        int s = base;
        for (int[] row : g) for (int v : row) s += v;
        return s;
    }

    public static void main(String[] args) {
        int[][] g = new int[3][4];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 4; j++) g[i][j] = i * 10 + j;
        System.out.println(g.length + " " + g[2].length + " " + g[2][3] + " " + sum(100, new int[2][5]) + " " + sum(1, g));
        long[][][] cube = new long[2][3][4];
        cube[1][2][3] = 1234567890123L;
        System.out.println(cube[1].length + " " + cube[1][2].length + " " + cube[1][2][3] + " " + cube[0][0][0]);
        String[][] names = new String[2][2];
        names[1][0] = "x";
        System.out.println(names[1][0] + names[0][1]);
        char[][][][] h = new char[2][2][2][3];
        h[1][1][1][2] = 'z';
        System.out.println(h[1][1][1][2] + " " + h[1][1][1].length);
        int[][][] part = new int[2][3][];
        System.out.println(part[1].length + " " + (part[1][2] == null));
        try {
            int[][] bad = new int[2][-1];
            System.out.println(bad.length);
        } catch (NegativeArraySizeException e) {
            System.out.println("negative");
        }
    }
}
