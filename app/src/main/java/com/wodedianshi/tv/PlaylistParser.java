package com.wodedianshi.tv;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure M3U parser shared by discovery and deterministic unit tests. */
public final class PlaylistParser {
    private static final Pattern TVG_NAME = Pattern.compile("(?i)(?:^|\\s)tvg-name\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern TVG_ID = Pattern.compile("(?i)(?:^|\\s)tvg-id\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern GROUP_TITLE = Pattern.compile("(?i)(?:^|\\s)group-title\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern CATCHUP = Pattern.compile("(?i)(?:^|\\s)catchup\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern CATCHUP_TYPE = Pattern.compile("(?i)(?:^|\\s)catchup-type\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern CATCHUP_SOURCE = Pattern.compile("(?i)(?:^|\\s)catchup-source\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern CATCHUP_DAYS = Pattern.compile("(?i)(?:^|\\s)catchup-days\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern LEGACY_TIMESHIFT = Pattern.compile("(?i)(?:^|\\s)timeshift\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern TVG_REC = Pattern.compile("(?i)(?:^|\\s)tvg-rec\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");
    private static final Pattern CATCHUP_TIME = Pattern.compile("(?i)(?:^|\\s)catchup-time\\s*=\\s*(?:\"([^\"]*)\"|([^\\s,]+))");

    private PlaylistParser() {}

    // Bound input before allocating or interpreting a whole line. Existing
    // index fields retain their independent UTF-8 byte limit.
    static final int MAX_LINE_CHARS=1024*1024;
    static final class LineLimitException extends IOException {
        LineLimitException(){super("Playlist line exceeds size limit");}
    }
    static final class BoundedLineReader {
        private final Reader source;
        private final char[] buffer=new char[8192];
        private int position,limit;
        private boolean skipLf;
        BoundedLineReader(Reader source){this.source=source;}
        String readLine(java.util.function.BooleanSupplier paused)throws IOException {
            StringBuilder joined=null;
            for(;;){
                SourceProbeTimePolicy.checkPaused(paused);
                if(position==limit){
                    int n=source.read(buffer,0,buffer.length);
                    if(n<0)return joined==null?null:joined.toString();
                    if(n==0)continue;
                    position=0;limit=n;
                }
                if(skipLf){
                    skipLf=false;
                    if(buffer[position]=='\n'){position++;continue;}
                }
                int start=position;
                while(position<limit&&buffer[position]!='\r'&&buffer[position]!='\n')position++;
                int count=position-start;
                if(count>MAX_LINE_CHARS-(joined==null?0:joined.length()))
                    throw new LineLimitException();
                if(position<limit){
                    skipLf=buffer[position++]=='\r';
                    if(joined==null)return new String(buffer,start,count);
                    joined.append(buffer,start,count);
                    return joined.toString();
                }
                if(joined==null)joined=new StringBuilder(count);
                joined.append(buffer,start,count);
            }
        }
    }

    public static final class ChannelSource {
        public final String name;
        public final String url;
        public final String group;
        public final String tvgId;
        public final String tvgName;
        public final String catchup;
        public final String catchupSource;
        public final String catchupDays;

        private ChannelSource(String name, String url, String group, String tvgId, String tvgName,
                String catchup, String catchupSource, String catchupDays) {
            this.name = name;
            this.url = url;
            this.group = group;
            this.tvgId = tvgId;
            this.tvgName = tvgName;
            this.catchup = catchup;
            this.catchupSource = catchupSource;
            this.catchupDays = catchupDays;
        }
    }

    public interface EntryConsumer {
        void accept(ChannelSource entry);
    }

    /** Recreate a parser record from the private on-disk playlist index. */
    public static ChannelSource indexedSource(String name, String url, String group,
                                              String tvgId, String tvgName) {
        return indexedSource(name,url,group,tvgId,tvgName,"","","");
    }

    /** Recreate a versioned index record, retaining replay attributes. */
    public static ChannelSource indexedSource(String name, String url, String group,
            String tvgId, String tvgName, String catchup, String catchupSource, String catchupDays) {
        return new ChannelSource(name,url,group,tvgId,tvgName,catchup,catchupSource,catchupDays);
    }

    public static List<ChannelSource> parse(String data, int maxEntries) {
        if (data == null || data.isEmpty() || maxEntries <= 0) return Collections.emptyList();
        ArrayList<ChannelSource> result = new ArrayList<>();
        parseEach(data, maxEntries, result::add);
        return result;
    }

    /** Compatibility overload for callers that already have an in-memory string. */
    public static int parseEach(String data, int maxEntries, EntryConsumer consumer) {
        if (data == null || data.isEmpty() || maxEntries <= 0 || consumer == null) return 0;
        try {
            return parseEach(new StringReader(data), maxEntries, consumer);
        } catch (IOException impossible) {
            // Keep the historical no-throws API; bounded parsing may reject input.
            throw new IllegalStateException("Playlist parse failed", impossible);
        }
    }

    /**
     * Parse directly from a stream without materializing the complete playlist or
     * a split-line array. The caller owns and closes the Reader.
     */
    public static int parseEach(Reader source, int maxEntries, EntryConsumer consumer)
            throws IOException {
        return parseEach(source, 0, maxEntries, consumer);
    }

    /** Stream a bounded page from a playlist; skipEntries counts valid HTTP entries. */
    public static int parseEach(Reader source, int skipEntries, int maxEntries,
                                EntryConsumer consumer) throws IOException {
        return parseEach(source, skipEntries, maxEntries, consumer, () -> false);
    }

    public static int parseEach(Reader source, int skipEntries, int maxEntries,
                                EntryConsumer consumer, java.util.function.BooleanSupplier paused)
            throws IOException {
        if (source == null || skipEntries < 0 || maxEntries <= 0 || consumer == null) return 0;
        return parseLines(new BoundedLineReader(source),skipEntries,maxEntries,consumer,paused);
    }

    static int parseLines(BoundedLineReader reader,int skipEntries,int maxEntries,
            EntryConsumer consumer,java.util.function.BooleanSupplier paused)throws IOException {
        SourceProbeTimePolicy.checkPaused(paused);
        String name = null;
        String group = "";
        String pendingGroup = "";
        boolean groupTitlePresent = false;
        String tvgId = "";
        String tvgName = "";
        String catchup = "";
        String catchupSource = "";
        String catchupDays = "";
        String headerCatchup = "";
        String headerCatchupSource = "";
        String headerCatchupDays = "";
        String headerTimeshift = "";
        String headerTvgRec = "";
        String headerCatchupTime = "";
        ChannelSource lastEntry = null;
        int emitted = 0;
        int skipped = 0;
        String rawLine;
        while (emitted < maxEntries && (rawLine = reader.readLine(paused)) != null) {
            SourceProbeTimePolicy.checkPaused(paused);
            String line = rawLine.replace("\uFEFF", "").trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTM3U")) {
                Matcher headerMode = CATCHUP.matcher(line);
                if (!headerMode.find()) headerMode = CATCHUP_TYPE.matcher(line);
                if (headerMode.find(0)) headerCatchup = attributeValue(headerMode).trim();
                Matcher headerSource = CATCHUP_SOURCE.matcher(line);
                if (headerSource.find()) headerCatchupSource = attributeValue(headerSource).trim();
                Matcher headerDays = CATCHUP_DAYS.matcher(line);
                if (headerDays.find()) headerCatchupDays = attributeValue(headerDays).trim();
                Matcher headerTimeshiftMatcher = LEGACY_TIMESHIFT.matcher(line);
                if (headerTimeshiftMatcher.find()) headerTimeshift = attributeValue(headerTimeshiftMatcher).trim();
                Matcher headerTvgRecMatcher = TVG_REC.matcher(line);
                if (headerTvgRecMatcher.find()) headerTvgRec = attributeValue(headerTvgRecMatcher).trim();
                Matcher headerCatchupTimeMatcher = CATCHUP_TIME.matcher(line);
                if (headerCatchupTimeMatcher.find()) headerCatchupTime = attributeValue(headerCatchupTimeMatcher).trim();
                continue;
            }
            if (line.startsWith("#EXTBURL:")) {
                // Some maintained IPTV aggregators publish backup URLs as a
                // non-standard tag immediately after the primary channel URL.
                // Emit them as separate candidates with the same channel identity
                // so the normal merge/quality policy can attach them as backups.
                String backupUrl = line.substring("#EXTBURL:".length()).trim();
                if (lastEntry != null && isHttpUrl(backupUrl)) {
                    ChannelSource backup = new ChannelSource(lastEntry.name, backupUrl,
                            lastEntry.group, lastEntry.tvgId, lastEntry.tvgName,
                            lastEntry.catchup, lastEntry.catchupSource, lastEntry.catchupDays);
                    if (skipped < skipEntries) {
                        skipped++;
                    } else {
                        consumer.accept(backup);
                        emitted++;
                    }
                }
                continue;
            }
            if (line.startsWith("#EXTGRP:")) {
                String extGroup = line.substring(8).trim();
                if (name != null) {
                    if (!groupTitlePresent) group = extGroup;
                } else {
                    pendingGroup = extGroup;
                }
                continue;
            }
            if (line.startsWith("#EXTINF")) {
                lastEntry = null;
                int comma = firstCommaOutsideQuotes(line);
                // The display name starts at the first unquoted comma. It is
                // not an attribute list and cannot supply EPG or group metadata.
                int attributeEnd = comma >= 0 ? comma : line.length();
                name = comma >= 0 ? line.substring(comma + 1).trim() : "";
                Matcher tvgNameMatcher = TVG_NAME.matcher(line).region(0,attributeEnd);
                tvgName = tvgNameMatcher.find() ? attributeValue(tvgNameMatcher).trim() : "";
                if (name.isEmpty()) name = tvgName;
                if (name.isEmpty()) name = "未命名频道";
                Matcher idMatcher = TVG_ID.matcher(line).region(0,attributeEnd);
                tvgId = idMatcher.find() ? attributeValue(idMatcher).trim() : "";
                Matcher catchupMatcher = CATCHUP.matcher(line).region(0,attributeEnd);
                boolean hasEntryCatchup = catchupMatcher.find();
                if (!hasEntryCatchup) {
                    catchupMatcher = CATCHUP_TYPE.matcher(line).region(0,attributeEnd);
                    hasEntryCatchup = catchupMatcher.find();
                }
                String entryCatchup = hasEntryCatchup ? attributeValue(catchupMatcher).trim() : "";
                Matcher entryTimeshiftMatcher = LEGACY_TIMESHIFT.matcher(line).region(0,attributeEnd);
                String entryTimeshift = entryTimeshiftMatcher.find()
                        ? attributeValue(entryTimeshiftMatcher).trim() : "";
                catchup = hasEntryCatchup ? entryCatchup
                        : (!entryTimeshift.isEmpty() ? "shift"
                        : (!headerCatchup.isEmpty() ? headerCatchup
                        : (!headerTimeshift.isEmpty() ? "shift" : "")));
                Matcher catchupSourceMatcher = CATCHUP_SOURCE.matcher(line).region(0,attributeEnd);
                boolean hasEntryCatchupSource = catchupSourceMatcher.find();
                if (hasEntryCatchupSource) {
                    catchupSource = attributeValue(catchupSourceMatcher).trim();
                } else if (!entryTimeshift.isEmpty()
                        || (hasEntryCatchup && !("default".equalsIgnoreCase(entryCatchup)
                        || "append".equalsIgnoreCase(entryCatchup)))) {
                    catchupSource = "";
                } else {
                    catchupSource = headerCatchupSource;
                }
                Matcher catchupDaysMatcher = CATCHUP_DAYS.matcher(line).region(0,attributeEnd);
                Matcher tvgRecMatcher = TVG_REC.matcher(line).region(0,attributeEnd);
                Matcher catchupTimeMatcher = CATCHUP_TIME.matcher(line).region(0,attributeEnd);
                String entryTvgRec = tvgRecMatcher.find() ? attributeValue(tvgRecMatcher).trim() : "";
                String entryCatchupTime = catchupTimeMatcher.find()
                        ? attributeValue(catchupTimeMatcher).trim() : "";
                String rawDays = catchupDaysMatcher.find() ? attributeValue(catchupDaysMatcher).trim()
                        : (!entryTvgRec.isEmpty() ? entryTvgRec
                        : (!entryCatchupTime.isEmpty() ? secondsToDays(entryCatchupTime)
                        : (!entryTimeshift.isEmpty() ? entryTimeshift
                        : (!headerCatchupDays.isEmpty() ? headerCatchupDays
                        : (!headerTvgRec.isEmpty() ? headerTvgRec
                        : (!headerCatchupTime.isEmpty() ? secondsToDays(headerCatchupTime)
                        : headerTimeshift))))));
                catchupDays = positiveDays(rawDays);
                // This Migu archive template is documented as same-day replay and
                // does not publish catchup-days; bound it to one day rather than
                // inventing a longer retention window.
                if (catchupDays.isEmpty() && isMiguPlaybackTemplate(catchupSource)) catchupDays = "1";
                group = pendingGroup;
                pendingGroup = "";
                groupTitlePresent = false;
                Matcher groupMatcher = GROUP_TITLE.matcher(line).region(0,attributeEnd);
                if (groupMatcher.find() && !attributeValue(groupMatcher).trim().isEmpty()) {
                    group = attributeValue(groupMatcher).trim();
                    groupTitlePresent = true;
                }
            } else if (!line.startsWith("#")
                    && (line.startsWith("http://") || line.startsWith("https://"))) {
                if (name != null && !name.trim().isEmpty()) {
                    lastEntry = new ChannelSource(name, line, group, tvgId, tvgName, catchup, catchupSource, catchupDays);
                    if (skipped < skipEntries) {
                        skipped++;
                    } else {
                        consumer.accept(lastEntry);
                        emitted++;
                    }
                }
                name = null;
                group = "";
                groupTitlePresent = false;
                tvgId = "";
                tvgName = "";
                catchup = "";
                catchupSource = "";
                catchupDays = "";
            }
        }
        SourceProbeTimePolicy.checkPaused(paused);
        return emitted;
    }

    private static String positiveDays(String value) {
        if (value == null || !value.matches("[0-9]{1,5}")) return "";
        try {
            long days = Long.parseLong(value);
            return days > 0L && days <= 3650L ? Long.toString(days) : "";
        } catch (NumberFormatException invalid) {
            return "";
        }
    }

    private static String secondsToDays(String value) {
        if (value == null || !value.matches("[0-9]{1,12}")) return "";
        try {
            long seconds = Long.parseLong(value);
            if (seconds <= 0L) return "";
            return Long.toString(Math.max(1L, (seconds + 86399L) / 86400L));
        } catch (NumberFormatException invalid) {
            return "";
        }
    }

    private static boolean isMiguPlaybackTemplate(String source) {
        return source != null && source.contains("playbackbegin")
                && source.contains("playbackend");
    }

    private static String attributeValue(Matcher matcher) {
        String quoted = matcher.group(1);
        return quoted != null ? quoted : matcher.group(2);
    }

    private static boolean isHttpUrl(String value) {
        return value != null && (value.startsWith("http://") || value.startsWith("https://"));
    }

    private static int firstCommaOutsideQuotes(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') quoted = !quoted;
            else if (ch == ',' && !quoted) return i;
        }
        return -1;
    }
}
