package androidx.media3.exoplayer;
public class DefaultLoadControl implements LoadControl {
  public static final class Builder {
    public Builder setBufferDurationsMs(int minBufferMs, int maxBufferMs, int bufferForPlaybackMs, int bufferForPlaybackAfterRebufferMs) { return this; }
    public DefaultLoadControl build() { return new DefaultLoadControl(); }
  }
}
