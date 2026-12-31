package de.ronny.pololauncher;

import java.io.File;

/** Replaces a file in place and repairs what a power cut in the middle of the replacement leaves behind. */
final class AtomicFiles {
    static final String BACKUP = ".bak";

    private AtomicFiles() {}

    /** Moves {@code part} to {@code target}; the old target is kept as a backup until the new one is in place. */
    static void replace(File part, File target) throws Exception {
        File backup = new File(target.getAbsolutePath() + BACKUP);
        if (backup.exists()) backup.delete();
        if (target.exists() && !target.renameTo(backup))
            throw new IllegalStateException("Alte Datei nicht sicherbar");
        boolean activated = part.renameTo(target);
        if (!activated) {
            if (backup.exists()) backup.renameTo(target);
            throw new IllegalStateException("Neue Datei nicht aktivierbar");
        }
        if (backup.exists()) backup.delete();
    }

    /**
     * Cleans up after an interrupted {@link #replace}: a backup without its file is the old file and goes back;
     * a backup next to its file is leftover and is deleted. Looks at {@code dir} and (if asked) the folders below.
     * Returns how many backups were handled.
     */
    static int recover(File dir, boolean recursive) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return 0;
        int handled = 0;
        for (File f : files) {
            if (f.isDirectory()) {
                if (recursive) handled += recover(f, true);
                continue;
            }
            String name = f.getName();
            if (!name.endsWith(BACKUP) || name.length() == BACKUP.length()) continue;
            File target = new File(f.getParentFile(), name.substring(0, name.length() - BACKUP.length()));
            if (!target.exists()) {
                if (f.renameTo(target)) handled++;
            } else if (f.delete()) {
                handled++;
            }
        }
        return handled;
    }
}
