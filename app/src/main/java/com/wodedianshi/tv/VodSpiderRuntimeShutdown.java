package com.wodedianshi.tv;

/**
 * Bounded handoff for shutting down a runtime whose public invocation methods
 * synchronize on the runtime instance. Never interrupts or force-stops the
 * third-party invocation thread; teardown waits for its monitor naturally.
 */
final class VodSpiderRuntimeShutdown {
    private VodSpiderRuntimeShutdown() {}

    static boolean closeAfterInvocation(Object invocationLock, Runnable teardown,
                                        long waitMillis) {
        if (invocationLock == null || teardown == null)
            throw new IllegalArgumentException("invocation lock and teardown are required");
        if (waitMillis < 0L)
            throw new IllegalArgumentException("waitMillis must not be negative");

        Thread worker = new Thread(() -> {
            synchronized (invocationLock) {
                teardown.run();
            }
        }, "MyTV-Spider-Deferred-Close");
        worker.setDaemon(true);
        worker.start();
        try {
            worker.join(waitMillis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return !worker.isAlive();
    }
}
