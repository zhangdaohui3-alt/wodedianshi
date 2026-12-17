package com.wodedianshi.tv;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.io.FileInputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
public class VodSpiderJarInstallConcurrencyTest {
    @Test public void concurrentDifferentBytesCannotReplaceSameInstalledPath() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        String fileName = "race-" + UUID.randomUUID().toString().replace("-", "") + ".jar";
        byte[] first = new byte[]{'P', 'K', 3, 4, 1, 2, 3};
        byte[] second = new byte[]{'P', 'K', 3, 4, 9, 8, 7};
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<File> a = workers.submit(() -> {
                start.await();
                return VodSpiderJavaRuntime.installJar(context, fileName, first);
            });
            Future<File> b = workers.submit(() -> {
                start.await();
                return VodSpiderJavaRuntime.installJar(context, fileName, second);
            });
            start.countDown();

            File installed = null;
            int successes = 0;
            int collisions = 0;
            for (Future<File> future : new Future[]{a, b}) {
                try {
                    installed = future.get(5, TimeUnit.SECONDS);
                    successes++;
                } catch (java.util.concurrent.ExecutionException failure) {
                    assertTrue(failure.getCause() instanceof SecurityException);
                    collisions++;
                }
            }
            assertEquals(1, successes);
            assertEquals(1, collisions);
            assertNotNull(installed);
            byte[] actual = new byte[(int) installed.length()];
            try (FileInputStream input = new FileInputStream(installed)) {
                int offset = 0;
                while (offset < actual.length) {
                    int count = input.read(actual, offset, actual.length - offset);
                    if (count < 0) break;
                    offset += count;
                }
                assertEquals(actual.length, offset);
            }
            assertTrue(java.util.Arrays.equals(first, actual)
                    || java.util.Arrays.equals(second, actual));
            assertArrayEquals(actual, readAll(installed));
        } finally {
            workers.shutdownNow();
            File root = context.getDir("vod_spider", Context.MODE_PRIVATE);
            //noinspection ResultOfMethodCallIgnored
            new File(root, fileName).delete();
        }
    }

    private static byte[] readAll(File file) throws Exception {
        byte[] bytes = new byte[(int) file.length()];
        try (FileInputStream input = new FileInputStream(file)) {
            int offset = 0;
            while (offset < bytes.length) {
                int count = input.read(bytes, offset, bytes.length - offset);
                if (count < 0) break;
                offset += count;
            }
            if (offset != bytes.length) throw new AssertionError("incomplete JAR read");
        }
        return bytes;
    }
}
