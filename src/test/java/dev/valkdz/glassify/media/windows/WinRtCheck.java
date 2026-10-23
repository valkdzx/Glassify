package dev.valkdz.glassify.media.windows;

import com.sun.jna.Pointer;

/**
 * Manual check of the raw WinRT / Core Audio calls against a real player, without starting Minecraft:
 * {@code gradlew winrtCheck} (optionally {@code -Psource=yandex} or {@code -Psource=any}). Not part of {@code test}, since it needs
 * a player running on this PC. Exits non-zero if something fails.
 */
public final class WinRtCheck {
    private WinRtCheck() {
    }

    public static void main(String[] args) throws Exception {
        String source = args.length > 0 ? args[0] : "spotify";
        // "any" follows whatever session Windows considers current (a literal * gets expanded by the launcher).
        if (source.equals("any")) {
            source = "";
        }
        WinRt.initThread();
        try (SmtcClient client = new SmtcClient(source)) {
            Pointer session = client.findSession();
            if (session == null) {
                System.out.println("No media session for '" + source + "'. Start the player and try again.");
                System.exit(2);
            }
            try {
                long start = System.nanoTime();
                SmtcClient.Snapshot snapshot = client.read(session);
                System.out.printf("app=%s process=%s read=%dms%n", snapshot.appId(), snapshot.processName(),
                        (System.nanoTime() - start) / 1_000_000);
                System.out.println(snapshot.state());
                if (snapshot.thumbnailReference() != null) {
                    byte[] image = client.readThumbnail(snapshot.thumbnailReference());
                    System.out.println("thumbnail=" + (image == null ? "none" : image.length + " bytes"));
                    WinRt.release(snapshot.thumbnailReference());
                }
                String process = snapshot.processName();
                System.out.println("peak=" + client.peak(process));
                int pid = client.audioPid(process);
                System.out.println("audio pid=" + pid);
                if (pid != 0) {
                    SpectrumCapture capture = new SpectrumCapture(pid);
                    Thread.sleep(800);
                    float[] bands = capture.bands();
                    StringBuilder line = new StringBuilder();
                    for (float band : bands) {
                        line.append(Math.round(band * 100)).append(' ');
                    }
                    System.out.println("spectrum working=" + capture.isWorking() + " bands=" + line);
                    capture.stop();
                }
            } finally {
                WinRt.release(session);
            }
        }
        System.out.println("WinRT check passed");
    }
}
