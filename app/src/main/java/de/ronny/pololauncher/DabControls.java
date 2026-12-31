package de.ronny.pololauncher;

/** Button state of the radio tile (previous / play-pause / next). */
public final class DabControls {
    public static final int PREVIOUS = 0;
    public static final int TOGGLE = 1;
    public static final int NEXT = 2;

    public static final class Status {
        public final boolean playing;
        public final boolean previous;
        public final boolean toggle;
        public final boolean next;

        private Status(boolean playing, boolean previous, boolean toggle, boolean next) {
            this.playing = playing;
            this.previous = previous;
            this.toggle = toggle;
            this.next = next;
        }
    }

    /** Skip = next/previous favourite. */
    public static Status webStatus(boolean playing, boolean hasFavorites) {
        return new Status(playing, hasFavorites, true, hasFavorites);
    }

    private DabControls() {}
}
