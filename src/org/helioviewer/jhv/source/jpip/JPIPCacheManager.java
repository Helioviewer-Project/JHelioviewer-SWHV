package org.helioviewer.jhv.source.jpip;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedByInterruptException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.CRC32C;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.FileUtils;

public class JPIPCacheManager {

    // A frame's data as exported by the client, and the level it was complete at.
    public record Entry(int level, byte[] block) {}

    static final int MAGIC = 0x4A504950; // "JPIP"
    static final int HEADER_BYTES = Integer.BYTES * 5; // magic, level, keyLen, blockLen, crc32c
    static final long DEFAULT_MAX_BYTES = 8L << 30; // 8 GiB
    static final long TTL_MILLIS = Duration.ofDays(7).toMillis();

    private static final int MAX_ENTRY_BYTES = 128 << 20; // 128 MiB sanity cap per frame
    private static final long TOUCH_INTERVAL_MILLIS = Duration.ofHours(1).toMillis();
    private static final long TRIM_BACKOFF_BYTES = 64L << 20;

    private static final HexFormat HEX = HexFormat.of();
    private static final String LOCK_FILE = ".lock";
    private static final String TMP_MARKER = ".tmp-";
    private static final String TMP_PREFIX = TMP_MARKER + ProcessHandle.current().pid() + '-';

    private static final Path cacheDir = Path.of(Directories.CACHE.getPath(), "JPIPStream-9");
    private static final AtomicLong approxBytes = new AtomicLong();

    static long maxBytes = DEFAULT_MAX_BYTES;
    private static volatile boolean available;

    // Lifecycle fields are only accessed inside synchronized methods on JPIPCacheManager.class.
    @Nullable
    private static FileChannel lockChannel;
    @Nullable
    private static FileLock dirLock;
    @Nullable
    private static Thread sweepThread;

    private record ParsedHeader(int level, int blockLen, int crc) {}

    private static final ParsedHeader HEADER_CORRUPT = new ParsedHeader(-1, 0, 0);
    private static final Entry ENTRY_CORRUPT = new Entry(-1, new byte[0]);

    private record EntryFile(Path path, long mtime, long size) {}

    public static boolean isAvailable() {
        return available;
    }

    public static synchronized void init() {
        if (available)
            return;

        FileChannel channel = null;
        FileLock lock = null;
        try {
            Files.createDirectories(cacheDir);
            channel = FileChannel.open(cacheDir.resolve(LOCK_FILE),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            lock = channel.tryLock();
            if (lock == null)
                throw new IllegalStateException("JPIP cache directory is locked by another process: " + cacheDir);
        } catch (IOException e) {
            releaseLock(lock, channel);
            throw new UncheckedIOException("Failed to initialize JPIP cache: " + cacheDir, e);
        } catch (RuntimeException e) {
            releaseLock(lock, channel);
            throw e;
        }

        deleteDirs("JPIPLevel-4", "JPIPStream-4", "JPIPLevel-5", "JPIPStream-5",
                "JPIPLevel-6", "JPIPStream-6", "JPIPStream-7", "JPIPStream-8");

        lockChannel = channel;
        dirLock = lock;
        approxBytes.set(0);
        available = true;
        startSweep();
    }

    @Nullable
    public static Entry get(@Nonnull String key, int level) {
        if (!available)
            return null;

        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        Path file = entryPath(keyBytes);
        long now = System.currentTimeMillis();
        try {
            BasicFileAttributes attrs;
            try {
                attrs = Files.readAttributes(file, BasicFileAttributes.class);
            } catch (NoSuchFileException e) {
                return null;
            }
            if (!attrs.isRegularFile())
                return null;

            long mtime = attrs.lastModifiedTime().toMillis();
            if (now - mtime > TTL_MILLIS) {
                if (Files.deleteIfExists(file))
                    approxBytes.addAndGet(-attrs.size());
                return null;
            }

            Entry entry = readEntry(file, keyBytes, level);
            if (entry == ENTRY_CORRUPT) {
                if (Files.deleteIfExists(file))
                    approxBytes.addAndGet(-attrs.size());
                return null;
            }
            if (entry != null && now - mtime > TOUCH_INTERVAL_MILLIS) {
                try {
                    Files.setLastModifiedTime(file, FileTime.fromMillis(now));
                } catch (IOException ignore) {}
            }
            return entry;
        } catch (ClosedByInterruptException | AccessDeniedException ignore) {
            return null;
        } catch (Exception e) {
            Log.error(e);
            return null;
        }
    }

    // Stores the block unless a valid, non-expired entry at this level or finer exists.
    // Lock-free: a concurrent finer store can rarely be overwritten by a coarser rename;
    // cache data is discardable and the next read simply fetches again.
    public static void store(@Nonnull String key, int level, @Nonnull Callable<byte[]> block) {
        if (!available || level < 0)
            return;

        byte[] keyBytes = key.getBytes(StandardCharsets.UTF_8);
        Path target = entryPath(keyBytes);
        try {
            if (hasSufficientEntry(target, keyBytes, level, System.currentTimeMillis()))
                return;

            byte[] data = block.call();
            if (data == null || data.length > MAX_ENTRY_BYTES || !available)
                return;

            int crc = crc32c(level, keyBytes, data);
            Path bucketDir = target.getParent();
            Path tmp = bucketDir.resolve(TMP_PREFIX + Long.toUnsignedString(ThreadLocalRandom.current().nextLong(), 16));
            long writtenSize = (long) HEADER_BYTES + keyBytes.length + data.length;
            boolean moved = false;
            try {
                writeTempFile(bucketDir, tmp, level, keyBytes, data, crc);
                if (available && !Thread.currentThread().isInterrupted()
                        && !hasSufficientEntry(target, keyBytes, level, System.currentTimeMillis())) {
                    long oldSize = fileSizeIfExists(target);
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    moved = true;
                    if (approxBytes.addAndGet(writtenSize - oldSize) > maxBytes)
                        startSweep();
                }
            } finally {
                if (!moved)
                    deleteQuietly(tmp);
            }
        } catch (ClosedByInterruptException | AccessDeniedException | NoSuchFileException | AtomicMoveNotSupportedException ignore) {
            // Interrupted reader, concurrent clear, or non-atomic/Windows share conflict on a discardable entry.
        } catch (Exception e) {
            if (available)
                Log.error(e);
        }
    }

    public static void remove(@Nonnull String key) {
        if (!available)
            return;

        Path file = entryPath(key.getBytes(StandardCharsets.UTF_8));
        try {
            long oldSize = fileSizeIfExists(file);
            if (Files.deleteIfExists(file))
                approxBytes.addAndGet(-oldSize);
        } catch (AccessDeniedException ignore) {
        } catch (Exception e) {
            Log.error(e);
        }
    }

    public static synchronized void close() {
        available = false;
        stopSweep();
        releaseLock(dirLock, lockChannel);
        dirLock = null;
        lockChannel = null;
        approxBytes.set(0);
    }

    public static synchronized void clear() {
        if (!available)
            return;
        stopSweep();
        approxBytes.set(0);
        deleteDirContentsQuietly(cacheDir, LOCK_FILE);
        approxBytes.set(0);
    }

    public static long getSize() {
        if (!Files.isDirectory(cacheDir))
            return 0;
        try {
            return FileUtils.diskUsage(cacheDir);
        } catch (Exception e) {
            Log.error(e);
            return 0;
        }
    }

    @Nullable
    private static Entry readEntry(Path file, byte[] expectedKey, int requestedLevel) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            ParsedHeader header = readHeader(channel, expectedKey);
            if (header == HEADER_CORRUPT)
                return ENTRY_CORRUPT;
            if (header == null || header.level > requestedLevel)
                return null;

            byte[] block = new byte[header.blockLen];
            if (!readFully(channel, ByteBuffer.wrap(block)))
                return ENTRY_CORRUPT;
            if (crc32c(header.level, expectedKey, block) != header.crc)
                return ENTRY_CORRUPT;
            return new Entry(header.level, block);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    private static boolean hasSufficientEntry(Path file, byte[] expectedKey, int level, long now) throws IOException {
        BasicFileAttributes attrs;
        try {
            attrs = Files.readAttributes(file, BasicFileAttributes.class);
        } catch (NoSuchFileException e) {
            return false;
        }
        if (!attrs.isRegularFile() || now - attrs.lastModifiedTime().toMillis() > TTL_MILLIS)
            return false;
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
            ParsedHeader header = readHeader(channel, expectedKey);
            return header != null && header != HEADER_CORRUPT && header.level <= level;
        } catch (NoSuchFileException e) {
            return false;
        }
    }

    // Returns null on key mismatch, HEADER_CORRUPT on invalid/truncated header, or a valid ParsedHeader.
    @Nullable
    private static ParsedHeader readHeader(FileChannel channel, byte[] expectedKey) throws IOException {
        long fileSize = channel.size();
        if (fileSize < HEADER_BYTES)
            return HEADER_CORRUPT;

        ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
        if (!readFully(channel, header))
            return HEADER_CORRUPT;
        header.flip();

        int magic = header.getInt();
        int storedLevel = header.getInt();
        int keyLen = header.getInt();
        int blockLen = header.getInt();
        int crc = header.getInt();
        if (magic != MAGIC || storedLevel < 0 || keyLen < 0 || blockLen < 0 || blockLen > MAX_ENTRY_BYTES
                || fileSize != (long) HEADER_BYTES + keyLen + blockLen)
            return HEADER_CORRUPT;
        if (keyLen != expectedKey.length)
            return null;

        byte[] storedKey = new byte[keyLen];
        if (!readFully(channel, ByteBuffer.wrap(storedKey)))
            return HEADER_CORRUPT;
        if (!Arrays.equals(storedKey, expectedKey))
            return null;
        return new ParsedHeader(storedLevel, blockLen, crc);
    }

    private static void writeTempFile(Path bucketDir, Path tmp, int level, byte[] keyBytes, byte[] data, int crc) throws IOException {
        FileChannel channel;
        try {
            channel = FileChannel.open(tmp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (NoSuchFileException e) {
            Files.createDirectories(bucketDir);
            channel = FileChannel.open(tmp, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        }
        try (FileChannel out = channel) {
            ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES);
            header.putInt(MAGIC).putInt(level).putInt(keyBytes.length).putInt(data.length).putInt(crc).flip();
            ByteBuffer[] buffers = {header, ByteBuffer.wrap(keyBytes), ByteBuffer.wrap(data)};
            while (buffers[0].hasRemaining() || buffers[1].hasRemaining() || buffers[2].hasRemaining())
                out.write(buffers);
        }
    }

    private static boolean readFully(FileChannel channel, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) < 0)
                return false;
        }
        return true;
    }

    static int crc32c(int level, byte[] keyBytes, byte[] block) {
        CRC32C crc = new CRC32C();
        crc.update(level >>> 24);
        crc.update(level >>> 16);
        crc.update(level >>> 8);
        crc.update(level);
        crc.update(keyBytes);
        crc.update(block);
        return (int) crc.getValue();
    }

    private static long fileSizeIfExists(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    private static synchronized void startSweep() {
        if (!available || (sweepThread != null && sweepThread.isAlive()))
            return;
        long cap = maxBytes;
        sweepThread = Thread.ofVirtual().name("JPIP-Cache-Sweep").start(
                () -> sweep(cap, TTL_MILLIS, System.currentTimeMillis()));
    }

    private static void stopSweep() {
        Thread worker = sweepThread;
        sweepThread = null;
        if (worker != null) {
            worker.interrupt();
            try {
                worker.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    static void sweep(long capBytes, long ttlMillis, long nowMillis) {
        List<EntryFile> entries = new ArrayList<>();
        long totalBytes = 0;

        try (DirectoryStream<Path> top = Files.newDirectoryStream(cacheDir)) {
            for (Path child : top) {
                if (shouldStop())
                    return;
                String childName = child.getFileName().toString();
                if (LOCK_FILE.equals(childName))
                    continue;
                if (childName.startsWith(TMP_MARKER)) {
                    if (!childName.startsWith(TMP_PREFIX))
                        deleteQuietly(child);
                    continue;
                }
                if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS))
                    continue;

                try (DirectoryStream<Path> bucket = Files.newDirectoryStream(child)) {
                    for (Path file : bucket) {
                        if (shouldStop())
                            return;
                        BasicFileAttributes attrs;
                        try {
                            attrs = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                        } catch (IOException e) {
                            continue;
                        }
                        if (!attrs.isRegularFile())
                            continue;

                        String name = file.getFileName().toString();
                        if (name.startsWith(TMP_MARKER)) {
                            if (!name.startsWith(TMP_PREFIX))
                                deleteQuietly(file);
                            continue;
                        }

                        long mtime = attrs.lastModifiedTime().toMillis();
                        long size = attrs.size();
                        if (nowMillis - mtime > ttlMillis) {
                            deleteIfUnchanged(file, mtime, size);
                            continue;
                        }

                        entries.add(new EntryFile(file, mtime, size));
                        totalBytes += size;
                    }
                } catch (NoSuchFileException ignore) {
                } catch (IOException e) {
                    if (!shouldStop())
                        Log.error(e);
                }
            }
        } catch (IOException e) {
            if (!shouldStop())
                Log.error(e);
            return;
        }

        if (shouldStop())
            return;

        boolean deletedAny = false;
        if (totalBytes > capBytes) {
            long targetBytes = (capBytes * 7L) / 8L;
            entries.sort(Comparator.comparingLong(EntryFile::mtime));
            for (EntryFile entry : entries) {
                if (totalBytes <= targetBytes || shouldStop())
                    break;
                if (deleteIfUnchanged(entry.path, entry.mtime, entry.size)) {
                    totalBytes -= entry.size;
                    deletedAny = true;
                }
            }
        }

        if (!shouldStop()) {
            // If entries could not be deleted (e.g. read-only), back off to avoid walking on every store.
            long estimate = totalBytes > capBytes && !deletedAny ? Math.max(0, capBytes - TRIM_BACKOFF_BYTES) : totalBytes;
            approxBytes.set(estimate);
        }
    }

    private static boolean shouldStop() {
        return !available || Thread.currentThread().isInterrupted();
    }

    private static boolean deleteIfUnchanged(Path file, long expectedMtime, long expectedSize) {
        try {
            BasicFileAttributes current = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!current.isRegularFile()
                    || current.lastModifiedTime().toMillis() != expectedMtime
                    || current.size() != expectedSize)
                return false;
            return Files.deleteIfExists(file);
        } catch (IOException e) {
            return false;
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignore) {}
    }

    private static Path entryPath(byte[] keyBytes) {
        String hex = HEX.formatHex(sha256(keyBytes));
        return cacheDir.resolve(hex.substring(0, 2)).resolve(hex.substring(2));
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static void deleteDirs(String... dirs) {
        for (String dir : dirs) { // delete old versions
            try {
                FileUtils.deleteDir(Path.of(Directories.CACHE.getPath(), dir));
            } catch (Exception ignore) {}
        }
    }

    private static void deleteDirContentsQuietly(Path dir, @Nullable String keepName) {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS))
            return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path child : stream) {
                if (keepName != null && keepName.equals(child.getFileName().toString()))
                    continue;
                if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS))
                    deleteDirContentsQuietly(child, null);
                deleteQuietly(child);
            }
        } catch (IOException ignore) {}
    }

    private static void releaseLock(@Nullable FileLock lock, @Nullable FileChannel channel) {
        if (lock != null) {
            try {
                lock.release();
            } catch (IOException ignore) {}
        }
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException ignore) {}
        }
    }

    static Path entryPath(String key) {
        return entryPath(key.getBytes(StandardCharsets.UTF_8));
    }

    static void awaitSweep() {
        Thread worker;
        synchronized (JPIPCacheManager.class) {
            worker = sweepThread;
        }
        if (worker != null) {
            try {
                worker.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

}
