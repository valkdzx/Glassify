package dev.valkdz.glassify.media.linux;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The pw-record fallback: finding the player's node in pw-dump and reading raw or WAV output. */
class PipeWireCaptureTest {
    private static final String DUMP = """
            [
              {"id": 33, "type": "PipeWire:Interface:Node", "info": {"props": {"media.class": "Audio/Sink", "node.name": "alsa_output"}}},
              {"id": 81, "type": "PipeWire:Interface:Node", "info": {"props": {"media.class": "Stream/Output/Audio",
                "application.name": "OpenAL Soft", "application.process.binary": "java", "object.serial": 224}}},
              {"id": 95, "type": "PipeWire:Interface:Node", "info": {"props": {"media.class": "Stream/Output/Audio",
                "application.name": "spotify", "object.serial": 301}}},
              {"id": 7, "type": "PipeWire:Interface:Client", "info": {"props": {"application.name": "spotify"}}}
            ]
            """;

    @Test
    void findsThePlayersOutputStream() {
        assertEquals("301", LinuxSpectrumCapture.matchNode(DUMP, "spotify"));
        assertNull(LinuxSpectrumCapture.matchNode(DUMP, "firefox"));
        assertNull(LinuxSpectrumCapture.matchNode("not json", "spotify"));
    }

    @Test
    void rawSamplesPassThrough() throws IOException {
        InputStream pcm = LinuxSpectrumCapture.pcm(new ByteArrayInputStream(floats(0.5f, -0.25f)));
        assertEquals(0.5f, readFloat(pcm));
        assertEquals(-0.25f, readFloat(pcm));
    }

    @Test
    void wavHeaderIsSkipped() throws IOException {
        ByteArrayOutputStream wav = new ByteArrayOutputStream();
        wav.writeBytes("RIFF".getBytes(StandardCharsets.US_ASCII));
        wav.writeBytes(intLe(-1));
        wav.writeBytes("WAVE".getBytes(StandardCharsets.US_ASCII));
        wav.writeBytes("fmt ".getBytes(StandardCharsets.US_ASCII));
        wav.writeBytes(intLe(16));
        wav.writeBytes(new byte[16]);
        wav.writeBytes("data".getBytes(StandardCharsets.US_ASCII));
        wav.writeBytes(intLe(-1));
        wav.writeBytes(floats(0.75f));
        InputStream pcm = LinuxSpectrumCapture.pcm(new ByteArrayInputStream(wav.toByteArray()));
        assertEquals(0.75f, readFloat(pcm));
    }

    private static byte[] floats(float... values) {
        ByteBuffer buffer = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : values) {
            buffer.putFloat(value);
        }
        return buffer.array();
    }

    private static byte[] intLe(int value) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array();
    }

    private static float readFloat(InputStream in) throws IOException {
        byte[] bytes = new DataInputStream(in).readNBytes(4);
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getFloat();
    }
}
