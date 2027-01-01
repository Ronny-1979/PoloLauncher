package androidx.media3.common;
public interface Player {
  int STATE_IDLE = 1; int STATE_BUFFERING = 2; int STATE_READY = 3; int STATE_ENDED = 4;
  interface Listener {
    default void onPlaybackStateChanged(int playbackState) {}
    default void onPlayerError(PlaybackException error) {}
    default void onMetadata(Metadata metadata) {}
  }
  void addListener(Listener listener);
  void setMediaItem(MediaItem item);
  void setPlayWhenReady(boolean playWhenReady);
  void prepare();
  void play();
  void pause();
  void setVolume(float volume);
  void release();
}
