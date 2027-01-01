package de.ronny.pololauncher;

/** A web radio player that reports what happens on the main thread (implemented by the optional Media3 player). */
interface StreamPlayer {
    interface Events {
        /** Audio is really playing (first time ready). */
        void onPlaying();
        void onBuffering(boolean buffering);
        void onError(String reason);
        void onEnded();
        /** A new title from the stream's own metadata (same connection as the audio). */
        void onTitle(String title);
    }

    void pause();
    void resume();
    void setVolume(float volume);
    /** The audio session of this player (for the loudness levelling) or 0 if unknown. */
    int audioSessionId();
    void release();
}
