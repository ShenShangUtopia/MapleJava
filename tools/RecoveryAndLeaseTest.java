import com.maplecraft.CorruptConfigRecovery;
import com.maplecraft.ImportLease;
import java.nio.file.*;
import java.util.*;

public class RecoveryAndLeaseTest {
    static int checks;
    static void ok(boolean v, String message) { if (!v) throw new AssertionError(message); checks++; }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("maple-recovery-");
        try {
            Path config = root.resolve("config.json");
            byte[] damaged = "{\"accounts\":[".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Files.write(config, damaged);
            Path backup = CorruptConfigRecovery.preserve(config);
            ok(Arrays.equals(damaged, Files.readAllBytes(config)), "raw original remains unchanged");
            ok(Arrays.equals(damaged, Files.readAllBytes(backup)), "backup is byte-exact");
            ok(backup.equals(CorruptConfigRecovery.preserve(config)), "repeat recovery reuses the same complete backup");
            CorruptConfigRecovery.Damaged failure = new CorruptConfigRecovery.Damaged(config, backup);
            byte[] changedBytes = damaged.clone();
            changedBytes[0] = '[';
            Files.write(config, changedBytes);
            Path changed = CorruptConfigRecovery.preserve(config);
            ok(!backup.equals(changed) && Arrays.equals(changedBytes, Files.readAllBytes(changed)),
                    "different damaged bytes of the same length receive a separate backup");
            try { CorruptConfigRecovery.reset(failure); throw new AssertionError("changed config reset"); }
            catch (java.io.IOException expected) { checks++; }
            Files.write(config, damaged);
            CorruptConfigRecovery.reset(failure);
            ok(!Files.exists(config) && Arrays.equals(damaged, Files.readAllBytes(backup)), "explicit reset preserves backup");
            Path cache = Files.createDirectory(root.resolve("cache"));
            Path pack = Files.write(cache.resolve("maple-import-test.zip"), new byte[]{1,2,3});
            ok(pack.toFile().getCanonicalFile().equals(ImportLease.requireManagedFile(cache.toFile(), pack.toFile())),
                    "managed cache file can be restored");
            ImportLease oldPage = new ImportLease(cache.toFile(), pack.toFile());
            oldPage.acquire();
            ImportLease restoredPage = new ImportLease(cache.toFile(), pack.toFile());
            restoredPage.acquire();
            restoredPage.release();
            restoredPage.discard();
            ok(Files.exists(pack), "cancel restored page waits for old parser");
            oldPage.release();
            ok(!Files.exists(pack), "last parser exit cleans cancelled managed copy");
            Path installing = Files.write(cache.resolve("maple-import-install.mrpack"), new byte[]{1});
            ImportLease install = new ImportLease(cache.toFile(), installing.toFile());
            install.acquire(); install.discard();
            ok(Files.exists(installing), "dismissal does not delete running install input");
            install.release();
            ok(!Files.exists(installing), "install completion cleans input");
            for (Path original : Arrays.asList(root.resolve("maple-import-original.zip"), cache.resolve("user-original.zip"))) {
                Files.write(original, new byte[]{5});
                try {
                    ImportLease.requireManagedFile(cache.toFile(), original.toFile());
                    throw new AssertionError("unmanaged original accepted for restore");
                } catch (java.io.IOException expected) { checks++; }
                ImportLease unowned = new ImportLease(cache.toFile(), original.toFile());
                unowned.acquire(); unowned.discard(); unowned.release();
                ok(Files.exists(original), "external or non-generated original preserved");
            }
            Path retained = Files.write(cache.resolve("maple-import-retained.zip"), new byte[]{9});
            ImportLease beforeRecreate = new ImportLease(cache.toFile(), retained.toFile());
            beforeRecreate.acquire(); beforeRecreate.release();
            ok(Files.exists(retained), "pending wizard remains recoverable");
            ImportLease afterRecreate = new ImportLease(cache.toFile(), retained.toFile());
            afterRecreate.acquire(); afterRecreate.release(); afterRecreate.discard();
            ok(!Files.exists(retained), "recreated wizard can cancel without leak");
            System.out.println("PASS " + checks + " config backup/import ownership checks; no Android lifecycle claim.");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
                for (Path p : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(p);
            }
        }
    }
}
