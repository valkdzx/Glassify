package dev.valkdz.glassify.media;

import java.util.List;

/** The bridge on systems without a media bridge (not Windows, Linux or macOS): does nothing, never starts. */
final class UnsupportedBridge implements MediaBridge {
    @Override
    public void setSourceApp(String sourceApp) {
    }

    @Override
    public List<String> apps() {
        return List.of();
    }

    @Override
    public boolean isRunning() {
        return false;
    }

    @Override
    public void start() {
    }

    @Override
    public void stop() {
    }

    @Override
    public void setWatching(boolean watching) {
    }

    @Override
    public void togglePlayPause() {
    }

    @Override
    public void next() {
    }

    @Override
    public void previous() {
    }

    @Override
    public void setShuffle(boolean shuffle) {
    }

    @Override
    public void setRepeat(MediaState.RepeatMode mode) {
    }

    @Override
    public void seek(long positionMs) {
    }

    @Override
    public void setVolume(int percent) {
    }
}
