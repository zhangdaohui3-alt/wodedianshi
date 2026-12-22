package com.github.catvod.net;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class NetDownloadCompatibilityTest {

    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void downloadStreamsToPrivateTempAndPublishesOnlyOnSuccess() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(200)
                    .addHeader("Content-Type", "video/mp4")
                    .setBody("complete-video-payload"));
            server.start();

            File target = new File(temporary.getRoot(), "movie.mp4");
            Files.write(target.toPath(), "previous-good-file".getBytes(StandardCharsets.UTF_8));
            String options = "{\"headers\":{\"X-Spider-Download\":\"d6-test\"}}";
            String result = net.downloadAsync(server.url("/movie").toString(), options, target)
                    .get(5, TimeUnit.SECONDS);

            RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
            assertEquals("d6-test", request.getHeader("X-Spider-Download"));
            assertEquals(target.getAbsolutePath(), result);
            assertEquals("complete-video-payload",
                    new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
        }
    }

    @Test public void maxBytesFailureKeepsPreviousTargetAndRemovesPartialFile() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(200).setBody("0123456789"));
            server.start();

            File target = new File(temporary.getRoot(), "movie.mp4");
            Files.write(target.toPath(), "previous-good-file".getBytes(StandardCharsets.UTF_8));
            try {
                net.downloadAsync(server.url("/large").toString(),
                        "{\"maxBytes\":5}", target).get(5, TimeUnit.SECONDS);
                fail("Expected maxBytes rejection");
            } catch (ExecutionException expected) {
                assertTrue(expected.getCause().getMessage().contains("maxBytes"));
            }

            assertEquals("previous-good-file",
                    new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
            File[] files = temporary.getRoot().listFiles();
            assertTrue(files != null && files.length == 1 && target.equals(files[0]));
        }
    }

    @Test public void httpFailureKeepsPreviousTarget() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(503).setBody("upstream unavailable"));
            server.start();

            File target = new File(temporary.getRoot(), "movie.mp4");
            Files.write(target.toPath(), "previous-good-file".getBytes(StandardCharsets.UTF_8));
            try {
                net.downloadAsync(server.url("/failed").toString(), "{}", target)
                        .get(5, TimeUnit.SECONDS);
                fail("Expected HTTP failure");
            } catch (ExecutionException expected) {
                assertTrue(expected.getCause().getMessage().contains("503"));
            }
            assertEquals("previous-good-file",
                    new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
        }
    }

    @Test public void declaredSizeMismatchKeepsPreviousTarget() throws Exception {
        try (MockWebServer server = new MockWebServer(); Net net = new Net()) {
            server.enqueue(new MockResponse().setResponseCode(200).setBody("short"));
            server.start();

            File target = new File(temporary.getRoot(), "movie.mp4");
            Files.write(target.toPath(), "previous-good-file".getBytes(StandardCharsets.UTF_8));
            try {
                net.downloadAsync(server.url("/wrong-size").toString(),
                        "{\"size\":100}", target).get(5, TimeUnit.SECONDS);
                fail("Expected size mismatch");
            } catch (ExecutionException expected) {
                assertTrue(expected.getCause().getMessage().contains("size mismatch"));
            }
            assertEquals("previous-good-file",
                    new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
        }
    }
}
