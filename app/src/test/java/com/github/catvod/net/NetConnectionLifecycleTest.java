package com.github.catvod.net;

import org.junit.Test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

import static org.junit.Assert.*;

public class NetConnectionLifecycleTest {
    private static final class FakeConnection extends HttpURLConnection {
        boolean disconnected;

        FakeConnection() throws Exception {
            super(new URL("http://127.0.0.1/"));
        }

        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }

    @Test public void closeDisconnectsEveryRegisteredConnection() throws Exception {
        Net net = new Net();
        FakeConnection connection = new FakeConnection();
        net.registerActiveConnection(connection);

        net.close();

        assertTrue(connection.disconnected);
    }

    @Test public void requestCannotRegisterConnectionAfterCloseSweep() throws Exception {
        Net net = new Net();
        net.close();
        FakeConnection connection = new FakeConnection();

        try {
            net.registerActiveConnection(connection);
            fail("closed Net must reject a late connection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("closed"));
        }
        assertTrue("late connection must be disconnected immediately", connection.disconnected);
    }
}
