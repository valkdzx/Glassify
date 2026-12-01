package dev.valkdz.glassify.media.linux;

import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.interfaces.DBusInterface;

@DBusInterfaceName("org.mpris.MediaPlayer2.Player")
public interface MprisPlayer extends DBusInterface {
    void PlayPause();

    void Play();

    void Pause();

    void Next();

    void Previous();

    void Seek(long offset);

    void SetPosition(DBusPath trackId, long position);
}
