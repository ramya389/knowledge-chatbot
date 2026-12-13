package com.example.chatbot.core;

public final class VectorMath {
    private VectorMath() {}

    public static float[] normalize(float[] v) {
        double sum = 0;
        for (float x : v) sum += (double) x * x;
        if (sum == 0) return v;
        float norm = (float) Math.sqrt(sum);
        for (int i = 0; i < v.length; i++) v[i] /= norm;
        return v;
    }

    /** Dot product; equals cosine similarity because vectors are normalised. */
    public static double dot(float[] a, float[] b) {
        double s = 0;
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) s += (double) a[i] * b[i];
        return s;
    }
}
