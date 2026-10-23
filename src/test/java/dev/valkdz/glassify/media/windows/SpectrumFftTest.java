package dev.valkdz.glassify.media.windows;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpectrumFftTest {
    @Test
    void pureToneLandsInItsBin() {
        int n = 2048;
        int bin = 64;
        float[] re = new float[n];
        float[] im = new float[n];
        for (int i = 0; i < n; i++) {
            re[i] = (float) Math.sin(2 * Math.PI * bin * i / n);
        }
        SpectrumCapture.fft(re, im);

        int loudest = 0;
        double loudestMagnitude = 0;
        for (int k = 1; k < n / 2; k++) {
            double magnitude = Math.hypot(re[k], im[k]);
            if (magnitude > loudestMagnitude) {
                loudestMagnitude = magnitude;
                loudest = k;
            }
        }
        assertEquals(bin, loudest);
        // A unit sine of n samples has magnitude n / 2 in its bin.
        assertEquals(n / 2.0, loudestMagnitude, n * 0.01);
    }
}
