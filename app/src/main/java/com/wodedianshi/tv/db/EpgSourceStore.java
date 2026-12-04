package com.wodedianshi.tv.db;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Validated persistence boundary for user-owned XMLTV sources. */
public final class EpgSourceStore {
    public static final String TYPE_XMLTV_URL = "XMLTV_URL";
    public static final String TYPE_LOCAL_URI = "LOCAL_URI";
    public static final String CHINA_TIME_ZONE = "Asia/Shanghai";
    private static final int MIN_REFRESH_MINUTES = 15;
    private static final int MAX_REFRESH_MINUTES = 1440;
    private final EpgSourceDao dao;

    public EpgSourceStore(EpgSourceDao dao) {
        if (dao == null) throw new IllegalArgumentException("dao is required");
        this.dao = dao;
    }

    public EpgSourceEntity addOrUpdate(String name, String type, String uri,
            boolean enabled, int priority, int refreshMinutes, long nowMillis) {
        String cleanName = clean(name);
        String cleanType = clean(type);
        String cleanUri = clean(uri);
        validate(cleanName, cleanType, cleanUri, refreshMinutes, nowMillis);
        EpgSourceEntity previous = dao.getByUri(cleanUri);
        String id = previous == null ? UUID.randomUUID().toString() : previous.sourceId;
        long created = previous == null ? nowMillis : previous.createdAtMillis;
        EpgSourceEntity source = new EpgSourceEntity(id, cleanName, cleanType, cleanUri,
                CHINA_TIME_ZONE, enabled, priority, refreshMinutes,
                previous == null ? 0L : previous.lastAttemptAtMillis,
                previous == null ? 0L : previous.lastSuccessAtMillis,
                previous == null ? "" : previous.lastError, created, nowMillis);
        dao.upsert(source);
        return source;
    }

    public List<EpgSourceEntity> getAll() {
        List<EpgSourceEntity> rows = dao.getAll();
        return rows == null ? Collections.<EpgSourceEntity>emptyList()
                : Collections.unmodifiableList(rows);
    }

    public List<EpgSourceEntity> getEnabled() {
        List<EpgSourceEntity> rows = dao.getEnabled();
        return rows == null ? Collections.<EpgSourceEntity>emptyList()
                : Collections.unmodifiableList(rows);
    }

    /** Returns enabled feeds whose own refresh interval has elapsed. */
    public List<EpgSourceEntity> getDueEnabled(long nowMillis) {
        if (nowMillis <= 0L) return Collections.emptyList();
        List<EpgSourceEntity> enabled = getEnabled();
        java.util.ArrayList<EpgSourceEntity> due = new java.util.ArrayList<EpgSourceEntity>();
        for (EpgSourceEntity source : enabled) {
            if (source == null || source.lastAttemptAtMillis <= 0L) {
                if (source != null) due.add(source);
                continue;
            }
            if (nowMillis < source.lastAttemptAtMillis) continue;
            long intervalMillis = Math.max(MIN_REFRESH_MINUTES,
                    Math.min(MAX_REFRESH_MINUTES, source.refreshIntervalMinutes)) * 60_000L;
            if (nowMillis - source.lastAttemptAtMillis >= intervalMillis) due.add(source);
        }
        return Collections.unmodifiableList(due);
    }

    public boolean setEnabled(String sourceId, boolean enabled, long nowMillis) {
        return !clean(sourceId).isEmpty() && dao.setEnabled(sourceId, enabled, nowMillis) > 0;
    }

    public boolean recordRefresh(String sourceId, long attemptAtMillis,
            long successAtMillis, String error, long updatedAtMillis) {
        String id = clean(sourceId);
        String safeError = error == null ? "" : error.trim();
        if (id.isEmpty() || attemptAtMillis <= 0L || updatedAtMillis <= 0L
                || successAtMillis < 0L || (successAtMillis > 0L && successAtMillis < attemptAtMillis)
                || safeError.length() > 500) return false;
        return dao.recordRefresh(id, attemptAtMillis, successAtMillis,
                safeError, updatedAtMillis) > 0;
    }

    public boolean delete(String sourceId) {
        return !clean(sourceId).isEmpty() && dao.deleteById(sourceId) > 0;
    }

    public static void validate(String name, String type, String sourceUri,
            int refreshMinutes, long nowMillis) {
        if (name.isEmpty() || name.length() > 100) throw new IllegalArgumentException("源名称长度无效");
        if (sourceUri.isEmpty() || sourceUri.length() > 2048) throw new IllegalArgumentException("节目单地址无效");
        if (nowMillis <= 0L) throw new IllegalArgumentException("时间戳无效");
        if (refreshMinutes < MIN_REFRESH_MINUTES || refreshMinutes > MAX_REFRESH_MINUTES)
            throw new IllegalArgumentException("刷新间隔必须为15至1440分钟");
        if (TYPE_XMLTV_URL.equals(type)) {
            try {
                URI parsed = new URI(sourceUri);
                String scheme = parsed.getScheme();
                if (parsed.getHost() == null || parsed.getUserInfo() != null
                        || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)))
                    throw new IllegalArgumentException("只接受有效的HTTP/HTTPS节目单地址");
            } catch (URISyntaxException error) {
                throw new IllegalArgumentException("节目单地址格式错误", error);
            }
        } else if (TYPE_LOCAL_URI.equals(type)) {
            if (!sourceUri.startsWith("content://"))
                throw new IllegalArgumentException("本地节目单必须使用系统文件选择器授权的URI");
        } else {
            throw new IllegalArgumentException("不支持的节目单来源类型");
        }
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
}
