package dev.valkdz.glassify.media.windows;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.ptr.FloatByReference;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Per-app volume (the Windows volume mixer) through Core Audio. Plain COM: own methods start at slot 3.
 */
final class AppVolume {
    private static final GUID CLSID_MM_DEVICE_ENUMERATOR = new GUID("{BCDE0395-E52F-467C-8E3D-C4579291692E}");
    private static final GUID IID_IMM_DEVICE_ENUMERATOR = new GUID("{A95664D2-9614-4F35-A746-DE8DB63617E6}");
    private static final GUID IID_IAUDIO_SESSION_MANAGER2 = new GUID("{77AA99A0-1BD6-484F-8BC7-2C654C9A9B6F}");
    private static final GUID IID_IAUDIO_SESSION_CONTROL2 = new GUID("{BFB7FF88-7239-4FC9-8FA2-07C950BE9C6D}");
    private static final GUID IID_ISIMPLE_AUDIO_VOLUME = new GUID("{87CE5498-68D6-44E5-9215-6DA47EF883D8}");
    private static final GUID IID_IAUDIO_METER_INFORMATION = new GUID("{C02216F6-8C67-4B5B-9D00-D008E73E0064}");

    private static final int CLSCTX_ALL = 0x17;
    private static final int E_RENDER = 0;
    private static final int E_MULTIMEDIA = 1;

    private static final int ENUMERATOR_GET_DEFAULT_ENDPOINT = 4;
    private static final int DEVICE_ACTIVATE = 3;
    private static final int MANAGER_GET_SESSION_ENUMERATOR = 5;
    private static final int SESSIONS_GET_COUNT = 3;
    private static final int SESSIONS_GET_SESSION = 4;
    private static final int CONTROL2_GET_PROCESS_ID = 14;
    private static final int VOLUME_SET_MASTER = 3;
    private static final int VOLUME_GET_MASTER = 4;
    private static final int METER_GET_PEAK = 3;
    /** Sessions come and go (new track, device switch); re-find the meters this often. */
    private static final long METER_REFRESH_MS = 2000;

    /** Parts of an app id that say nothing about which program it is. */
    private static final Set<String> GENERIC_ID_PARTS = Set.of("com", "net", "org", "ru", "desktop", "app", "windows", "client");

    private final Map<Integer, String> processPaths = new HashMap<>();
    private List<Pointer> meters = List.of();
    private String meterProcess;
    private long metersFoundAt;
    private int lastPid;

    /** Current output peak of the app, 0..1. Cheap enough to call every frame-ish thanks to the cache. */
    float peak(String processName) {
        long now = System.currentTimeMillis();
        if (!processName.equalsIgnoreCase(meterProcess) || now - metersFoundAt > METER_REFRESH_MS) {
            releaseMeters();
            meters = find(processName, IID_IAUDIO_METER_INFORMATION);
            meterProcess = processName;
            metersFoundAt = now;
        }
        float peak = 0;
        for (Pointer meter : meters) {
            FloatByReference value = new FloatByReference();
            if (WinRt.invoke(meter, METER_GET_PEAK, value) >= 0) {
                peak = Math.max(peak, value.getValue());
            }
        }
        return peak;
    }

    void releaseMeters() {
        meters.forEach(WinRt::release);
        meters = List.of();
        meterProcess = null;
    }

    /** Process id that owns the app's audio session, or 0; the spectrum captures that process tree. */
    int audioPid(String processName) {
        lastPid = 0;
        // find() records the pid of the last matching session.
        find(processName, IID_ISIMPLE_AUDIO_VOLUME).forEach(WinRt::release);
        return lastPid;
    }

    /** @return 0..1, or -1 when the app has no audio session on the default output device. */
    float get(String processName) {
        List<Pointer> volumes = find(processName, IID_ISIMPLE_AUDIO_VOLUME);
        try {
            for (Pointer volume : volumes) {
                FloatByReference level = new FloatByReference();
                if (WinRt.invoke(volume, VOLUME_GET_MASTER, level) >= 0) {
                    return level.getValue();
                }
            }
            return -1;
        } finally {
            volumes.forEach(WinRt::release);
        }
    }

    void set(String processName, float level) {
        float clamped = Math.max(0f, Math.min(1f, level));
        List<Pointer> volumes = find(processName, IID_ISIMPLE_AUDIO_VOLUME);
        try {
            for (Pointer volume : volumes) {
                WinRt.invoke(volume, VOLUME_SET_MASTER, clamped, Pointer.NULL);
            }
        } finally {
            volumes.forEach(WinRt::release);
        }
    }

    /** {@code iid} of every audio session that belongs to a process with this name. */
    private List<Pointer> find(String processName, GUID iid) {
        List<Pointer> result = new ArrayList<>();
        PointerByReference enumeratorRef = new PointerByReference();
        if (Ole32.INSTANCE.CoCreateInstance(CLSID_MM_DEVICE_ENUMERATOR, null, CLSCTX_ALL,
                IID_IMM_DEVICE_ENUMERATOR, enumeratorRef).intValue() < 0) {
            return result;
        }
        Pointer enumerator = enumeratorRef.getValue();
        Pointer device = null;
        Pointer manager = null;
        Pointer sessions = null;
        try {
            PointerByReference deviceRef = new PointerByReference();
            if (WinRt.invoke(enumerator, ENUMERATOR_GET_DEFAULT_ENDPOINT, E_RENDER, E_MULTIMEDIA, deviceRef) < 0) {
                return result;
            }
            device = deviceRef.getValue();
            PointerByReference managerRef = new PointerByReference();
            if (WinRt.invoke(device, DEVICE_ACTIVATE, IID_IAUDIO_SESSION_MANAGER2, CLSCTX_ALL, Pointer.NULL, managerRef) < 0) {
                return result;
            }
            manager = managerRef.getValue();
            PointerByReference sessionsRef = new PointerByReference();
            if (WinRt.invoke(manager, MANAGER_GET_SESSION_ENUMERATOR, sessionsRef) < 0) {
                return result;
            }
            sessions = sessionsRef.getValue();
            IntByReference count = new IntByReference();
            WinRt.invoke(sessions, SESSIONS_GET_COUNT, count);
            for (int i = 0; i < count.getValue(); i++) {
                PointerByReference controlRef = new PointerByReference();
                if (WinRt.invoke(sessions, SESSIONS_GET_SESSION, i, controlRef) < 0 || controlRef.getValue() == null) {
                    continue;
                }
                Pointer control = controlRef.getValue();
                try {
                    int pid = processId(control);
                    if (pid != 0 && matches(processName, processPaths.computeIfAbsent(pid, AppVolume::lookupProcessPath))) {
                        lastPid = pid;
                        Pointer wanted = WinRt.queryInterface(control, iid);
                        if (wanted != null) {
                            result.add(wanted);
                        }
                    }
                } finally {
                    WinRt.release(control);
                }
            }
            return result;
        } finally {
            WinRt.release(sessions);
            WinRt.release(manager);
            WinRt.release(device);
            WinRt.release(enumerator);
        }
    }

    private static int processId(Pointer control) {
        Pointer control2 = WinRt.queryInterface(control, IID_IAUDIO_SESSION_CONTROL2);
        if (control2 == null) {
            return 0;
        }
        try {
            IntByReference pid = new IntByReference();
            return WinRt.invoke(control2, CONTROL2_GET_PROCESS_ID, pid) < 0 ? 0 : pid.getValue();
        } finally {
            WinRt.release(control2);
        }
    }

    /**
     * Whether the process at {@code path} is the player. Most players report their exe ("Spotify.exe" -> "Spotify");
     * apps that set an app id instead (Yandex Music: "ru.yandex.desktop.music", exe "Яндекс Музыка.exe" in a
     * "YandexMusic" folder) match when every meaningful part of the id appears in the exe's path.
     */
    static boolean matches(String processName, String path) {
        if (path.isEmpty()) {
            return false;
        }
        String file = Path.of(path).getFileName().toString();
        if (file.toLowerCase(Locale.ROOT).endsWith(".exe")) {
            file = file.substring(0, file.length() - 4);
        }
        if (processName.equalsIgnoreCase(file)) {
            return true;
        }
        if (!processName.contains(".")) {
            return false;
        }
        String haystack = path.toLowerCase(Locale.ROOT);
        List<String> parts = Arrays.stream(processName.toLowerCase(Locale.ROOT).split("[._\\-]"))
                .filter(part -> part.length() >= 3 && !GENERIC_ID_PARTS.contains(part))
                .toList();
        return !parts.isEmpty() && parts.stream().allMatch(haystack::contains);
    }

    private static String lookupProcessPath(int pid) {
        Optional<String> command = ProcessHandle.of(pid).flatMap(handle -> handle.info().command());
        return command.orElse("");
    }
}
