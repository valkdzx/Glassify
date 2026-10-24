package dev.valkdz.glassify.media.windows;

import dev.valkdz.glassify.media.SpectrumAnalyzer;
import com.sun.jna.CallbackReference;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.LongByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.StdCallLibrary;
import dev.valkdz.glassify.Glassify;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Captures the audio of one process (and its children) with WASAPI process loopback
 * (Windows 10 build 20348+ / Windows 11) and turns it into log-spaced frequency bands with an FFT.
 * Runs on its own thread; {@link #bands()} can be read from any thread.
 */
public final class SpectrumCapture {
    public static final int BAND_COUNT = SpectrumAnalyzer.BAND_COUNT;

    private static final GUID IID_IUNKNOWN = new GUID("{00000000-0000-0000-C000-000000000046}");
    private static final GUID IID_IAGILE_OBJECT = new GUID("{94EA2B94-E9CC-49E0-C0FF-EE64CA8F5B90}");
    private static final GUID IID_COMPLETION_HANDLER = new GUID("{41D949AB-9862-444A-80F6-C261334DA5EB}");
    private static final GUID IID_IAUDIO_CLIENT = new GUID("{1CB9AD4C-DBFA-4C32-B178-C2F568A703B2}");
    private static final GUID IID_IAUDIO_CAPTURE_CLIENT = new GUID("{C8ADBD64-E71E-48A0-A4DE-185C395CD317}");
    private static final String PROCESS_LOOPBACK_DEVICE = "VAD\\Process_Loopback";

    private static final int E_NOINTERFACE = 0x80004002;
    private static final int VT_BLOB = 65;
    private static final int ACTIVATION_TYPE_PROCESS_LOOPBACK = 1;
    private static final int LOOPBACK_MODE_INCLUDE_TREE = 0;
    private static final int AUDCLNT_STREAMFLAGS_LOOPBACK = 0x00020000;
    private static final int AUDCLNT_STREAMFLAGS_EVENTCALLBACK = 0x00040000;
    private static final int AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM = 0x80000000;
    private static final int AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY = 0x08000000;
    private static final int AUDCLNT_BUFFERFLAGS_SILENT = 0x2;

    // IAudioClient / IAudioCaptureClient / IActivateAudioInterfaceAsyncOperation slots (plain COM).
    private static final int CLIENT_INITIALIZE = 3;
    private static final int CLIENT_START = 10;
    private static final int CLIENT_STOP = 11;
    private static final int CLIENT_SET_EVENT_HANDLE = 13;
    private static final int CLIENT_GET_SERVICE = 14;
    private static final int CAPTURE_GET_BUFFER = 3;
    private static final int CAPTURE_RELEASE_BUFFER = 4;
    private static final int CAPTURE_GET_NEXT_PACKET_SIZE = 5;
    private static final int OPERATION_GET_ACTIVATE_RESULT = 3;

    private static final int SAMPLE_RATE = 44100;
    private static final int CHANNELS = 2;
    private static final long ANALYZE_INTERVAL_NS = TimeUnit.MILLISECONDS.toNanos(16);

    private interface MmDevApi extends StdCallLibrary {
        MmDevApi INSTANCE = Native.load("mmdevapi", MmDevApi.class);

        int ActivateAudioInterfaceAsync(WString deviceInterfacePath, GUID riid, Pointer activationParams,
                                        Pointer completionHandler, PointerByReference operation);
    }

    private interface QueryInterfaceFn extends StdCallLibrary.StdCallCallback {
        int invoke(Pointer self, Pointer riid, Pointer result);
    }

    private interface RefCountFn extends StdCallLibrary.StdCallCallback {
        int invoke(Pointer self);
    }

    private interface ActivateCompletedFn extends StdCallLibrary.StdCallCallback {
        int invoke(Pointer self, Pointer operation);
    }

    private final int pid;
    private final SpectrumAnalyzer analyzer = new SpectrumAnalyzer(SAMPLE_RATE);
    private volatile boolean running = true;
    private volatile boolean failed;
    @SuppressWarnings({"unused", "FieldCanBeLocal"})
    private Object[] handlerParts;
    private final Thread thread;

    public SpectrumCapture(int pid) {
        this.pid = pid;
        thread = new Thread(this::run, "Glassify-Spectrum");
        thread.setDaemon(true);
        thread.start();
    }

    public int pid() {
        return pid;
    }

    /** False once capturing failed (old Windows, process gone...); the caller falls back to the peak meter. */
    public boolean isWorking() {
        return !failed && thread.isAlive();
    }

    /** Band levels, 0..1, low to high frequency. Returns a copy. */
    public float[] bands() {
        return analyzer.bands();
    }

    public void stop() {
        running = false;
    }

    private void run() {
        Pointer client = null;
        Pointer capture = null;
        WinNT.HANDLE event = null;
        try {
            WinRt.initThread();
            client = activate();
            Memory format = new Memory(18);
            format.clear();
            format.setShort(0, (short) 1); // WAVE_FORMAT_PCM
            format.setShort(2, (short) CHANNELS);
            format.setInt(4, SAMPLE_RATE);
            format.setInt(8, SAMPLE_RATE * CHANNELS * 2);
            format.setShort(12, (short) (CHANNELS * 2));
            format.setShort(14, (short) 16);
            int flags = AUDCLNT_STREAMFLAGS_LOOPBACK | AUDCLNT_STREAMFLAGS_EVENTCALLBACK
                    | AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
            WinRt.call(client, CLIENT_INITIALIZE, "IAudioClient.Initialize", 0, flags, 2_000_000L, 0L, format, Pointer.NULL);

            event = Kernel32.INSTANCE.CreateEvent(null, false, false, null);
            WinRt.call(client, CLIENT_SET_EVENT_HANDLE, "IAudioClient.SetEventHandle", event.getPointer());
            PointerByReference captureRef = new PointerByReference();
            WinRt.call(client, CLIENT_GET_SERVICE, "IAudioClient.GetService", IID_IAUDIO_CAPTURE_CLIENT, captureRef);
            capture = captureRef.getValue();
            WinRt.call(client, CLIENT_START, "IAudioClient.Start");

            long nextAnalyze = 0;
            while (running) {
                Kernel32.INSTANCE.WaitForSingleObject(event, 50);
                drain(capture);
                long now = System.nanoTime();
                if (now >= nextAnalyze) {
                    nextAnalyze = now + ANALYZE_INTERVAL_NS;
                    analyzer.analyze();
                }
            }
        } catch (Throwable e) {
            failed = true;
            Glassify.LOGGER.warn("Spectrum capture unavailable, using the level meter instead: {}", e.getMessage());
        } finally {
            if (client != null) {
                WinRt.invoke(client, CLIENT_STOP);
            }
            WinRt.release(capture);
            WinRt.release(client);
            if (event != null) {
                Kernel32.INSTANCE.CloseHandle(event);
            }
        }
    }

    /** ActivateAudioInterfaceAsync needs a COM completion handler; we build a minimal one in native memory. */
    private Pointer activate() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        QueryInterfaceFn queryInterface = (self, riid, result) -> {
            GUID iid = new GUID(riid);
            if (iid.equals(IID_IUNKNOWN) || iid.equals(IID_COMPLETION_HANDLER) || iid.equals(IID_IAGILE_OBJECT)) {
                result.setPointer(0, self);
                return 0;
            }
            result.setPointer(0, Pointer.NULL);
            return E_NOINTERFACE;
        };
        // The handler lives in our memory for the whole call, so reference counting is a no-op.
        RefCountFn addRef = self -> 1;
        RefCountFn release = self -> 1;
        ActivateCompletedFn completed = (self, operation) -> {
            done.countDown();
            return 0;
        };
        Memory vtable = new Memory(4L * Native.POINTER_SIZE);
        vtable.setPointer(0, CallbackReference.getFunctionPointer(queryInterface));
        vtable.setPointer(Native.POINTER_SIZE, CallbackReference.getFunctionPointer(addRef));
        vtable.setPointer(2L * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(release));
        vtable.setPointer(3L * Native.POINTER_SIZE, CallbackReference.getFunctionPointer(completed));
        Memory handler = new Memory(Native.POINTER_SIZE);
        handler.setPointer(0, vtable);
        // Windows may still call into the handler after activation; keep it alive as long as this capture.
        handlerParts = new Object[]{queryInterface, addRef, release, completed, vtable, handler};

        // AUDIOCLIENT_ACTIVATION_PARAMS { type; { TargetProcessId; ProcessLoopbackMode } }
        Memory params = new Memory(12);
        params.setInt(0, ACTIVATION_TYPE_PROCESS_LOOPBACK);
        params.setInt(4, pid);
        params.setInt(8, LOOPBACK_MODE_INCLUDE_TREE);
        // PROPVARIANT holding a BLOB: vt at 0, cbSize at 8, pBlobData at 16 (64-bit layout).
        Memory variant = new Memory(24);
        variant.clear();
        variant.setShort(0, (short) VT_BLOB);
        variant.setInt(8, (int) params.size());
        variant.setPointer(16, params);

        PointerByReference operationRef = new PointerByReference();
        WinRt.check(MmDevApi.INSTANCE.ActivateAudioInterfaceAsync(new WString(PROCESS_LOOPBACK_DEVICE), IID_IAUDIO_CLIENT,
                variant, handler, operationRef), "ActivateAudioInterfaceAsync");
        Pointer operation = operationRef.getValue();
        try {
            if (!done.await(3, TimeUnit.SECONDS)) {
                throw new WinRt.WinRtException("Audio activation timed out");
            }
            IntByReference result = new IntByReference();
            PointerByReference activated = new PointerByReference();
            WinRt.call(operation, OPERATION_GET_ACTIVATE_RESULT, "GetActivateResult", result, activated);
            WinRt.check(result.getValue(), "Process loopback activation");
            return activated.getValue();
        } finally {
            WinRt.release(operation);
        }
    }

    private void drain(Pointer capture) {
        IntByReference packet = new IntByReference();
        while (WinRt.invoke(capture, CAPTURE_GET_NEXT_PACKET_SIZE, packet) >= 0 && packet.getValue() > 0) {
            PointerByReference data = new PointerByReference();
            IntByReference frames = new IntByReference();
            IntByReference flags = new IntByReference();
            if (WinRt.invoke(capture, CAPTURE_GET_BUFFER, data, frames, flags, new LongByReference(), new LongByReference()) < 0) {
                return;
            }
            int count = frames.getValue();
            boolean silent = (flags.getValue() & AUDCLNT_BUFFERFLAGS_SILENT) != 0 || data.getValue() == null;
            short[] samples = silent ? null : data.getValue().getShortArray(0, count * CHANNELS);
            for (int i = 0; i < count; i++) {
                float mono = silent ? 0 : (samples[i * 2] + samples[i * 2 + 1]) / 65536f;
                analyzer.push(mono);
            }
            WinRt.invoke(capture, CAPTURE_RELEASE_BUFFER, count);
        }
    }

}
