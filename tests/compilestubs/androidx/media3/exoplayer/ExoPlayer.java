package androidx.media3.exoplayer;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.source.MediaSource;
public interface ExoPlayer extends Player {
  void setAudioAttributes(AudioAttributes audioAttributes, boolean handleAudioFocus);
  void setAudioSessionId(int audioSessionId);
  final class Builder {
    public Builder(android.content.Context context) {}
    public Builder setLoadControl(LoadControl loadControl) { return this; }
    public Builder setMediaSourceFactory(MediaSource.Factory factory) { return this; }
    public ExoPlayer build() { throw new UnsupportedOperationException("compile stub"); }
  }
}
