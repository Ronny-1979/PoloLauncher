package de.ronny.pololauncher;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class AtomicFilesTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }
    static void write(File f, String s) throws Exception { Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8)); }
    static String read(File f) throws Exception { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("atomic").toFile();
        File sub = new File(dir, "sub");
        check(sub.mkdir(), "sub dir");
        try {
            // normal replacement
            File target = new File(dir, "map.mbtiles"), part = new File(dir, "map.mbtiles.part");
            write(target, "old"); write(part, "new");
            AtomicFiles.replace(part, target);
            check("new".equals(read(target)) && !part.exists() && !new File(dir, "map.mbtiles.bak").exists(), "replace swaps and removes the backup");

            // power cut between step 1 and 2: only the backup is left -> old file comes back
            File lost = new File(dir, "lost.mbtiles");
            write(new File(dir, "lost.mbtiles.bak"), "old");
            check(AtomicFiles.recover(dir, false) == 1 && "old".equals(read(lost)) && !new File(dir, "lost.mbtiles.bak").exists(), "recover restores the backup when the file is missing");

            // power cut between step 2 and 3: file and backup exist -> the file is the new one, backup goes
            File both = new File(dir, "both.mbtiles");
            write(both, "new"); write(new File(dir, "both.mbtiles.bak"), "old");
            check(AtomicFiles.recover(dir, false) == 1 && "new".equals(read(both)) && !new File(dir, "both.mbtiles.bak").exists(), "recover deletes a leftover backup next to its file");

            // folders below are only searched when asked
            write(new File(sub, "deep.pbf.bak"), "old");
            check(AtomicFiles.recover(dir, false) == 0 && !new File(sub, "deep.pbf").exists(), "not recursive by default");
            check(AtomicFiles.recover(dir, true) == 1 && "old".equals(read(new File(sub, "deep.pbf"))), "recursive finds nested backups");

            // names that are not backups are left alone
            write(new File(dir, ".bak"), "x"); write(new File(dir, "other.txt"), "y");
            check(AtomicFiles.recover(dir, true) == 0 && new File(dir, ".bak").exists() && new File(dir, "other.txt").exists(), "unrelated files untouched");
            check(AtomicFiles.recover(null, true) == 0 && AtomicFiles.recover(new File(dir, "missing"), true) == 0, "missing folder is fine");
        } finally {
            for (File f : new File[] {sub, dir}) {
                File[] list = f.listFiles();
                if (list != null) for (File x : list) if (x.isFile()) x.delete();
                f.delete();
            }
        }
        System.out.println(fails == 0 ? "AtomicFilesTest OK" : "AtomicFilesTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
