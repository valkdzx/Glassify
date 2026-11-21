package dev.valkdz.glassify.media.windows;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.ptr.ByteByReference;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import dev.valkdz.glassify.media.MediaState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Windows System Media Transport Controls (the media flyout) via raw WinRT calls.
 * Slot numbers follow the method order in Windows.Media.winmd / Windows.Storage.winmd.
 * Not thread-safe: use one instance from a single thread that called {@link WinRt#initThread()}.
 */
public final class SmtcClient implements AutoCloseable {
    private static final String MANAGER_CLASS = "Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager";
    private static final String DATA_READER_CLASS = "Windows.Storage.Streams.DataReader";
    private static final GUID IID_MANAGER_STATICS = new GUID("{2050C4EE-11A0-57DE-AED7-C97C70338245}");
    private static final GUID IID_DATA_READER_FACTORY = new GUID("{D7527847-57DA-4E15-914C-06806699A098}");
    private static final GUID IID_RANDOM_ACCESS_STREAM = new GUID("{905A0FE1-BC53-11DF-8C49-001E4FC686DA}");
    private static final GUID IID_INPUT_STREAM = new GUID("{905A0FE2-BC53-11DF-8C49-001E4FC686DA}");

    private static final long TIMEOUT_MS = 3000;
    private static final int MAX_THUMBNAIL_BYTES = 16 * 1024 * 1024;
    private static final long TICKS_PER_MS = 10_000;
    /** DateTime.UniversalTime counts 100ns ticks from 1601-01-01. */
    private static final long UNIX_EPOCH_TICKS = 116_444_736_000_000_000L;

    private static final int S = WinRt.FIRST_METHOD;

    // IGlobalSystemMediaTransportControlsSessionManagerStatics
    private static final int STATICS_REQUEST_ASYNC = S;
    // IGlobalSystemMediaTransportControlsSessionManager
    private static final int MANAGER_GET_CURRENT_SESSION = S;
    private static final int MANAGER_GET_SESSIONS = S + 1;
    // IVectorView<T>
    private static final int VECTOR_GET_AT = S;
    private static final int VECTOR_GET_SIZE = S + 1;
    // IGlobalSystemMediaTransportControlsSession
    private static final int SESSION_GET_APP_ID = S;
    private static final int SESSION_GET_MEDIA_PROPERTIES = S + 1;
    private static final int SESSION_GET_TIMELINE = S + 2;
    private static final int SESSION_GET_PLAYBACK_INFO = S + 3;
    private static final int SESSION_TRY_PLAY = S + 4;
    private static final int SESSION_TRY_PAUSE = S + 5;
    private static final int SESSION_SKIP_NEXT = S + 10;
    private static final int SESSION_SKIP_PREVIOUS = S + 11;
    private static final int SESSION_TOGGLE_PLAY_PAUSE = S + 14;
    private static final int SESSION_CHANGE_REPEAT = S + 15;
    private static final int SESSION_CHANGE_SHUFFLE = S + 17;
    private static final int SESSION_CHANGE_POSITION = S + 18;
    // IGlobalSystemMediaTransportControlsSessionMediaProperties
    private static final int PROPS_TITLE = S;
    private static final int PROPS_ARTIST = S + 3;
    private static final int PROPS_ALBUM_TITLE = S + 4;
    private static final int PROPS_THUMBNAIL = S + 9;
    // IGlobalSystemMediaTransportControlsSessionPlaybackInfo
    private static final int INFO_CONTROLS = S;
    private static final int INFO_STATUS = S + 1;
    private static final int INFO_REPEAT_MODE = S + 3;
    private static final int INFO_SHUFFLE = S + 5;
    // IGlobalSystemMediaTransportControlsSessionPlaybackControls
    private static final int CONTROLS_PLAY = S;
    private static final int CONTROLS_PAUSE = S + 1;
    private static final int CONTROLS_NEXT = S + 6;
    private static final int CONTROLS_PREVIOUS = S + 7;
    private static final int CONTROLS_PLAY_PAUSE_TOGGLE = S + 10;
    private static final int CONTROLS_SHUFFLE = S + 11;
    private static final int CONTROLS_REPEAT = S + 12;
    private static final int CONTROLS_POSITION = S + 14;
    // IGlobalSystemMediaTransportControlsSessionTimelineProperties
    private static final int TIMELINE_START = S;
    private static final int TIMELINE_END = S + 1;
    private static final int TIMELINE_POSITION = S + 4;
    private static final int TIMELINE_LAST_UPDATED = S + 5;
    // IReference<T>
    private static final int REFERENCE_GET_VALUE = S;
    // Streams
    private static final int STREAM_REFERENCE_OPEN_READ = S;
    private static final int RANDOM_ACCESS_STREAM_GET_SIZE = S;
    private static final int READER_FACTORY_CREATE = S;
    private static final int READER_READ_BYTES = S + 8;
    private static final int READER_LOAD = S + 23;

    private static final int STATUS_PLAYING = 4;

    /** A media session plus what was read from it during one poll. */
    public record Snapshot(String appId, String processName, MediaState state, Pointer thumbnailReference) {
    }

    private final String source;
    private final AppVolume volume = new AppVolume();
    private Pointer manager;
    private Pointer readerFactory;

    /** @param source part of the app id to follow (case-insensitive), or empty/"*" for the current session. */
    public SmtcClient(String source) {
        this.source = source == null || source.equals("*") ? "" : source.toLowerCase(Locale.ROOT);
        Pointer statics = WinRt.activationFactory(MANAGER_CLASS, IID_MANAGER_STATICS);
        try {
            manager = WinRt.awaitPointer(statics, STATICS_REQUEST_ASYNC, TIMEOUT_MS, "RequestAsync");
        } finally {
            WinRt.release(statics);
        }
        if (manager == null) {
            throw new WinRt.WinRtException("Windows returned no media session manager");
        }
        readerFactory = WinRt.activationFactory(DATA_READER_CLASS, IID_DATA_READER_FACTORY);
    }

    /** @return the followed session (caller releases it), or null when that app has none. */
    public Pointer findSession() {
        if (source.isEmpty()) {
            return WinRt.getPointer(manager, MANAGER_GET_CURRENT_SESSION, "GetCurrentSession");
        }
        Pointer sessions = WinRt.getPointer(manager, MANAGER_GET_SESSIONS, "GetSessions");
        if (sessions == null) {
            return null;
        }
        try {
            int count = WinRt.getInt(sessions, VECTOR_GET_SIZE, "Sessions.Size");
            for (int i = 0; i < count; i++) {
                PointerByReference sessionRef = new PointerByReference();
                WinRt.call(sessions, VECTOR_GET_AT, "Sessions.GetAt", i, sessionRef);
                Pointer session = sessionRef.getValue();
                if (session == null) {
                    continue;
                }
                String appId = WinRt.getString(session, SESSION_GET_APP_ID, "SourceAppUserModelId");
                if (appId != null && appId.toLowerCase(Locale.ROOT).contains(source)) {
                    return session;
                }
                WinRt.release(session);
            }
            return null;
        } finally {
            WinRt.release(sessions);
        }
    }

    /** App ids of every app that has a media session right now (browsers, players, ...). */
    public List<String> appIds() {
        List<String> ids = new ArrayList<>();
        Pointer sessions = WinRt.getPointer(manager, MANAGER_GET_SESSIONS, "GetSessions");
        if (sessions == null) {
            return ids;
        }
        try {
            int count = WinRt.getInt(sessions, VECTOR_GET_SIZE, "Sessions.Size");
            for (int i = 0; i < count; i++) {
                PointerByReference sessionRef = new PointerByReference();
                WinRt.call(sessions, VECTOR_GET_AT, "Sessions.GetAt", i, sessionRef);
                Pointer session = sessionRef.getValue();
                if (session == null) {
                    continue;
                }
                try {
                    String appId = WinRt.getString(session, SESSION_GET_APP_ID, "SourceAppUserModelId");
                    if (appId != null && !appId.isEmpty() && !ids.contains(appId)) {
                        ids.add(appId);
                    }
                } finally {
                    WinRt.release(session);
                }
            }
            return ids;
        } finally {
            WinRt.release(sessions);
        }
    }

    public String appId(Pointer session) {
        return WinRt.getString(session, SESSION_GET_APP_ID, "SourceAppUserModelId");
    }

    /** Reads everything the GUI shows. The returned thumbnail reference must be released by the caller. */
    public Snapshot read(Pointer session) {
        String appId = appId(session);
        String processName = processName(appId);

        String title;
        String artist;
        String album;
        Pointer thumbnail;
        Pointer properties = WinRt.awaitPointer(session, SESSION_GET_MEDIA_PROPERTIES, TIMEOUT_MS, "TryGetMediaPropertiesAsync");
        try {
            title = WinRt.getString(properties, PROPS_TITLE, "Title");
            artist = WinRt.getString(properties, PROPS_ARTIST, "Artist");
            album = WinRt.getString(properties, PROPS_ALBUM_TITLE, "AlbumTitle");
            thumbnail = WinRt.getPointer(properties, PROPS_THUMBNAIL, "Thumbnail");
        } finally {
            WinRt.release(properties);
        }

        boolean playing;
        Boolean shuffle;
        MediaState.RepeatMode repeat;
        boolean canToggle;
        boolean canNext;
        boolean canPrevious;
        boolean canShuffle;
        boolean canRepeat;
        boolean canSeek;
        Pointer info = WinRt.getPointer(session, SESSION_GET_PLAYBACK_INFO, "GetPlaybackInfo");
        try {
            playing = WinRt.getInt(info, INFO_STATUS, "PlaybackStatus") == STATUS_PLAYING;
            Integer repeatId = referenceInt(WinRt.getPointer(info, INFO_REPEAT_MODE, "AutoRepeatMode"));
            repeat = repeatId == null ? MediaState.RepeatMode.UNKNOWN : MediaState.RepeatMode.of(repeatId);
            shuffle = referenceBoolean(WinRt.getPointer(info, INFO_SHUFFLE, "IsShuffleActive"));
            Pointer controls = WinRt.getPointer(info, INFO_CONTROLS, "Controls");
            try {
                canToggle = WinRt.getBoolean(controls, CONTROLS_PLAY_PAUSE_TOGGLE, "IsPlayPauseToggleEnabled");
                canNext = WinRt.getBoolean(controls, CONTROLS_NEXT, "IsNextEnabled");
                canPrevious = WinRt.getBoolean(controls, CONTROLS_PREVIOUS, "IsPreviousEnabled");
                canShuffle = WinRt.getBoolean(controls, CONTROLS_SHUFFLE, "IsShuffleEnabled");
                canRepeat = WinRt.getBoolean(controls, CONTROLS_REPEAT, "IsRepeatEnabled");
                canSeek = WinRt.getBoolean(controls, CONTROLS_POSITION, "IsPlaybackPositionEnabled");
            } finally {
                WinRt.release(controls);
            }
        } finally {
            WinRt.release(info);
        }

        long start;
        long end;
        long position;
        long updatedAt;
        Pointer timeline = WinRt.getPointer(session, SESSION_GET_TIMELINE, "GetTimelineProperties");
        try {
            start = WinRt.getLong(timeline, TIMELINE_START, "StartTime") / TICKS_PER_MS;
            end = WinRt.getLong(timeline, TIMELINE_END, "EndTime") / TICKS_PER_MS;
            position = WinRt.getLong(timeline, TIMELINE_POSITION, "Position") / TICKS_PER_MS;
            long updatedTicks = WinRt.getLong(timeline, TIMELINE_LAST_UPDATED, "LastUpdatedTime");
            // Some apps (Telegram) never set it: 0 would be the year 1601 and the position would run for centuries.
            updatedAt = updatedTicks <= UNIX_EPOCH_TICKS ? System.currentTimeMillis() : (updatedTicks - UNIX_EPOCH_TICKS) / TICKS_PER_MS;
        } finally {
            WinRt.release(timeline);
        }

        float level = processName == null ? -1 : volume.get(processName);
        MediaState state = new MediaState(
                title + "|" + artist + "|" + album,
                title, artist, album,
                playing, shuffle, repeat,
                Math.max(0, end - start),
                Math.max(0, position - start),
                updatedAt,
                canToggle, canNext, canPrevious, canShuffle, canRepeat, canSeek,
                level < 0 ? -1 : Math.round(level * 100));
        return new Snapshot(appId, processName, state, thumbnail);
    }

    /** Reads the cover image bytes (PNG or JPEG) behind an IRandomAccessStreamReference. */
    public byte[] readThumbnail(Pointer reference) {
        Pointer stream = WinRt.awaitPointer(reference, STREAM_REFERENCE_OPEN_READ, TIMEOUT_MS, "OpenReadAsync");
        if (stream == null) {
            return null;
        }
        Pointer randomAccess = null;
        Pointer input = null;
        Pointer reader = null;
        try {
            randomAccess = WinRt.queryInterface(stream, IID_RANDOM_ACCESS_STREAM);
            input = WinRt.queryInterface(stream, IID_INPUT_STREAM);
            if (randomAccess == null || input == null) {
                return null;
            }
            long size = WinRt.getLong(randomAccess, RANDOM_ACCESS_STREAM_GET_SIZE, "Stream.Size");
            if (size <= 0 || size > MAX_THUMBNAIL_BYTES) {
                return null;
            }
            PointerByReference readerRef = new PointerByReference();
            WinRt.call(readerFactory, READER_FACTORY_CREATE, "CreateDataReader", input, readerRef);
            reader = readerRef.getValue();
            int loaded = WinRt.awaitInt(reader, READER_LOAD, TIMEOUT_MS, "DataReader.LoadAsync", (int) size);
            if (loaded <= 0) {
                return null;
            }
            Memory buffer = new Memory(loaded);
            WinRt.call(reader, READER_READ_BYTES, "DataReader.ReadBytes", loaded, buffer);
            return buffer.getByteArray(0, loaded);
        } finally {
            WinRt.release(reader);
            WinRt.release(input);
            WinRt.release(randomAccess);
            WinRt.release(stream);
        }
    }

    public boolean togglePlayPause(Pointer session) {
        return WinRt.awaitBoolean(session, SESSION_TOGGLE_PLAY_PAUSE, TIMEOUT_MS, "TryTogglePlayPauseAsync");
    }

    public boolean setPlaying(Pointer session, boolean playing) {
        Pointer info = WinRt.getPointer(session, SESSION_GET_PLAYBACK_INFO, "GetPlaybackInfo");
        boolean explicitSupported;
        try {
            Pointer controls = WinRt.getPointer(info, INFO_CONTROLS, "Controls");
            try {
                explicitSupported = WinRt.getBoolean(controls, playing ? CONTROLS_PLAY : CONTROLS_PAUSE,
                        playing ? "IsPlayEnabled" : "IsPauseEnabled");
            } finally {
                WinRt.release(controls);
            }
        } finally {
            WinRt.release(info);
        }

        if (explicitSupported) {
            int method = playing ? SESSION_TRY_PLAY : SESSION_TRY_PAUSE;
            String name = playing ? "TryPlayAsync" : "TryPauseAsync";
            try {
                if (WinRt.awaitBoolean(session, method, TIMEOUT_MS, name)) {
                    return true;
                }
            } catch (RuntimeException ignored) {
                // Fall through to the generic toggle supported by a wider range of media sessions.
            }
        }

        // Browser media sessions often expose only TryTogglePlayPauseAsync, not separate Play/Pause.
        if (isPlaying(session) == playing) {
            return true;
        }
        return togglePlayPause(session);
    }

    private boolean isPlaying(Pointer session) {
        Pointer info = WinRt.getPointer(session, SESSION_GET_PLAYBACK_INFO, "GetPlaybackInfo");
        try {
            return WinRt.getInt(info, INFO_STATUS, "PlaybackStatus") == STATUS_PLAYING;
        } finally {
            WinRt.release(info);
        }
    }

    public boolean next(Pointer session) {
        return WinRt.awaitBoolean(session, SESSION_SKIP_NEXT, TIMEOUT_MS, "TrySkipNextAsync");
    }

    public boolean previous(Pointer session) {
        return WinRt.awaitBoolean(session, SESSION_SKIP_PREVIOUS, TIMEOUT_MS, "TrySkipPreviousAsync");
    }

    public boolean setShuffle(Pointer session, boolean shuffle) {
        return WinRt.awaitBoolean(session, SESSION_CHANGE_SHUFFLE, TIMEOUT_MS, "TryChangeShuffleActiveAsync",
                (byte) (shuffle ? 1 : 0));
    }

    public boolean setRepeat(Pointer session, MediaState.RepeatMode mode) {
        return WinRt.awaitBoolean(session, SESSION_CHANGE_REPEAT, TIMEOUT_MS, "TryChangeAutoRepeatModeAsync", mode.id);
    }

    public boolean seek(Pointer session, long positionMs) {
        return WinRt.awaitBoolean(session, SESSION_CHANGE_POSITION, TIMEOUT_MS, "TryChangePlaybackPositionAsync",
                Math.max(0, positionMs) * TICKS_PER_MS);
    }

    public int audioPid(String processName) {
        return volume.audioPid(processName);
    }

    public float peak(String processName) {
        return volume.peak(processName);
    }

    public void setVolume(String processName, int percent) {
        volume.set(processName, percent / 100f);
    }

    /** "Spotify.exe" (desktop) and "SpotifyAB.SpotifyMusic_...!Spotify" (Store) both map to the Spotify process. */
    public static String processName(String appId) {
        if (appId == null) {
            return null;
        }
        String id = appId;
        int bang = id.lastIndexOf('!');
        if (bang >= 0) {
            id = id.substring(bang + 1);
        }
        if (id.toLowerCase(Locale.ROOT).endsWith(".exe")) {
            id = id.substring(0, id.length() - 4);
        }
        return id;
    }

    @Override
    public void close() {
        volume.releaseMeters();
        WinRt.release(readerFactory);
        WinRt.release(manager);
        readerFactory = null;
        manager = null;
    }

    private static Integer referenceInt(Pointer reference) {
        if (reference == null) {
            return null;
        }
        try {
            IntByReference value = new IntByReference();
            return WinRt.invoke(reference, REFERENCE_GET_VALUE, value) < 0 ? null : value.getValue();
        } finally {
            WinRt.release(reference);
        }
    }

    private static Boolean referenceBoolean(Pointer reference) {
        if (reference == null) {
            return null;
        }
        try {
            ByteByReference value = new ByteByReference();
            return WinRt.invoke(reference, REFERENCE_GET_VALUE, value) < 0 ? null : value.getValue() != 0;
        } finally {
            WinRt.release(reference);
        }
    }
}
