package com.wodedianshi.tv.db;

import com.wodedianshi.tv.VodSourceDefinitionParser;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Validated persistence boundary for imported VOD sources. */
public final class VodSourceStore {
    private static final int MAX_NAME=100;
    private static final int MAX_ENDPOINT=2048;
    private final VodSourceDao dao;

    public VodSourceStore(VodSourceDao dao) {
        if(dao==null) throw new IllegalArgumentException("dao is required");
        this.dao=dao;
    }

    /** Imports accepted parser rows atomically at the per-source level; rejected rows never reach Room. */
    public int importParsed(VodSourceDefinitionParser.Result result, long nowMillis) {
        if(result==null || nowMillis<=0L) return 0;
        List<VodSourceEntity> pending=new ArrayList<>();
        for(VodSourceDefinitionParser.Source source:result.sources) {
            if(source==null) continue;
            try {
                validate(source.name,source.endpoint,nowMillis);
                VodSourceEntity previous=dao.getById(source.id);
                long created=previous==null?nowMillis:previous.createdAtMillis;
                boolean endpointChanged=previous!=null
                        &&(!source.endpoint.equals(previous.endpoint)
                        ||!source.kind.name().equals(previous.sourceKind)
                        ||!source.key.equals(previous.sourceKey));
                VodSourceEntity row=new VodSourceEntity(source.id,source.name,
                        source.kind.name(),source.endpoint,source.key,
                        previous==null || previous.enabled,source.searchable,source.quickSearch,
                        source.filterable,source.categories,source.playUrl,
                        previous==null?0:previous.priority,created,nowMillis,
                        previous==null||endpointChanged?0:previous.lastAttemptAtMillis,
                        previous==null||endpointChanged?0:previous.lastSuccessAtMillis,
                        previous==null||endpointChanged?0:previous.consecutiveFailures,
                        previous==null||endpointChanged?0:previous.cooldownUntilMillis,
                        previous==null||endpointChanged?"":previous.lastError);
                pending.add(row);
            } catch(IllegalArgumentException invalid) {
                // Defensive boundary: a parser change cannot silently bypass persistence validation.
            }
        }
        dao.upsertAll(pending);
        int saved=pending.size();
        return saved;
    }

    public List<VodSourceEntity> getAll() {
        List<VodSourceEntity> rows=dao.getAll();
        return rows==null?Collections.<VodSourceEntity>emptyList():
                Collections.unmodifiableList(new ArrayList<>(rows));
    }

    public List<VodSourceEntity> getEnabled() {
        List<VodSourceEntity> rows=dao.getEnabled();
        return rows==null?Collections.<VodSourceEntity>emptyList():
                Collections.unmodifiableList(new ArrayList<>(rows));
    }

    public boolean setEnabled(String sourceId,boolean enabled,long nowMillis) {
        if(sourceId==null || sourceId.trim().isEmpty() || nowMillis<=0) return false;
        String id=sourceId.trim();
        return (enabled?dao.enableAndResetHealth(id,nowMillis):dao.setEnabled(id,false,nowMillis))>0;
    }

    public boolean recordHealth(String sourceId,long attemptAt,long successAt,
            int consecutiveFailures,long cooldownUntil,String error,long updatedAt) {
        String safeError=error==null?"":error.trim();
        if(sourceId==null || sourceId.trim().isEmpty() || attemptAt<=0 || updatedAt<=0
                || successAt<0
                || consecutiveFailures<0 || cooldownUntil<0 || safeError.length()>500) return false;
        return dao.recordHealth(sourceId.trim(),attemptAt,successAt,consecutiveFailures,
                cooldownUntil,safeError,updatedAt)>0;
    }

    public boolean delete(String sourceId) {
        return sourceId!=null && !sourceId.trim().isEmpty()
                && dao.deleteById(sourceId.trim())>0;
    }

    public static void validate(String name,String endpoint,long nowMillis) {
        if(name==null || name.trim().isEmpty() || name.trim().length()>MAX_NAME)
            throw new IllegalArgumentException("影视来源名称无效");
        if(endpoint==null || endpoint.trim().isEmpty() || endpoint.trim().length()>MAX_ENDPOINT)
            throw new IllegalArgumentException("影视来源地址无效");
        if(nowMillis<=0) throw new IllegalArgumentException("时间戳无效");
        try {
            URI uri=URI.create(endpoint.trim());
            String scheme=uri.getScheme();
            if(uri.getHost()==null || uri.getUserInfo()!=null
                    || !("http".equalsIgnoreCase(scheme)||"https".equalsIgnoreCase(scheme)))
                throw new IllegalArgumentException("影视来源必须是有效的HTTP/HTTPS地址，且不能包含URL账号密码");
        } catch(IllegalArgumentException invalid) {
            throw new IllegalArgumentException("影视来源地址格式无效",invalid);
        }
    }
}
