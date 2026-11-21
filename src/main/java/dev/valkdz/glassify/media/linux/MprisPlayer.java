package dev.valkdz.glassify.media.linux;

import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;

/** The MPRIS player methods Glassify calls (https://specifications.freedesktop.org/mpris-spec/latest/). */
@DBusInterfaceName("org.mpris.MediaPlayer2.Player")
public interface MprisPlayer extends DBusInterface {
    void PlayPause();

    void Play();

    void Pause();

    void Next();

    void Previous();

    /** Relative seek in microseconds. */
    void Seek(long offset);

    /** Absolute position in microseconds; ignored by the player unless {@code trackId} is the current track. */
    void SetPosition(DBusPath trackId, long position);
}
