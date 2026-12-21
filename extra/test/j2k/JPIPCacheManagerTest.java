package org.helioviewer.jhv.source.jpip;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.FileUtils;

public final class JPIPCacheManagerTest {

    public static void main(String[] arguments) throws Exception {
        Path testHome = Files.createTempDirectory("jhv-jpip-cache-test-");
        System.setProperty("user.home", testHome.toString());
        System.setProperty("java.io.tmpdir", testHome.toString());
        Platform.init();
        if (arguments.length == 1 && arguments[0].equals("--windows-path")) {
            Field windows = Platform.class.getDeclaredField("isWindows");
            windows.setAccessible(true);
            windows.setBoolean(null, true); // Exercise Windows path selection without changing the host JVM's OS.
        }
        if (Platform.isWindows())
            check(StandardCharsets.US_ASCII.newEncoder().canEncode(testHome.toString()), "Windows cache test requires an ASCII temporary path");
        check(Directories.CACHE.getFile().toPath().normalize().startsWith(testHome), "cache escaped the isolated test directory");
        Directories.createCacheDirs();

        Path cacheDirectory = Path.of(Directories.CACHE.getPath(), "JPIPStream-9");
        Path legacyDir = Path.of(Directories.CACHE.getPath(), "JPIPStream-8");
        Files.createDirectories(legacyDir);
        Files.writeString(legacyDir.resolve("old.bin"), "legacy");

        CountingHandler logCounter = new CountingHandler();
        Logger rootLogger = Logger.getLogger("");
        Handler[] existingHandlers = rootLogger.getHandlers();
        for (Handler handler : existingHandlers)
            rootLogger.removeHandler(handler);
        rootLogger.addHandler(logCounter);

        FileChannel lockChannel = null;
        FileLock lock = null;
        try {
            // 1. Blocked by a regular file at cacheDirectory.
            Files.writeString(cacheDirectory, "not a directory");
            try {
                JPIPCacheManager.init();
                throw new AssertionError("cache initialization succeeded despite a blocking file");
            } catch (RuntimeException e) {
                Log.error("JPIP cache initialization error", e);
            }
            check(!JPIPCacheManager.isAvailable(), "failed initialization reports an available cache");
            check(JPIPCacheManager.getSize() == 0, "unavailable cache reported non-zero size");
            Files.delete(cacheDirectory);

            // 2. Blocked by an exclusive lock on JPIPStream-9/.lock.
            Files.createDirectories(cacheDirectory);
            lockChannel = FileChannel.open(cacheDirectory.resolve(".lock"),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            lock = lockChannel.tryLock();
            check(lock != null, "test could not acquire cache directory lock");
            try {
                JPIPCacheManager.init();
                throw new AssertionError("cache initialization succeeded despite the directory lock");
            } catch (RuntimeException e) {
                Log.error("JPIP cache initialization error", e);
            }
            check(!JPIPCacheManager.isAvailable(), "locked cache reports available");

            int startupRecords = logCounter.records;
            for (int i = 0; i < 500; i++)
                check(JPIPCacheManager.get("test", 1) == null, "disabled cache returned data");
            JPIPCacheManager.store("test", 0, () -> {
                throw new AssertionError("disabled cache evaluated store supplier");
            });
            JPIPCacheManager.remove("test");
            JPIPCacheManager.clear();
            check(logCounter.records == startupRecords, "disabled cache produced additional log records");
            System.out.println("PASS: failed cache initialization stays disabled without repeated logging");

            lock.release();
            lock = null;
            lockChannel.close();
            lockChannel = null;

            JPIPCacheManager.init();
            JPIPCacheManager.awaitSweep();
            check(JPIPCacheManager.isAvailable(), "initialized cache reports unavailable");
            check(!Files.exists(legacyDir), "legacy cache directory was not removed");

            testBasicOperations();
            testCorruptionAndKeyMismatch();
            testExpiryAndLazyTouch();
            testSweepEvictionAndAutoTrim();
            testInterruptionSafety();
            testLifecycleAndConcurrency();

            check(logCounter.records == startupRecords, "cache use produced unexpected log records: " + (logCounter.records - startupRecords));
        } finally {
            JPIPCacheManager.maxBytes = JPIPCacheManager.DEFAULT_MAX_BYTES;
            rootLogger.removeHandler(logCounter);
            for (Handler handler : existingHandlers)
                rootLogger.addHandler(handler);
            if (lock != null)
                lock.release();
            if (lockChannel != null)
                lockChannel.close();
            JPIPCacheManager.close();
            FileUtils.deleteDir(testHome);
        }
    }

    private static void testBasicOperations() {
        byte[] coarse = {1, 2, 3};
        byte[] fine = new byte[30000];
        for (int i = 0; i < fine.length; i++)
            fine[i] = (byte) (i * 7);

        JPIPCacheManager.store("frame", 2, () -> coarse);
        JPIPCacheManager.Entry stored = JPIPCacheManager.get("frame", 2);
        check(stored != null && Arrays.equals(stored.block(), coarse) && stored.level() == 2, "stored entry");
        JPIPCacheManager.Entry coarserReq = JPIPCacheManager.get("frame", 3);
        check(coarserReq != null && coarserReq.level() == 2, "coarser request served stored level");
        check(JPIPCacheManager.get("frame", 1) == null, "coarse entry served a finer level");
        JPIPCacheManager.store("frame", 3, () -> {
            throw new AssertionError("exported a coarser level than the stored one");
        });
        JPIPCacheManager.store("frame", 0, () -> fine);
        JPIPCacheManager.Entry replaced = JPIPCacheManager.get("frame", 2);
        check(replaced != null && replaced.level() == 0 && Arrays.equals(replaced.block(), fine), "finer entry did not replace the coarser one");

        // Empty block and Unicode/punctuation key.
        String specialKey = "https://server.example/aia:171?t=2026-01-01/☀";
        JPIPCacheManager.store(specialKey, 0, () -> new byte[0]);
        JPIPCacheManager.Entry empty = JPIPCacheManager.get(specialKey, 0);
        check(empty != null && empty.level() == 0 && empty.block().length == 0, "empty block round trip");
        check(JPIPCacheManager.getSize() > fine.length, "cache size did not reflect stored entries");

        JPIPCacheManager.clear();
        check(JPIPCacheManager.isAvailable(), "clearing disables the initialized cache");
        check(JPIPCacheManager.get("frame", 5) == null, "cleared entry");
        check(JPIPCacheManager.getSize() == 0, "cleared cache reported non-zero size");

        JPIPCacheManager.store("frame", 0, () -> fine);
        JPIPCacheManager.remove("frame");
        check(JPIPCacheManager.get("frame", 5) == null, "removed entry");
        System.out.println("PASS: entries by level, replacement by a finer level, empty blocks, clear and removal");
    }

    private static void testCorruptionAndKeyMismatch() throws Exception {
        String key = "corrupt-key";
        Path path = JPIPCacheManager.entryPath(key);
        Files.createDirectories(path.getParent());

        byte[] valid = entryBytes(JPIPCacheManager.MAGIC, 2, key, new byte[]{1, 2, 3, 4});
        byte[] payloadFlip = valid.clone();
        payloadFlip[payloadFlip.length - 1] ^= 0x01; // same-length payload corruption
        byte[] levelFlip = valid.clone();
        levelFlip[7] = 0; // flip stored level 2 -> 0 without updating CRC32C

        byte[][] malformed = {
                new byte[0],
                new byte[]{1, 2, 3}, // truncated header
                entryBytes(0xDEADBEEF, 0, key, new byte[]{1, 2}), // bad magic
                entryBytes(JPIPCacheManager.MAGIC, -1, key, new byte[]{1, 2}), // negative level
                rawHeader(JPIPCacheManager.MAGIC, 0, -1, 0, 0), // negative key length
                rawHeader(JPIPCacheManager.MAGIC, 0, 0, -1, 0), // negative block length
                Arrays.copyOf(valid, valid.length - 1), // truncated payload
                appendByte(valid, (byte) 9), // trailing garbage
                payloadFlip, // CRC32C mismatch on same-length payload
                levelFlip // CRC32C mismatch on flipped level header field
        };
        for (int i = 0; i < malformed.length; i++) {
            Files.write(path, malformed[i]);
            check(JPIPCacheManager.get(key, 5) == null, "accepted malformed file case " + i);
            check(!Files.exists(path), "did not remove malformed file case " + i);
        }

        // Valid entry belonging to a different key stored at this path must not be served.
        Files.write(path, entryBytes(JPIPCacheManager.MAGIC, 0, "other-key", new byte[]{9, 8, 7}));
        check(JPIPCacheManager.get(key, 5) == null, "served entry with mismatched key");
        check(Files.exists(path), "key mismatch deleted foreign entry");
        // Storing under key replaces the foreign entry.
        byte[] expected = {4, 5, 6};
        JPIPCacheManager.store(key, 1, () -> expected);
        JPIPCacheManager.Entry fixed = JPIPCacheManager.get(key, 1);
        check(fixed != null && Arrays.equals(fixed.block(), expected), "store did not overwrite mismatched entry");
        JPIPCacheManager.remove(key);
        System.out.println("PASS: corrupt, truncated, bit-flipped and mismatched-key entries are rejected cleanly");
    }

    private static void testExpiryAndLazyTouch() throws Exception {
        long now = System.currentTimeMillis();
        long expiredTime = now - JPIPCacheManager.TTL_MILLIS - Duration.ofMinutes(5).toMillis();

        JPIPCacheManager.store("exp-get", 0, () -> new byte[]{1, 2});
        Path expGetPath = JPIPCacheManager.entryPath("exp-get");
        Files.setLastModifiedTime(expGetPath, FileTime.fromMillis(expiredTime));
        check(JPIPCacheManager.get("exp-get", 0) == null, "expired entry was returned");
        check(!Files.exists(expGetPath), "expired entry was not deleted on get");

        JPIPCacheManager.store("exp-store", 0, () -> new byte[]{1, 2});
        Path expStorePath = JPIPCacheManager.entryPath("exp-store");
        Files.setLastModifiedTime(expStorePath, FileTime.fromMillis(expiredTime));
        JPIPCacheManager.store("exp-store", 3, () -> new byte[]{9});
        JPIPCacheManager.Entry refreshed = JPIPCacheManager.get("exp-store", 3);
        check(refreshed != null && refreshed.level() == 3 && Arrays.equals(refreshed.block(), new byte[]{9}),
                "coarser store did not replace expired fine entry");

        // Lazy mtime touch when idle for over an hour.
        JPIPCacheManager.store("touch-key", 0, () -> new byte[]{7, 7});
        Path touchPath = JPIPCacheManager.entryPath("touch-key");
        long twoHoursAgo = now - Duration.ofHours(2).toMillis();
        Files.setLastModifiedTime(touchPath, FileTime.fromMillis(twoHoursAgo));
        check(JPIPCacheManager.get("touch-key", 0) != null, "idle entry missed");
        long touched = Files.getLastModifiedTime(touchPath).toMillis();
        check(touched > twoHoursAgo + Duration.ofMinutes(30).toMillis(), "lazy touch did not refresh mtime");

        JPIPCacheManager.clear();
        System.out.println("PASS: 7-day expiry and lazy last-modified refresh");
    }

    private static void testSweepEvictionAndAutoTrim() throws Exception {
        long now = System.currentTimeMillis();
        byte[] payload = new byte[400];
        String[] keys = {"evict-0", "evict-1", "evict-2", "evict-3"};
        for (int i = 0; i < keys.length; i++) {
            int idx = i;
            JPIPCacheManager.store(keys[idx], 0, () -> payload);
            Files.setLastModifiedTime(JPIPCacheManager.entryPath(keys[idx]),
                    FileTime.fromMillis(now - Duration.ofHours(10 - idx).toMillis()));
        }
        JPIPCacheManager.store("sweep-expired", 0, () -> payload);
        Files.setLastModifiedTime(JPIPCacheManager.entryPath("sweep-expired"),
                FileTime.fromMillis(now - JPIPCacheManager.TTL_MILLIS - Duration.ofHours(1).toMillis()));

        Path bucket = JPIPCacheManager.entryPath(keys[0]).getParent();
        Path staleTmp = bucket.resolve(".tmp-0-stale");
        Path liveTmp = bucket.resolve(".tmp-" + ProcessHandle.current().pid() + "-live");
        Files.writeString(staleTmp, "orphan");
        Files.writeString(liveTmp, "in-flight");

        long oneSize = Files.size(JPIPCacheManager.entryPath(keys[0]));
        long cap = oneSize * 2 + 10;
        JPIPCacheManager.sweep(cap, JPIPCacheManager.TTL_MILLIS, now);

        check(!Files.exists(staleTmp), "sweep did not delete orphan temp file");
        check(Files.exists(liveTmp), "sweep deleted active-PID temp file");
        Files.deleteIfExists(liveTmp);
        check(!Files.exists(JPIPCacheManager.entryPath("sweep-expired")), "sweep did not delete expired entry");
        check(JPIPCacheManager.get(keys[0], 0) == null, "oldest entry was not evicted");
        check(JPIPCacheManager.get(keys[1], 0) == null, "second-oldest entry was not evicted");
        check(JPIPCacheManager.get(keys[3], 0) != null, "newest entry was evicted");
        check(JPIPCacheManager.getSize() <= cap, "cache size still exceeds cap after sweep");

        // Automatic background trim triggered by store() exceeding maxBytes.
        // Pre-populate and backdate older entries before lowering maxBytes so timestamps are fixed before sweep starts.
        JPIPCacheManager.clear();
        try {
            for (int i = 0; i < 2; i++) {
                String k = "auto-" + i;
                JPIPCacheManager.store(k, 0, () -> payload);
                Files.setLastModifiedTime(JPIPCacheManager.entryPath(k),
                        FileTime.fromMillis(now - Duration.ofHours(10 - i).toMillis()));
            }
            JPIPCacheManager.maxBytes = oneSize * 2 + 10;
            JPIPCacheManager.store("auto-2", 0, () -> payload);
            JPIPCacheManager.awaitSweep();
            check(JPIPCacheManager.getSize() <= JPIPCacheManager.maxBytes, "automatic trim did not enforce cap");
            check(JPIPCacheManager.get("auto-0", 0) == null, "automatic trim did not evict oldest entry");
            check(JPIPCacheManager.get("auto-2", 0) != null, "automatic trim evicted newest entry");
        } finally {
            JPIPCacheManager.maxBytes = JPIPCacheManager.DEFAULT_MAX_BYTES;
            JPIPCacheManager.clear();
        }
        System.out.println("PASS: sweep and automatic trim clean temps, expire old entries and evict oldest first");
    }

    private static void testInterruptionSafety() throws Exception {
        byte[] fine = {9, 8, 7, 6};
        byte[] coarse = {1, 2};
        JPIPCacheManager.store("int-get", 0, () -> fine);
        Path getPath = JPIPCacheManager.entryPath("int-get");

        // Interrupted get() must return null without treating the file as corrupt.
        Thread.currentThread().interrupt();
        try {
            check(JPIPCacheManager.get("int-get", 0) == null, "interrupted get returned data");
        } finally {
            Thread.interrupted();
        }
        check(Files.exists(getPath), "interrupted get deleted a valid cache entry");
        JPIPCacheManager.Entry intact = JPIPCacheManager.get("int-get", 0);
        check(intact != null && Arrays.equals(intact.block(), fine), "entry damaged after interrupted get");

        // Interrupted store() must not overwrite a finer entry published during export.
        JPIPCacheManager.store("int-store", 2, () -> {
            // Simulate another thread publishing level 0 while this export ran, then reader stop interrupting us.
            JPIPCacheManager.store("int-store", 0, () -> fine);
            Thread.currentThread().interrupt();
            return coarse;
        });
        Thread.interrupted();
        JPIPCacheManager.Entry afterInterrupt = JPIPCacheManager.get("int-store", 2);
        check(afterInterrupt != null && afterInterrupt.level() == 0 && Arrays.equals(afterInterrupt.block(), fine),
                "interrupted coarse store overwrote finer entry");

        JPIPCacheManager.clear();
        System.out.println("PASS: interrupted reads preserve entries and interrupted stores cannot clobber finer entries");
    }

    private static void testLifecycleAndConcurrency() throws Exception {
        byte[] persisted = {11, 22, 33, 44};
        JPIPCacheManager.store("persist-key", 1, () -> persisted);
        JPIPCacheManager.close();
        check(!JPIPCacheManager.isAvailable(), "closed cache reports available");
        JPIPCacheManager.init();
        JPIPCacheManager.awaitSweep();
        JPIPCacheManager.Entry restored = JPIPCacheManager.get("persist-key", 1);
        check(restored != null && restored.level() == 1 && Arrays.equals(restored.block(), persisted),
                "entry did not survive close and reopen");

        // Concurrent readers and writers on shared keys must never observe torn or corrupt payloads.
        byte[] coarseData = new byte[4096];
        Arrays.fill(coarseData, (byte) 0x2A);
        byte[] fineData = new byte[8192];
        Arrays.fill(fineData, (byte) 0x5B);

        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int t = 0; t < 6; t++) {
                int threadId = t;
                futures.add(pool.submit((Callable<Void>) () -> {
                    for (int i = 0; i < 40; i++) {
                        String key = "race-" + (i % 4);
                        if ((threadId & 1) == 0)
                            JPIPCacheManager.store(key, 2, () -> coarseData);
                        else
                            JPIPCacheManager.store(key, 0, () -> fineData);
                        JPIPCacheManager.Entry e = JPIPCacheManager.get(key, 2);
                        if (e != null) {
                            byte[] expected = e.level() == 0 ? fineData : coarseData;
                            check(Arrays.equals(e.block(), expected), "corrupted concurrent read for " + key);
                        }
                    }
                    return null;
                }));
            }
            for (Future<Void> f : futures)
                f.get();

            // Concurrent clear() and close() must never leave the cache reopened after close().
            for (int i = 0; i < 10; i++) {
                CountDownLatch start = new CountDownLatch(1);
                Future<?> fClear = pool.submit(() -> {
                    await(start);
                    JPIPCacheManager.clear();
                });
                Future<?> fClose = pool.submit(() -> {
                    await(start);
                    JPIPCacheManager.close();
                });
                start.countDown();
                fClear.get(5, TimeUnit.SECONDS);
                fClose.get(5, TimeUnit.SECONDS);
                check(!JPIPCacheManager.isAvailable(), "concurrent clear reopened a closed cache");
                JPIPCacheManager.init();
                JPIPCacheManager.awaitSweep();
            }
        } finally {
            pool.shutdownNow();
        }
        JPIPCacheManager.clear();
        System.out.println("PASS: reopen persistence, clear/close coordination and concurrent access");
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static byte[] entryBytes(int magic, int level, String key, byte[] block) {
        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        int crc = JPIPCacheManager.crc32c(level, keyBytes, block);
        ByteBuffer buf = ByteBuffer.allocate(JPIPCacheManager.HEADER_BYTES + keyBytes.length + block.length);
        buf.putInt(magic).putInt(level).putInt(keyBytes.length).putInt(block.length)
                .putInt(crc).put(keyBytes).put(block);
        return buf.array();
    }

    private static byte[] rawHeader(int magic, int level, int keyLen, int blockLen, int crc) {
        ByteBuffer buf = ByteBuffer.allocate(JPIPCacheManager.HEADER_BYTES);
        buf.putInt(magic).putInt(level).putInt(keyLen).putInt(blockLen).putInt(crc);
        return buf.array();
    }

    private static byte[] appendByte(byte[] data, byte extra) {
        byte[] out = Arrays.copyOf(data, data.length + 1);
        out[data.length] = extra;
        return out;
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

    private static final class CountingHandler extends Handler {
        private int records;

        @Override
        public void publish(LogRecord record) {
            records++;
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
    }

    private JPIPCacheManagerTest() {}
}
