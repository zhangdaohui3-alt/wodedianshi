package com.github.catvod.net;

import android.util.AtomicFile;
import com.github.catvod.Runtime;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;

/** Per-site persistent CatVod cache with atomic writes and bounded disk use. */
final class NetStore {
    private static final long MAX_BYTES = 16L * 1024L * 1024L;
    private static final Object LOCK = new Object();
    private final File directory;
    NetStore(String siteKey) {
        if (siteKey == null || siteKey.trim().isEmpty())
            throw new IllegalArgumentException("Persistent cache requires a site key");
        directory = new File(new File(Runtime.context().getCacheDir(), "spider"), digest(siteKey));
    }
    String get(String key) {
        File file = file(key);
        synchronized (LOCK) {
            if (!file.isFile() && !new File(file.getPath() + ".bak").isFile()) return null;
            try { return new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8); }
            catch (IOException failure) { throw new UncheckedIOException(failure); }
        }
    }
    void set(String key, String value) {
        if (value == null) throw new IllegalArgumentException("Cache value is required");
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        File file = file(key);
        synchronized (LOCK) {
            if (bytes.length > MAX_BYTES) {
                delete(file); delete(new File(file.getPath() + ".bak")); return;
            }
            if (!directory.isDirectory() && !directory.mkdirs())
                throw new IllegalStateException("Cannot create Spider cache directory");
            AtomicFile atomic = new AtomicFile(file);
            FileOutputStream output = null;
            try { output = atomic.startWrite(); output.write(bytes); atomic.finishWrite(output); }
            catch (IOException failure) { atomic.failWrite(output); throw new UncheckedIOException(failure); }
            prune();
        }
    }
    void remove(String key) {
        synchronized (LOCK) {
            if (key != null) {
                File file = file(key); delete(file);
                delete(new File(file.getPath() + ".bak")); delete(new File(file.getPath() + ".new"));
            } else {
                File[] files = directory.listFiles();
                if (files != null) for (File file : files) delete(file);
            }
        }
    }
    private void prune() {
        File[] files = directory.listFiles((dir, name) -> !name.endsWith(".bak") && !name.endsWith(".new"));
        if (files == null) throw new IllegalStateException("Cannot read Spider cache directory");
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        long bytes = 0; for (File file : files) bytes += file.length();
        for (int i = 0; i < files.length && (files.length - i > 64 || bytes > MAX_BYTES); i++) {
            bytes -= files[i].length(); delete(files[i]);
        }
    }
    private File file(String key) {
        if (key == null || key.isEmpty()) throw new IllegalArgumentException("Invalid cache key");
        return new File(directory, digest(key));
    }
    private static void delete(File file) {
        if (file.exists() && !file.delete()) throw new IllegalStateException("Cannot delete Spider cache file");
    }
    private static String digest(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte item : bytes) result.append(String.format(java.util.Locale.ROOT, "%02x", item & 0xff));
            return result.toString();
        } catch (Exception failure) { throw new IllegalStateException("SHA-256 unavailable", failure); }
    }
}
