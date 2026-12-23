package com.github.catvod.net;

import com.google.gson.JsonParser;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Bounded CatVod response cache with in-flight deduplication and stale refresh. */
final class NetCache implements AutoCloseable {
    private static final int CAPACITY = 64;
    private static final long MAX_BYTES = 16L * 1024L * 1024L;
    private final LongSupplier clock, wallClock;
    private final Function<String, String> read;
    private final BiConsumer<String, String> write;
    private final Consumer<String> remove;
    private final Map<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final Set<Flight> pending = new HashSet<>();
    private boolean closed;
    NetCache() { this(System::nanoTime, System::currentTimeMillis, null, null, null); }
    NetCache(NetStore store) { this(System::nanoTime, System::currentTimeMillis, store::get, store::set, store::remove); }
    NetCache(LongSupplier clock, LongSupplier wallClock, Function<String,String> read,
             BiConsumer<String,String> write, Consumer<String> remove) {
        this.clock=clock; this.wallClock=wallClock; this.read=read; this.write=write; this.remove=remove;
    }
    synchronized String peek(String key) {
        ensureOpen(); requireKey(key);
        Entry entry=entries.get(key); if(entry==null && read!=null) entry=restore(key);
        return entry==null?null:entry.value;
    }
    CompletableFuture<String> cached(String key, CacheOptions options, Supplier<CompletableFuture<String>> loader) {
        final Flight flight; final String stale;
        synchronized(this) {
            if(closed) return failed(canceled());
            if(key==null || key.isEmpty() || options==null || loader==null) return failed(new IllegalArgumentException("Invalid cache options"));
            if(options.persist && read==null) return failed(new IllegalArgumentException("Persistent cache requires a site owner"));
            Entry entry=options.ttl==0?null:entries.get(key);
            if(options.ttl>0 && entry==null && options.persist) entry=restore(key);
            if(fresh(entry,options.ttl)) return CompletableFuture.completedFuture(entry.value);
            if(entry!=null && entry.flight!=null)
                return entry.value==null || !options.stale?copy(entry.flight.result):CompletableFuture.completedFuture(entry.value);
            if(options.ttl>0 && entry==null) {
                if(entries.size()>=CAPACITY && !evict()) return failed(new IllegalStateException("Cache capacity exceeded"));
                entry=new Entry(); entries.put(key,entry);
            }
            flight=new Flight(key,entry,options.persist && options.ttl>0);
            if(entry!=null) entry.flight=flight;
            pending.add(flight); stale=entry==null || !options.stale?null:entry.value;
        }
        start(flight,loader);
        return stale==null?copy(flight.result):CompletableFuture.completedFuture(stale);
    }
    private boolean fresh(Entry e,long ttl) {
        return e!=null && e.value!=null && e.age<ttl
                && TimeUnit.NANOSECONDS.toMillis(clock.getAsLong()-e.loadedAt)<ttl-e.age;
    }
    private Entry restore(String key) {
        String saved=read.apply(key); if(saved==null)return null;
        try {
            com.google.gson.JsonObject record=JsonParser.parseString(saved).getAsJsonObject();
            String value=record.get("value").toString(); long savedAt=record.get("time").getAsLong();
            long now=wallClock.getAsLong(); Entry e=new Entry(); e.value=value;
            e.age=savedAt>now?Long.MAX_VALUE:Math.max(0L,now-savedAt); e.loadedAt=clock.getAsLong();
            if(entries.size()>=CAPACITY && !evict()) throw new IllegalStateException("Cache capacity exceeded");
            entries.put(key,e); trim(); return e;
        } catch(RuntimeException invalid) { if(remove!=null)remove.accept(key); return null; }
    }
    private boolean evict() {
        Iterator<Entry> it=entries.values().iterator();
        while(it.hasNext()) { if(it.next().flight!=null)continue; it.remove(); return true; }
        return false;
    }
    private static CompletableFuture<String> copy(CompletableFuture<String> f) { return f.thenApply(v->v); }
    private void start(Flight flight,Supplier<CompletableFuture<String>> loader) {
        if(flight.result.isDone())return;
        CompletableFuture<String> loading;
        try { loading=loader.get(); if(loading==null)throw new IllegalArgumentException("Cache loader returned null"); }
        catch(Throwable error){finish(flight,null,error);return;}
        synchronized(this) {
            if(!pending.contains(flight)){loading.cancel(true);return;}
            flight.loading=loading;
        }
        loading.whenComplete((value,error)->finish(flight,value,error==null?validate(value):error));
    }
    private Throwable validate(String value) {
        try { if(value==null || value.trim().isEmpty())throw new IllegalArgumentException(); JsonParser.parseString(value); return null; }
        catch(RuntimeException invalid){return new IllegalArgumentException("Cache loader must return valid JSON",invalid);}
    }
    private void finish(Flight flight,String value,Throwable error) {
        synchronized(this) {
            if(!pending.remove(flight))return;
            try{update(flight,value,error);}catch(RuntimeException failure){error=failure;}
        }
        if(error==null)flight.result.complete(value);else flight.result.completeExceptionally(error);
    }
    private void update(Flight f,String value,Throwable error) {
        if(f.entry==null)return; f.entry.flight=null;
        if(error!=null){if(f.entry.value==null)entries.remove(f.key);return;}
        if(f.persist)write.accept(f.key,"{\\\"time\\\":"+wallClock.getAsLong()+",\\\"value\\\":"+value+"}");
        f.entry.value=value; f.entry.loadedAt=clock.getAsLong(); f.entry.age=0; trim();
    }
    private void trim() {
        long bytes=0; for(Entry e:entries.values())if(e.value!=null)bytes+=(long)e.value.length()*2L;
        Iterator<Entry> it=entries.values().iterator();
        while(bytes>MAX_BYTES && it.hasNext()){Entry e=it.next();if(e.flight!=null)continue;if(e.value!=null)bytes-=(long)e.value.length()*2L;it.remove();}
    }
    synchronized boolean invalidate(String key,String expected) {
        String current=peek(key); if(!Objects.equals(current,expected))return false;
        for(Flight f:pending)if(key.equals(f.key))return false;
        if(remove!=null)remove.accept(key); entries.remove(key); return true;
    }
    void clear(String key) {
        List<Flight> active=new ArrayList<>();
        synchronized(this) {
            ensureOpen(); if(key!=null && key.isEmpty())throw new IllegalArgumentException("Invalid cache key");
            if(remove!=null)remove.accept(key);
            Iterator<Flight> it=pending.iterator();
            while(it.hasNext()){Flight f=it.next();if(key!=null&&!key.equals(f.key))continue;active.add(f);it.remove();}
            if(key==null)entries.clear();else entries.remove(key);
        }
        for(Flight f:active)cancel(f);
    }
    @Override public void close() {
        List<Flight> active;
        synchronized(this){if(closed)return;closed=true;active=new ArrayList<>(pending);pending.clear();entries.clear();}
        for(Flight f:active)cancel(f);
    }
    private void cancel(Flight f){f.result.completeExceptionally(canceled());if(f.loading!=null)f.loading.cancel(true);}
    private static InterruptedIOException canceled(){return new InterruptedIOException("Network owner closed");}
    private static <T> CompletableFuture<T> failed(Throwable error){CompletableFuture<T> f=new CompletableFuture<>();f.completeExceptionally(error);return f;}
    private void ensureOpen(){if(closed)throw new IllegalStateException("Network owner closed");}
    private static void requireKey(String key){if(key==null||key.isEmpty())throw new IllegalArgumentException("Invalid cache key");}
    private static final class Entry{String value;long loadedAt,age;Flight flight;}
    private static final class Flight{
        final String key;final Entry entry;final boolean persist;
        final CompletableFuture<String> result=new CompletableFuture<>();CompletableFuture<String> loading;
        Flight(String key,Entry entry,boolean persist){this.key=key;this.entry=entry;this.persist=persist;}
    }
}
