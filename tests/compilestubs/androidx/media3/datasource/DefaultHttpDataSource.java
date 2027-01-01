package androidx.media3.datasource;
public class DefaultHttpDataSource {
  public static final class Factory implements DataSource.Factory {
    public Factory setUserAgent(String userAgent) { return this; }
    public Factory setAllowCrossProtocolRedirects(boolean allow) { return this; }
    public Factory setConnectTimeoutMs(int ms) { return this; }
    public Factory setReadTimeoutMs(int ms) { return this; }
  }
}
