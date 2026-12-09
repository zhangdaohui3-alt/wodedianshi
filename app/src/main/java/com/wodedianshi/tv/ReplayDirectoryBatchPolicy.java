package com.wodedianshi.tv;

/** Small bounded-page policy for Room queries using SQLite IN clauses. */
final class ReplayDirectoryBatchPolicy {
    static final int MAX_BATCH_SIZE = 64;

    private ReplayDirectoryBatchPolicy() {}

    static int endIndex(int totalCount, int startIndex) {
        if (totalCount <= 0 || startIndex < 0 || startIndex >= totalCount) return startIndex;
        return startIndex + Math.min(MAX_BATCH_SIZE, totalCount - startIndex);
    }
}
