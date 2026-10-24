package dev.valkdz.glassify.media;

/**
 * Turns a stream of mono samples into 16 log-spaced frequency bands (0..1, low to high) for the island's
 * equalizer, with a slow automatic gain. Shared by the Windows and Linux audio captures; not thread-safe except
 * {@link #bands()} and {@link #level()}, which may be read from any thread.
 */
public final class SpectrumAnalyzer {
    public static final int BAND_COUNT = 16;
    private static final int FFT_SIZE = 2048;
    private static final float MIN_FREQUENCY = 50;
    private static final float MAX_FREQUENCY = 14000;
    /** Average bin magnitude treated as "full scale" at minimum; music is well above it, noise far below. */
    private static final float MIN_REFERENCE_LEVEL = 1.0f;

    private final float[] bands = new float[BAND_COUNT];
    private final float[] ring = new float[FFT_SIZE];
    private final float[] window = new float[FFT_SIZE];
    private final int[] bandStart = new int[BAND_COUNT];
    private final int[] bandEnd = new int[BAND_COUNT];
    private int ringPos;
    private float loudest = 1e-3f;
    private volatile float level;

    public SpectrumAnalyzer(int sampleRate) {
        for (int i = 0; i < FFT_SIZE; i++) {
            window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / (FFT_SIZE - 1)));
        }
        float binHz = (float) sampleRate / FFT_SIZE;
        for (int b = 0; b < BAND_COUNT; b++) {
            double low = MIN_FREQUENCY * Math.pow(MAX_FREQUENCY / MIN_FREQUENCY, (double) b / BAND_COUNT);
            double high = MIN_FREQUENCY * Math.pow(MAX_FREQUENCY / MIN_FREQUENCY, (double) (b + 1) / BAND_COUNT);
            bandStart[b] = Math.max(1, (int) Math.floor(low / binHz));
            bandEnd[b] = Math.max(bandStart[b] + 1, (int) Math.ceil(high / binHz));
        }
    }

    /** Adds one mono sample (-1..1). */
    public void push(float sample) {
        ring[ringPos] = sample;
        ringPos = (ringPos + 1) % FFT_SIZE;
    }

    /** Band levels, 0..1, low to high frequency. Returns a copy. */
    public float[] bands() {
        synchronized (bands) {
            return bands.clone();
        }
    }

    /** Overall output level of the last window, 0..1 (RMS, scaled like a meter). */
    public float level() {
        return level;
    }

    /** Recomputes the bands from the last FFT_SIZE samples. */
    public void analyze() {
        float[] re = new float[FFT_SIZE];
        float[] im = new float[FFT_SIZE];
        double power = 0;
        for (int i = 0; i < FFT_SIZE; i++) {
            float sample = ring[(ringPos + i) % FFT_SIZE];
            power += sample * sample;
            re[i] = sample * window[i];
        }
        level = (float) Math.min(1, Math.sqrt(power / FFT_SIZE) * 3);
        fft(re, im);

        float[] levels = new float[BAND_COUNT];
        float frameMax = 0;
        for (int b = 0; b < BAND_COUNT; b++) {
            float sum = 0;
            for (int k = bandStart[b]; k < bandEnd[b] && k < FFT_SIZE / 2; k++) {
                sum += (float) Math.sqrt(re[k] * re[k] + im[k] * im[k]);
            }
            // Higher bands cover more bins and music has less energy there; tilt them up a bit.
            float bandLevel = sum / (bandEnd[b] - bandStart[b]) * (1 + b * 0.18f);
            levels[b] = bandLevel;
            frameMax = Math.max(frameMax, bandLevel);
        }
        // Slow automatic gain: quiet tracks still fill the bars, loud ones don't clip.
        loudest = Math.max(frameMax, loudest * 0.995f);
        // Absolute floor so silence (dither noise) isn't amplified into full bars.
        loudest = Math.max(loudest, MIN_REFERENCE_LEVEL);
        synchronized (bands) {
            for (int b = 0; b < BAND_COUNT; b++) {
                double db = 20 * Math.log10(Math.max(1e-6, levels[b] / loudest));
                bands[b] = (float) Math.max(0, Math.min(1, (db + 42) / 42));
            }
        }
    }

    /** In-place iterative radix-2 FFT. */
    static void fft(float[] re, float[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                float t = re[i];
                re[i] = re[j];
                re[j] = t;
                t = im[i];
                im[i] = im[j];
                im[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double angle = -2 * Math.PI / len;
            float wRe = (float) Math.cos(angle);
            float wIm = (float) Math.sin(angle);
            for (int i = 0; i < n; i += len) {
                float curRe = 1;
                float curIm = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k;
                    int b = a + len / 2;
                    float tRe = re[b] * curRe - im[b] * curIm;
                    float tIm = re[b] * curIm + im[b] * curRe;
                    re[b] = re[a] - tRe;
                    im[b] = im[a] - tIm;
                    re[a] += tRe;
                    im[a] += tIm;
                    float nextRe = curRe * wRe - curIm * wIm;
                    curIm = curRe * wIm + curIm * wRe;
                    curRe = nextRe;
                }
            }
        }
    }
}
