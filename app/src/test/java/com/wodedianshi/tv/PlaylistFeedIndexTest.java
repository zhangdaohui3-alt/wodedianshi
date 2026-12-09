package com.wodedianshi.tv;

import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class PlaylistFeedIndexTest {
    @Test public void sequentialPageRejectsCorruptionAfterValidPrefixWithoutPartialEmission() throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,甲\nhttps://a.example/live\n"
                +"#EXTINF:-1,乙\nhttps://b.example/live\n"
                +"#EXTINF:-1,丙\nhttps://c.example/live\n"
                +"#EXTINF:-1,丁\nhttps://d.example/live\n");
        assertEquals(4,PlaylistFeedIndex.readPage(feed,0,4,ignored->{}));
        File offsets=new File(feed.getAbsolutePath()+".index-offsets");
        try(RandomAccessFile index=new RandomAccessFile(offsets,"rw")){
            index.seek(36L);long fourth=index.readLong();
            index.seek(28L);index.writeLong(fourth);
        }
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        try{
            PlaylistFeedIndex.readExistingPage(feed,0,4,page::add,()->false);
            org.junit.Assert.fail("Expected corrupt page rejection");
        }catch(java.io.IOException expected){}
        assertEquals(0,page.size());
        assertEquals(3,PlaylistFeedIndex.readPage(feed,1,3,page::add));
        assertEquals("乙",page.get(0).name);
        assertEquals("丙",page.get(1).name);
        assertEquals("丁",page.get(2).name);
        page.clear();
        assertEquals(1,PlaylistFeedIndex.readExistingPage(feed,3,48,page::add,()->false));
        assertEquals("丁",page.get(0).name);
    }

    @Test public void bufferedIndexPreservesOffsetsAcrossBufferBoundaries() throws Exception {
        StringBuilder body=new StringBuilder("#EXTM3U\n");
        for(int i=0;i<2000;i++)
            body.append("#EXTINF:-1 tvg-id=\"id").append(i).append("\" group-title=\"地方\",频道")
                .append(i).append("\nhttps://example.invalid/live/").append(i).append(".m3u8\n");
        File feed=playlist(body.toString());
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(48,PlaylistFeedIndex.readPage(feed,0,48,page::add));
        assertEquals(2000,PlaylistFeedIndex.indexedEntryCount(feed));
        for(int start:new int[]{0,47,511,1023,1952}){
            page.clear();
            assertEquals(48,PlaylistFeedIndex.readExistingPage(feed,start,48,page::add,()->false));
            for(int i=0;i<48;i++){
                int expected=start+i;
                assertEquals("频道"+expected,page.get(i).name);
                assertEquals("id"+expected,page.get(i).tvgId);
                assertEquals("地方",page.get(i).group);
                assertEquals("https://example.invalid/live/"+expected+".m3u8",page.get(i).url);
            }
        }
        page.clear();
        assertEquals(0,PlaylistFeedIndex.readPage(feed,2000,1,page::add));
        assertEquals(12L+2000L*8L,new File(feed.getAbsolutePath()+".index-offsets").length());
    }

    @Test public void failedRecordWriteAbortsWithoutPublishingPartialIndex() throws Exception {
        // Below the character-line cap, but above the independent UTF-8 field cap.
        char[] oversized = new char[1024*1024/3+1];
        java.util.Arrays.fill(oversized,'中');
        StringBuilder body=new StringBuilder("#EXTM3U\n#EXTINF:-1,");
        body.append(oversized).append("\nhttps://bad.example/live\n");
        for(int i=0;i<500;i++)
            body.append("#EXTINF:-1,tail\nhttps://tail.example/live\n");
        File feed=playlist(body.toString());
        java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        try{
            PlaylistFeedIndex.readPage(feed,0,48,page::add,()->{
                checks.incrementAndGet();return false;
            });
            org.junit.Assert.fail("Expected oversized bounded field failure");
        }catch(java.io.IOException expected){
            org.junit.Assert.assertTrue(expected.getMessage().contains("field exceeds size limit"));
        }
        assertEquals(0,page.size());
        org.junit.Assert.assertTrue("Must abort before parsing hundreds of tail entries",checks.get()<100);
        org.junit.Assert.assertFalse(new File(feed.getAbsolutePath()+".index-data").exists());
        org.junit.Assert.assertFalse(new File(feed.getAbsolutePath()+".index-offsets").exists());
        org.junit.Assert.assertFalse(new File(feed.getAbsolutePath()+".index-data.tmp").exists());
        org.junit.Assert.assertFalse(new File(feed.getAbsolutePath()+".index-offsets.tmp").exists());
        try(FileOutputStream out=new FileOutputStream(feed)){
            out.write("#EXTM3U\n#EXTINF:-1,正常\nhttps://good.example/live\n".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,48,page::add));
        assertEquals("正常",page.get(0).name);
    }

    @Test public void oversizedLineAbortsWithoutPublishingPartialIndex() throws Exception {
        char[] oversized=new char[PlaylistParser.MAX_LINE_CHARS+1];
        java.util.Arrays.fill(oversized,'x');
        StringBuilder body=new StringBuilder("#EXTM3U\n#EXTINF:-1,正常\nhttps://good.example/live\n#EXTINF:-1,");
        body.append(oversized).append("\nhttps://bad.example/live\n");
        for(int i=0;i<500;i++)body.append("#EXTINF:-1,tail\nhttps://tail.example/live\n");
        File feed=playlist(body.toString());
        java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        try{
            PlaylistFeedIndex.readPage(feed,0,48,page::add,()->{
                checks.incrementAndGet();return false;
            });
            org.junit.Assert.fail("Expected oversized line failure");
        }catch(java.io.IOException expected){
            assertEquals("Playlist line exceeds size limit",expected.getMessage());
        }
        assertEquals(0,page.size());
        org.junit.Assert.assertTrue("Must stop before processing tail entries",checks.get()<180);
        for(String suffix:new String[]{".index-data",".index-offsets",".index-data.tmp",".index-offsets.tmp"})
            org.junit.Assert.assertFalse(new File(feed.getAbsolutePath()+suffix).exists());
        try(FileOutputStream out=new FileOutputStream(feed)){
            out.write("#EXTM3U\n#EXTINF:-1,恢复\nhttps://good.example/live\n".getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,48,page::add));
        assertEquals("恢复",page.get(0).name);
    }

    @Test public void correctionAttributeSurvivesIndexedPagingAndOldIndexesRemainReadable() throws Exception {
        File feed=playlist("#EXTM3U\n"
                +"#EXTINF:-1 catchup=\"append\" catchup-correction=\"-4.0\",频道甲\n"
                +"https://a.example/live\n");
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,page::add));
        assertEquals("-4.0",page.get(0).catchupCorrection);
        page.clear();
        assertEquals(1,PlaylistFeedIndex.readExistingPage(feed,0,1,page::add,()->false));
        assertEquals("-4.0",page.get(0).catchupCorrection);
    }

    @Test public void extendedFieldsKeepOriginalRowOrderAndContents() throws Exception {
        char[] name=new char[65536];
        java.util.Arrays.fill(name,'中');
        String large=new String(name);
        File feed=playlist("#EXTM3U\n#EXTINF:-1,"+large+"\nhttps://a.example/live\n"
                +"#EXTINF:-1,乙\nhttps://b.example/live\n");
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,page::add));
        assertEquals(large,page.get(0).name);
        assertEquals(2,PlaylistFeedIndex.indexedEntryCount(feed));
        page.clear();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,1,1,page::add));
        assertEquals("乙",page.get(0).name);
    }

    @Test public void oldIndexFormatRemainsReadableWithoutRebuild() throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,甲\nhttps://a.example/live\n");
        File records=new File(feed.getAbsolutePath()+".index-data");
        File offsets=new File(feed.getAbsolutePath()+".index-offsets");
        try(RandomAccessFile data=new RandomAccessFile(records,"rw");
                RandomAccessFile index=new RandomAccessFile(offsets,"rw")){
            data.writeUTF("旧索引");data.writeUTF("https://a.example/live");
            data.writeUTF("");data.writeUTF("");data.writeUTF("");
            index.writeInt(0x4D545649);index.writeLong(1L);index.writeLong(0L);
        }
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.indexedEntryCount(feed));
        assertEquals(1,PlaylistFeedIndex.readExistingPage(feed,0,1,page::add,()->false));
        assertEquals("旧索引",page.get(0).name);
    }

    @Test public void damagedExtendedLengthRebuildsBeforeEmittingAnyRow() throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,甲\nhttps://a.example/live\n");
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,ignored->{}));
        try(RandomAccessFile data=new RandomAccessFile(new File(feed.getAbsolutePath()+".index-data"),"rw")){
            data.writeInt(Integer.MAX_VALUE);
        }
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,page::add));
        assertEquals("甲",page.get(0).name);
    }

    private File playlist(String value) throws Exception {
        File file = File.createTempFile("mytv-feed-index-", ".m3u");
        file.deleteOnExit();
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(value.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    @Test public void pagesSeekDirectlyAcrossPrimaryAndBackupEntries() throws Exception {
        File feed = playlist("#EXTM3U\n"
                + "#EXTINF:-1 tvg-id=\"CCTV1\" group-title=\"央视\",中央一套\n"
                + "https://primary.example/live.m3u8\n"
                + "#EXTBURL:https://backup.example/live.m3u8\n"
                + "#EXTINF:-1,湖南卫视\nhttps://hunan.example/live.m3u8\n");

        List<PlaylistParser.ChannelSource> first = new ArrayList<>();
        List<PlaylistParser.ChannelSource> second = new ArrayList<>();
        List<PlaylistParser.ChannelSource> third = new ArrayList<>();
        assertEquals(1, PlaylistFeedIndex.readPage(feed, 0, 1, first::add));
        assertEquals(1, PlaylistFeedIndex.readPage(feed, 1, 1, second::add));
        assertEquals(1, PlaylistFeedIndex.readPage(feed, 2, 1, third::add));
        assertEquals(0, PlaylistFeedIndex.readPage(feed, 3, 1, ignored -> { }));

        assertEquals("https://primary.example/live.m3u8", first.get(0).url);
        assertEquals("https://backup.example/live.m3u8", second.get(0).url);
        assertEquals("中央一套", second.get(0).name);
        assertEquals("央视", second.get(0).group);
        assertEquals("CCTV1", second.get(0).tvgId);
        assertEquals("湖南卫视", third.get(0).name);
    }

    @Test public void corruptOffsetAndRecordSidecarsAreRebuiltWithoutPartialEmission() throws Exception {
        File feed = playlist("#EXTM3U\n"
                + "#EXTINF:-1,频道甲\nhttps://a.example/live.m3u8\n"
                + "#EXTINF:-1,频道乙\nhttps://b.example/live.m3u8\n");
        List<PlaylistParser.ChannelSource> initial = new ArrayList<>();
        assertEquals(2, PlaylistFeedIndex.readPage(feed, 0, 2, initial::add));

        File offsets = new File(feed.getAbsolutePath() + ".index-offsets");
        try (RandomAccessFile index = new RandomAccessFile(offsets, "rw")) {
            index.seek(0L);
            index.writeLong(Long.MAX_VALUE);
        }
        List<PlaylistParser.ChannelSource> afterBadOffset = new ArrayList<>();
        assertEquals(1, PlaylistFeedIndex.readPage(feed, 0, 1, afterBadOffset::add));
        assertEquals("频道甲", afterBadOffset.get(0).name);

        File records = new File(feed.getAbsolutePath() + ".index-data");
        try (RandomAccessFile index = new RandomAccessFile(records, "rw")) {
            index.setLength(1L);
        }
        List<PlaylistParser.ChannelSource> afterTruncation = new ArrayList<>();
        assertEquals(2, PlaylistFeedIndex.readPage(feed, 0, 2, afterTruncation::add));
        assertEquals(2, afterTruncation.size());
        assertEquals("频道甲", afterTruncation.get(0).name);
        assertEquals("频道乙", afterTruncation.get(1).name);
    }


    @Test public void alignedOffsetTruncationCannotMasqueradeAsEndOfFeed() throws Exception {
        File feed = playlist("#EXTM3U\n"
                + "#EXTINF:-1,频道甲\nhttps://a.example/live.m3u8\n"
                + "#EXTINF:-1,频道乙\nhttps://b.example/live.m3u8\n");
        List<PlaylistParser.ChannelSource> initial = new ArrayList<>();
        assertEquals(2, PlaylistFeedIndex.readPage(feed, 0, 2, initial::add));

        File offsets = new File(feed.getAbsolutePath() + ".index-offsets");
        // Header stores the true count (2). Keep only one complete offset entry:
        // old indexes could mistake this aligned truncation for a legitimate EOF.
        try (RandomAccessFile index = new RandomAccessFile(offsets, "rw")) {
            index.setLength(20L);
        }
        List<PlaylistParser.ChannelSource> recovered = new ArrayList<>();
        assertEquals(2, PlaylistFeedIndex.readPage(feed, 0, 2, recovered::add));
        assertEquals("频道甲", recovered.get(0).name);
        assertEquals("频道乙", recovered.get(1).name);
    }

    @Test public void repeatedOffsetAcrossPageBoundaryRebuildsInsteadOfRepeatingChannel() throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,甲\nhttps://a.example/live\n"
                +"#EXTINF:-1,乙\nhttps://b.example/live\n");
        assertEquals(2,PlaylistFeedIndex.readPage(feed,0,2,ignored->{}));
        File offsets=new File(feed.getAbsolutePath()+".index-offsets");
        try(RandomAccessFile index=new RandomAccessFile(offsets,"rw")){
            index.seek(20L);index.writeLong(0L);
        }
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,1,1,page::add));
        assertEquals("乙",page.get(0).name);
    }

    @Test public void offsetThatSkipsARecordRebuildsBeforeEmittingPage() throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,甲\nhttps://a.example/live\n"
                +"#EXTINF:-1,乙\nhttps://b.example/live\n"
                +"#EXTINF:-1,丙\nhttps://c.example/live\n");
        assertEquals(3,PlaylistFeedIndex.readPage(feed,0,3,ignored->{}));
        File offsets=new File(feed.getAbsolutePath()+".index-offsets");
        try(RandomAccessFile index=new RandomAccessFile(offsets,"rw")){
            index.seek(28L);long third=index.readLong();
            index.seek(20L);index.writeLong(third);
        }
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,page::add));
        assertEquals("甲",page.get(0).name);
        page.clear();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,1,1,page::add));
        assertEquals("乙",page.get(0).name);
    }

    @Test public void unavailableIndexPathDoesNotDestroyOtherSidecar()throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,甲\nhttps://a.example/live\n");
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,row->{}));
        File records=new File(feed.getPath()+".index-data");
        File offsets=new File(feed.getPath()+".index-offsets");
        byte[] savedRecords=java.nio.file.Files.readAllBytes(records.toPath());
        byte[] savedOffsets=java.nio.file.Files.readAllBytes(offsets.toPath());
        org.junit.Assert.assertTrue(offsets.delete());
        org.junit.Assert.assertTrue(offsets.mkdir());
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        try{
            PlaylistFeedIndex.readPage(feed,0,1,page::add);
            org.junit.Assert.fail("Expected unavailable index path");
        }catch(java.io.IOException expected){
            assertEquals("Playlist index path is not a regular file",expected.getMessage());
        }
        assertEquals(0,page.size());
        org.junit.Assert.assertTrue(offsets.isDirectory());
        org.junit.Assert.assertArrayEquals(savedRecords,java.nio.file.Files.readAllBytes(records.toPath()));
        org.junit.Assert.assertTrue(offsets.delete());
        java.nio.file.Files.write(offsets.toPath(),savedOffsets);
        assertEquals(1,PlaylistFeedIndex.readExistingPage(feed,0,1,page::add,()->false));
        assertEquals("甲",page.get(0).name);
    }

    @Test public void largeIndexFieldCanPauseBeforePageEmissionWithoutRebuild()throws Exception {
        char[] chars=new char[256*1024];
        java.util.Arrays.fill(chars,'x');
        String name=new String(chars);
        File feed=playlist("#EXTM3U\n#EXTINF:-1,"+name+"\nhttps://a.example/live\n");
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,row->{}));
        File records=new File(feed.getPath()+".index-data");
        File offsets=new File(feed.getPath()+".index-offsets");
        byte[] originalRecords=java.nio.file.Files.readAllBytes(records.toPath());
        byte[] originalOffsets=java.nio.file.Files.readAllBytes(offsets.toPath());
        for(boolean existing:new boolean[]{false,true}){
            java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
            List<PlaylistParser.ChannelSource> page=new ArrayList<>();
            java.util.function.BooleanSupplier pause=()->checks.incrementAndGet()>=5;
            try{
                if(existing)PlaylistFeedIndex.readExistingPage(feed,0,1,page::add,pause);
                else PlaylistFeedIndex.readPage(feed,0,1,page::add,pause);
                org.junit.Assert.fail("Expected large-field cancellation");
            }catch(SourceProbeTimePolicy.PausedException expected){}
            assertEquals(0,page.size());
            org.junit.Assert.assertArrayEquals(originalRecords,java.nio.file.Files.readAllBytes(records.toPath()));
            org.junit.Assert.assertArrayEquals(originalOffsets,java.nio.file.Files.readAllBytes(offsets.toPath()));
            assertEquals(1,PlaylistFeedIndex.readExistingPage(feed,0,1,page::add,()->false));
            assertEquals(name,page.get(0).name);
        }
    }

    @Test public void cancelledIndexReadKeepsSidecarsAndEmitsNothing() throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,甲\nhttps://a.example/live\n"
                +"#EXTINF:-1,乙\nhttps://b.example/live\n");
        assertEquals(2,PlaylistFeedIndex.readPage(feed,0,2,ignored->{}));
        File records=new File(feed.getAbsolutePath()+".index-data");
        File offsets=new File(feed.getAbsolutePath()+".index-offsets");
        java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        try{
            PlaylistFeedIndex.readPage(feed,0,2,page::add,()->checks.incrementAndGet()>=2);
            org.junit.Assert.fail("expected pause");
        }catch(SourceProbeTimePolicy.PausedException expected){}
        assertEquals(0,page.size());
        org.junit.Assert.assertTrue(records.isFile()&&offsets.isFile());
        assertEquals(2,PlaylistFeedIndex.readPage(feed,0,2,page::add));
    }

    @Test public void emptyAndExhaustedPagesReturnZeroWithoutSkippingEntries() throws Exception {
        File feed = playlist("#EXTM3U\n"
                + "#EXTINF:-1,频道甲\nhttps://a.example/live.m3u8\n"
                + "#EXTINF:-1,频道乙\nhttps://b.example/live.m3u8\n");
        List<PlaylistParser.ChannelSource> page = new ArrayList<>();
        assertEquals(2, PlaylistFeedIndex.readPage(feed, 0, 10, page::add));
        assertEquals(2, page.size());
        assertEquals(0, PlaylistFeedIndex.readPage(feed, 2, 10, ignored -> { }));
    }

    @Test public void syncedRangeCheckpointRequiresExactBytesAndStrongIdentity() throws Exception {
        java.util.Properties state=PlaylistFeedCache.completedRangeState(8,12,8,"\"etag\"","location");
        assertEquals("8",state.getProperty("length"));
        assertEquals("12",state.getProperty("total"));
        assertEquals("\"etag\"",state.getProperty("etag"));
        assertEquals("location",state.getProperty("location"));
        assertEquals("12",PlaylistFeedCache.completedRangeState(12,12,12,"\"etag\"","location").getProperty("length"));
        for(long invalid:new long[]{7,9}){
            try{
                PlaylistFeedCache.completedRangeState(8,12,invalid,"\"etag\"","location");
                org.junit.Assert.fail("Mismatched synced bytes");
            }catch(java.io.IOException expected){}
        }
        try{
            PlaylistFeedCache.completedRangeState(8,12,8,"W/\"etag\"","location");
            org.junit.Assert.fail("Weak validator");
        }catch(java.io.IOException expected){}
    }

    @Test public void completedRangeCheckpointOutranksNewerPartialAndInvalidFiles() throws Exception {
        File dir=java.nio.file.Files.createTempDirectory("mytv-range-priority").toFile();
        try{
            File[] parts={new File(dir,"complete.range-part"),new File(dir,"partial.range-part"),
                new File(dir,"invalid.range-part")};
            for(int i=0;i<parts.length;i++){
                try(FileOutputStream out=new FileOutputStream(parts[i])){out.write(new byte[4]);}
                parts[i].setLastModified(1000L+i*1000L);
                String prefix=parts[i].getName().replace(".range-part","");
                java.util.Properties state=new java.util.Properties();
                state.setProperty("length","4");
                state.setProperty("total",i==0?"4":"8");
                state.setProperty("etag",i==2?"weak":"\"version\"");
                state.setProperty("location","test-location");
                try(FileOutputStream out=new FileOutputStream(new File(dir,prefix+".range-state"))){
                    state.store(out,null);
                }
            }
            assertEquals(2,PlaylistFeedCache.rangeRetentionPriority(parts[0]));
            assertEquals(1,PlaylistFeedCache.rangeRetentionPriority(parts[1]));
            assertEquals(0,PlaylistFeedCache.rangeRetentionPriority(parts[2]));
            java.io.IOException localFailure=new java.io.IOException("Local publication failed");
            org.junit.Assert.assertTrue(PlaylistFeedCache.shouldDeferRangeFallback(localFailure,parts[0]));
            org.junit.Assert.assertFalse(PlaylistFeedCache.shouldDeferRangeFallback(localFailure,parts[1]));
            org.junit.Assert.assertFalse(PlaylistFeedCache.shouldDeferRangeFallback(localFailure,parts[2]));
            org.junit.Assert.assertTrue(PlaylistFeedCache.shouldDeferRangeFallback(
                new java.net.SocketTimeoutException(),parts[1]));
            org.junit.Assert.assertFalse(PlaylistFeedCache.shouldDeferRangeFallback(localFailure,
                new File(dir,"missing.range-part")));
            PlaylistFeedCache.trimOtherRangeParts(dir,new File(dir,"current.range-part"),8L);
            org.junit.Assert.assertTrue(parts[0].exists());
            org.junit.Assert.assertTrue(parts[1].exists());
            org.junit.Assert.assertFalse(parts[2].exists());
            PlaylistFeedCache.trimOtherRangeParts(dir,new File(dir,"current.range-part"),4L);
            org.junit.Assert.assertTrue(parts[0].exists());
            org.junit.Assert.assertFalse(parts[1].exists());
        }finally{
            File[] files=dir.listFiles();
            if(files!=null)for(File file:files)file.delete();
            dir.delete();
        }
    }

    @Test public void smallRangeCheckpointsSurviveRotationWithinSameByteBudget() throws Exception {
        File dir=java.nio.file.Files.createTempDirectory("mytv-range-budget").toFile();
        try{
            File current=new File(dir,"current.range-part");
            File[] parts=new File[5];
            for(int i=0;i<parts.length;i++){
                parts[i]=new File(dir,"feed"+i+".range-part");
                try(FileOutputStream out=new FileOutputStream(parts[i])){out.write(new byte[4]);}
                parts[i].setLastModified(1000L+i*1000L);
                org.junit.Assert.assertTrue(new File(dir,"feed"+i+".range-state").createNewFile());
            }
            try(FileOutputStream out=new FileOutputStream(current)){out.write(new byte[20]);}
            PlaylistFeedCache.trimOtherRangeParts(dir,current,20L);
            for(File part:parts)org.junit.Assert.assertTrue(part.exists());
            PlaylistFeedCache.trimOtherRangeParts(dir,current,8L);
            for(int i=0;i<parts.length;i++){
                assertEquals(i>=3,parts[i].exists());
                assertEquals(i>=3,new File(dir,"feed"+i+".range-state").exists());
            }
            org.junit.Assert.assertTrue(current.exists());
        }finally{
            File[] files=dir.listFiles();
            if(files!=null)for(File file:files)file.delete();
            dir.delete();
        }
    }

    @Test public void completedInitialDirectoryYieldsCacheToUnfinishedDirectory() throws Exception {
        String[] feeds={"https://example.invalid/one","https://example.invalid/two"};
        java.util.Set<String> all=PlaylistFeedCache.unfinishedInitialCacheNames(
            feeds,java.util.Collections.emptySet());
        java.util.Set<String> pending=PlaylistFeedCache.unfinishedInitialCacheNames(
            feeds,java.util.Collections.singleton(SourceUpdateWorker.initialFeedDoneKey(0)));
        assertEquals(2,all.size());
        assertEquals(1,pending.size());
        all.removeAll(pending);
        File dir=java.nio.file.Files.createTempDirectory("mytv-unfinished-cache").toFile();
        try{
            File completed=new File(dir,all.iterator().next());
            File unfinished=new File(dir,pending.iterator().next());
            File keep=new File(dir,"current.m3u");
            for(File file:new File[]{completed,unfinished,keep})
                try(FileOutputStream out=new FileOutputStream(file)){out.write(new byte[10]);}
            unfinished.setLastModified(1L);
            PlaylistFeedCache.pruneOldEntries(dir,keep,pending,20L);
            org.junit.Assert.assertFalse(completed.exists());
            org.junit.Assert.assertTrue(unfinished.exists());
            org.junit.Assert.assertTrue(keep.exists());
        }finally{
            File[] files=dir.listFiles();
            if(files!=null)for(File file:files)file.delete();
            dir.delete();
        }
    }

    @Test public void initialCachePruningPrefersRetainingCandidatesButKeepsBound() throws Exception {
        File dir=java.nio.file.Files.createTempDirectory("mytv-cache-test").toFile();
        try {
            File first=new File(dir,"initial-old.m3u");
            File current=new File(dir,"initial-current.m3u");
            File routine=new File(dir,"routine.m3u");
            for(File body:new File[]{first,current,routine})
                try(FileOutputStream out=new FileOutputStream(body)){out.write(new byte[10]);}
            File index=new File(first.getPath()+".index-data");
            try(FileOutputStream out=new FileOutputStream(index)){out.write(new byte[10]);}
            java.util.Set<String> preferred=new java.util.HashSet<>(java.util.Arrays.asList(first.getName(),current.getName()));
            PlaylistFeedCache.pruneOldEntries(dir,current,preferred,30L);
            org.junit.Assert.assertFalse(routine.exists());
            org.junit.Assert.assertTrue(first.exists());
            org.junit.Assert.assertTrue(index.exists());
            org.junit.Assert.assertTrue(current.exists());
            PlaylistFeedCache.pruneOldEntries(dir,current,preferred,20L);
            org.junit.Assert.assertTrue(first.exists());
            org.junit.Assert.assertFalse(index.exists());
            org.junit.Assert.assertTrue(current.exists());
            PlaylistFeedCache.pruneOldEntries(dir,current,preferred,10L);
            org.junit.Assert.assertFalse(first.exists());
            org.junit.Assert.assertFalse(index.exists());
            org.junit.Assert.assertTrue(current.exists());
        } finally {
            File[] children=dir.listFiles();
            if(children!=null)for(File child:children)child.delete();
            dir.delete();
        }
    }

    @Test public void pressureEvictsDerivedIndexButPreservesExactAcquiredBody() throws Exception {
        File dir=java.nio.file.Files.createTempDirectory("mytv-index-pressure").toFile();
        try{
            File body=new File(dir,"initial-old.m3u"),current=new File(dir,"initial-current.m3u");
            byte[] bytes="#EXTM3U\n#EXTINF:-1,CCTV-1\nhttps://example.invalid/live\n".getBytes(StandardCharsets.UTF_8);
            try(FileOutputStream out=new FileOutputStream(body)){out.write(bytes);}
            try(FileOutputStream out=new FileOutputStream(current)){out.write(bytes);}
            java.util.Properties metadata=PlaylistFeedCache.recoveredBodyMetadata(body,()->false,true);
            File sidecar=new File(body.getPath()+".properties");
            try(FileOutputStream out=new FileOutputStream(sidecar)){metadata.store(out,"");}
            String version=PlaylistFeedCache.contentVersion(body);
            PlaylistFeedIndex.readInitialPage(body,0,1,row->{},()->false);
            org.junit.Assert.assertTrue(PlaylistFeedIndex.hasCoverageOrder(body));
            long budget=body.length()+current.length()+sidecar.length();
            PlaylistFeedCache.pruneOldEntries(dir,current,
                new java.util.HashSet<>(java.util.Arrays.asList(body.getName(),current.getName())),budget);
            assertEquals(body,PlaylistFeedCache.matchingAcquiredBody(body,version));
            assertEquals(-1,PlaylistFeedIndex.indexedEntryCount(body));
            org.junit.Assert.assertTrue(current.exists());
            assertEquals(1,PlaylistFeedIndex.readInitialPage(body,0,1,row->{},()->false));
            assertEquals(version,PlaylistFeedCache.contentVersion(body));
            org.junit.Assert.assertTrue(PlaylistFeedIndex.hasCoverageOrder(body));
        }finally{
            File[] children=dir.listFiles();
            if(children!=null)for(File child:children)child.delete();
            dir.delete();
        }
    }

    @Test public void evictedBodiesLoseOnlyTemporaryPreparationHints() throws Exception {
        File surviving=playlist("#EXTM3U\n#EXTINF:-1,Test\nhttps://example.invalid/test\n");
        File[] bodies={null,surviving,null,surviving};
        boolean[] completed={false,false,true,false};
        boolean[] prepared={true,true,true,false};
        PlaylistFeedCache.reconcilePreparedBodies(bodies,completed,prepared);
        org.junit.Assert.assertArrayEquals(new boolean[]{false,true,true,false},prepared);
        org.junit.Assert.assertArrayEquals(new boolean[]{false,false,true,false},completed);
        // No acquisition metadata or index is needed to retain a recoverable
        // body hint, and mere presence never upgrades an unprepared feed.
        org.junit.Assert.assertEquals(-1,PlaylistFeedIndex.indexedEntryCount(surviving));
    }

    @Test public void pressureAdmissionKeepsLocallyRepairableBodiesWithoutCertifyingIdentity() throws Exception {
        File body=playlist("#EXTM3U\n#EXTINF:-1,Test\nhttps://example.invalid/live\n");
        java.util.Properties metadata=PlaylistFeedCache.recoveredBodyMetadata(body,()->false,true);
        String version=body.getName()+":"+metadata.getProperty("bodySha256");
        String different=body.getName()+":"+new String(new char[64]).replace('\0','a');
        File sidecar=new File(body.getPath()+".properties");
        assertEquals(-1,PlaylistFeedIndex.indexedEntryCount(body));
        org.junit.Assert.assertArrayEquals(new boolean[]{true,false,false,false},
            PlaylistFeedCache.initialPressureDrainCandidates(new File[]{body,body,body,null},
                new String[]{version,"different.m3u:"+metadata.getProperty("bodySha256"),"",version}));
        org.junit.Assert.assertNull(PlaylistFeedCache.matchingAcquiredBody(body,version));
        try(FileOutputStream out=new FileOutputStream(sidecar)){metadata.store(out,"");}
        org.junit.Assert.assertArrayEquals(new boolean[]{true,false},
            PlaylistFeedCache.initialPressureDrainCandidates(new File[]{body,body},new String[]{version,different}));
        assertEquals(body,PlaylistFeedCache.matchingAcquiredBody(body,version));
        org.junit.Assert.assertTrue(sidecar.delete());
        org.junit.Assert.assertArrayEquals(new boolean[]{true},
            PlaylistFeedCache.initialPressureDrainCandidates(new File[]{body},new String[]{version}));
    }

    @Test public void pressureInventoryReportsReadinessOnlyForExactOrderedBody() throws Exception {
        File body=playlist("#EXTM3U\n#EXTINF:-1,Test\nhttps://example.invalid/live\n");
        java.util.Properties metadata=PlaylistFeedCache.recoveredBodyMetadata(body,()->false,true);
        String version=body.getName()+":"+metadata.getProperty("bodySha256");
        String different=body.getName()+":"+new String(new char[64]).replace('\0','a');
        File sidecar=new File(body.getPath()+".properties");
        try(FileOutputStream out=new FileOutputStream(sidecar)){metadata.store(out,"");}
        boolean[] ready={true,true,true};
        File[] bodies={body,body,null};
        String[] versions={version,different,version};
        PlaylistFeedIndex.readPage(body,0,1,row->{});
        org.junit.Assert.assertArrayEquals(new boolean[]{true,false,false},
            PlaylistFeedCache.initialPressureDrainCandidates(bodies,versions,ready));
        org.junit.Assert.assertArrayEquals(new boolean[3],ready);
        PlaylistFeedIndex.readInitialPage(body,0,1,row->{},()->false);
        org.junit.Assert.assertArrayEquals(new boolean[]{true,false,false},
            PlaylistFeedCache.initialPressureDrainCandidates(bodies,versions,ready));
        org.junit.Assert.assertArrayEquals(new boolean[]{true,false,false},ready);
        org.junit.Assert.assertTrue(sidecar.delete());
        org.junit.Assert.assertArrayEquals(new boolean[]{true,true,false},
            PlaylistFeedCache.initialPressureDrainCandidates(bodies,versions,ready));
        org.junit.Assert.assertArrayEquals(new boolean[3],ready);
    }

    @Test public void acquiredBodyCanRestoreMissingIndexWithoutRemoteDownload() throws Exception {
        File dir=java.nio.file.Files.createTempDirectory("mytv-index-repair").toFile();
        try{
            File body=new File(dir,"initial.m3u");
            byte[] bytes=("#EXTM3U\n#EXTINF:-1,测试频道\nhttps://example.invalid/live\n").getBytes(StandardCharsets.UTF_8);
            try(FileOutputStream out=new FileOutputStream(body)){out.write(bytes);}
            String digest=CatalogueFingerprint.sha256(new String(bytes,StandardCharsets.UTF_8));
            java.util.Properties props=new java.util.Properties();
            props.setProperty("bodySha256",digest);
            props.setProperty("bodyLength",Long.toString(body.length()));
            props.setProperty("bodyModified",Long.toString(body.lastModified()));
            try(FileOutputStream out=new FileOutputStream(body.getPath()+".properties")){props.store(out,"");}
            String version=body.getName()+":"+digest;
            assertEquals(-1,PlaylistFeedIndex.indexedEntryCount(body));
            assertEquals(body,PlaylistFeedCache.matchingAcquiredBody(body,version));
            org.junit.Assert.assertFalse(PlaylistFeedCache.hasAcquiredInitialIndex(body,version));
            org.junit.Assert.assertArrayEquals(new boolean[]{true,false,false,false},
                PlaylistFeedCache.recoverableInitialBodies(
                    new File[]{body,body,body,null},new String[]{version,"old-version","",version}));
            org.junit.Assert.assertNull(PlaylistFeedCache.matchingAcquiredBody(body,"different-version"));
            org.junit.Assert.assertNull(PlaylistFeedCache.matchingAcquiredBody(body,""));
            assertEquals(1,PlaylistFeedIndex.readPage(body,0,1,ignored->{}));
            assertEquals(version,PlaylistFeedCache.contentVersion(body));
            org.junit.Assert.assertTrue(PlaylistFeedCache.hasAcquiredInitialIndex(body,version));
            org.junit.Assert.assertFalse(PlaylistFeedCache.hasAcquiredInitialIndex(body,"old-version"));
            org.junit.Assert.assertFalse(PlaylistFeedCache.hasAcquiredInitialIndex(body,null));
            try(FileOutputStream out=new FileOutputStream(body,true)){out.write(10);}
            org.junit.Assert.assertNull(PlaylistFeedCache.matchingAcquiredBody(body,version));
            org.junit.Assert.assertArrayEquals(new boolean[]{false},
                PlaylistFeedCache.recoverableInitialBodies(new File[]{body},new String[]{version}));
            org.junit.Assert.assertFalse(PlaylistFeedCache.hasAcquiredInitialIndex(body,version));
        }finally{
            File[] children=dir.listFiles();
            if(children!=null)for(File child:children)child.delete();
            dir.delete();
        }
    }

    @Test public void initialIndexPromotesStationsAcrossRawPagesAndPreservesEveryBackup() throws Exception {
        StringBuilder m3u=new StringBuilder("#EXTM3U\n");
        for(int n=0;n<60;n++)m3u.append("#EXTINF:-1,CCTV-1\nhttps://example.invalid/one/").append(n).append("\n");
        m3u.append("#EXTINF:-1,CCTV-2\nhttps://example.invalid/two\n");
        m3u.append("#EXTINF:-1,CCTV-3\nhttps://example.invalid/three\n");
        File feed=playlist(m3u.toString());
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(3,PlaylistFeedIndex.readPage(feed,0,3,page::add));
        assertEquals("CCTV-1",page.get(1).name);
        org.junit.Assert.assertFalse(PlaylistFeedIndex.hasCoverageOrder(feed));
        page.clear();
        assertEquals(3,PlaylistFeedIndex.readInitialPage(feed,0,3,page::add,()->false));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.hasCoverageOrder(feed));
        assertEquals("CCTV-1",page.get(0).name);
        assertEquals("CCTV-2",page.get(1).name);
        assertEquals("CCTV-3",page.get(2).name);
        assertEquals(62,PlaylistFeedIndex.indexedEntryCount(feed));
        page.clear();
        assertEquals(59,PlaylistFeedIndex.readExistingPage(feed,3,100,page::add,()->false));
        for(int n=0;n<59;n++)assertEquals("https://example.invalid/one/"+(n+1),page.get(n).url);
        File offsets=new File(feed.getPath()+".index-offsets");
        try(RandomAccessFile broken=new RandomAccessFile(offsets,"rw")){broken.setLength(5);}
        page.clear();
        assertEquals(2,PlaylistFeedIndex.readInitialPage(feed,1,2,page::add,()->false));
        assertEquals("CCTV-2",page.get(0).name);
        assertEquals("CCTV-3",page.get(1).name);
        assertEquals(62,PlaylistFeedIndex.indexedEntryCount(feed));
    }

    @Test public void existingRawIndexMustWaitForIdleWhenOrderedCheckpointSurvives() throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,CCTV-1\nhttps://example.invalid/one\n"
                +"#EXTINF:-1,CCTV-1\nhttps://example.invalid/backup\n"
                +"#EXTINF:-1,CCTV-2\nhttps://example.invalid/two\n");
        String raw="feed:body-digest";
        String ordered=PlaylistFeedIndex.initialProbeVersion(raw,true);
        PlaylistFeedIndex.readPage(feed,0,1,row->{});
        assertEquals(3,PlaylistFeedIndex.indexedEntryCount(feed));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.requiresIdleCoverageRepair(feed,raw,ordered,0,1));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.requiresIdleCoverageRepair(feed,raw,ordered,1,0));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.requiresIdleCoverageRepair(feed,raw,raw,1,0));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.requiresIdleCoverageRepair(feed,"changed",ordered,1,0));
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(2,PlaylistFeedIndex.readInitialPage(feed,1,2,page::add,()->false));
        assertEquals("CCTV-2",page.get(0).name);
        assertEquals("https://example.invalid/backup",page.get(1).url);
        org.junit.Assert.assertFalse(PlaylistFeedIndex.requiresIdleCoverageRepair(feed,raw,ordered,1,0));
    }

    @Test public void pausedCoverageUpgradeRetainsUsableRawIndex() throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,CCTV-1\nhttps://example.invalid/one\n"
                +"#EXTBURL:https://example.invalid/backup\n"
                +"#EXTINF:-1,CCTV-2\nhttps://example.invalid/two\n");
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(3,PlaylistFeedIndex.readPage(feed,0,3,page::add));
        assertEquals("https://example.invalid/backup",page.get(1).url);
        page.clear();
        java.util.concurrent.atomic.AtomicInteger checks=new java.util.concurrent.atomic.AtomicInteger();
        try {
            PlaylistFeedIndex.readInitialPage(feed,0,3,page::add,()->checks.incrementAndGet()>=2);
            org.junit.Assert.fail("Expected coverage build pause");
        } catch(SourceProbeTimePolicy.PausedException expected) {}
        assertEquals(0,page.size());
        assertEquals(3,PlaylistFeedIndex.indexedEntryCount(feed));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.hasCoverageOrder(feed));
        org.junit.Assert.assertFalse(new File(feed.getPath()+".index-data.tmp").exists());
        org.junit.Assert.assertFalse(new File(feed.getPath()+".index-offsets.tmp").exists());
        assertEquals(3,PlaylistFeedIndex.readExistingPage(feed,0,3,page::add,()->false));
        assertEquals("https://example.invalid/backup",page.get(1).url);
        page.clear();
        assertEquals(3,PlaylistFeedIndex.readInitialPage(feed,0,3,page::add,()->false));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.hasCoverageOrder(feed));
        assertEquals("CCTV-2",page.get(1).name);
        assertEquals("https://example.invalid/backup",page.get(2).url);
    }

    @Test public void startedRawOrderIsKeptOnlyForExactBody(){
        String raw="feed:body-digest";
        String ordered=PlaylistFeedIndex.initialProbeVersion(raw,true);
        org.junit.Assert.assertFalse(PlaylistFeedIndex.preferCoverageOrder(raw,raw,48,0));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.preferCoverageOrder(raw,raw,0,3));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.preferCoverageOrder(raw,raw,0,0));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.preferCoverageOrder(raw,ordered,48,3));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.preferCoverageOrder(raw,"old-body",48,3));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.preferCoverageOrder(raw,"",0,3));
    }

    @Test public void viewingRecoveryMustNotDowngradeStartedCoverageOrder(){
        String raw="feed:body-digest";
        String ordered=PlaylistFeedIndex.initialProbeVersion(raw,true);
        org.junit.Assert.assertTrue(PlaylistFeedIndex.needsCoverageRecovery(raw,ordered,48,0));
        org.junit.Assert.assertTrue(PlaylistFeedIndex.needsCoverageRecovery(raw,ordered,0,3));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.needsCoverageRecovery(raw,ordered,0,0));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.needsCoverageRecovery(raw,raw,48,3));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.needsCoverageRecovery("changed",ordered,48,3));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.needsCoverageRecovery("",ordered,48,3));
    }

    @Test public void orderedProbeVersionCannotResumeLegacyRawPosition(){
        String raw="feed:body-digest";
        String ordered=PlaylistFeedIndex.initialProbeVersion(raw,true);
        assertEquals(raw,PlaylistFeedIndex.initialProbeVersion(raw,false));
        assertEquals(0,DiscoveryBatchPolicy.cursorForVersion(48,raw,ordered));
        assertEquals(48,DiscoveryBatchPolicy.cursorForVersion(48,ordered,ordered));
        assertEquals(0,DiscoveryBatchPolicy.cursorForVersion(48,ordered,raw));
    }
    @Test public void reusedCoverageIndexRepairsInSameOrderAndRawReplacementResetsCursor()throws Exception {
        File feed=playlist("#EXTM3U\n#EXTINF:-1,CCTV-1\nhttps://example.invalid/one\n"
                +"#EXTINF:-1,CCTV-1\nhttps://example.invalid/backup\n"
                +"#EXTINF:-1,CCTV-2\nhttps://example.invalid/two\n");
        PlaylistFeedIndex.readInitialPage(feed,0,1,row->{},()->false);
        String body="body-digest";
        String saved=PlaylistFeedIndex.initialProbeVersion(body,PlaylistFeedIndex.hasCoverageOrder(feed));
        File records=new File(feed.getPath()+".index-data");
        try(RandomAccessFile broken=new RandomAccessFile(records,"rw")){broken.setLength(1);}
        boolean coverage=PlaylistFeedIndex.hasCoverageOrder(feed);
        org.junit.Assert.assertTrue(coverage);
        int cursor=DiscoveryBatchPolicy.cursorForVersion(1,saved,
            PlaylistFeedIndex.initialProbeVersion(body,coverage));
        assertEquals(1,cursor);
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.readInitialPage(feed,cursor,1,page::add,()->false));
        assertEquals("CCTV-2",page.get(0).name);
        org.junit.Assert.assertTrue(new File(feed.getPath()+".index-offsets").delete());
        org.junit.Assert.assertTrue(records.delete());
        PlaylistFeedIndex.readPage(feed,0,1,row->{});
        assertEquals(0,DiscoveryBatchPolicy.cursorForVersion(1,saved,
            PlaylistFeedIndex.initialProbeVersion(body,PlaylistFeedIndex.hasCoverageOrder(feed))));
    }

    @Test public void ordinaryReadRepairsRecognizedCoverageOrderWithoutDowngrade()throws Exception{
        File feed=playlist("#EXTM3U\n#EXTINF:-1,CCTV-1\nhttps://example.invalid/one\n"
                +"#EXTINF:-1,CCTV-1\nhttps://example.invalid/backup\n"
                +"#EXTINF:-1,CCTV-2\nhttps://example.invalid/two\n");
        PlaylistFeedIndex.readInitialPage(feed,0,1,row->{},()->false);
        assertEquals(3,PlaylistFeedIndex.indexedEntryCount(feed));
        File records=new File(feed.getPath()+".index-data");
        try(RandomAccessFile broken=new RandomAccessFile(records,"rw")){broken.setLength(1);}
        org.junit.Assert.assertTrue(PlaylistFeedIndex.hasCoverageOrder(feed));
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,1,1,page::add));
        assertEquals("CCTV-2",page.get(0).name);
        org.junit.Assert.assertTrue(PlaylistFeedIndex.hasCoverageOrder(feed));
        assertEquals(3,PlaylistFeedIndex.indexedEntryCount(feed));
    }

    @Test public void nonemptyRecordsCannotBeCertifiedByZeroCountHeader()throws Exception{
        File feed=playlist("#EXTM3U\n#EXTINF:-1,CCTV-1\nhttps://example.invalid/one\n");
        PlaylistFeedIndex.readPage(feed,0,1,row->{});
        try(RandomAccessFile offsets=new RandomAccessFile(feed.getPath()+".index-offsets","rw")){
            offsets.seek(4L);offsets.writeLong(0L);offsets.setLength(12L);
        }
        assertEquals(-1,PlaylistFeedIndex.indexedEntryCount(feed));
        org.junit.Assert.assertFalse(PlaylistFeedIndex.hasCoverageOrder(feed));
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        try{
            PlaylistFeedIndex.readExistingPage(feed,0,1,page::add,()->false);
            org.junit.Assert.fail("Expected invalid header");
        }catch(java.io.IOException expected){}
        org.junit.Assert.assertTrue(page.isEmpty());
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,page::add));
    }

    @Test public void replayAttributesSurviveRandomAccessIndexPages() throws Exception {
        File feed=playlist("#EXTM3U\n"
                +"#EXTINF:-1 tvg-id=\"c1\" catchup=\"append\" catchup-source=\"?utc={utc}&lutc={lutc}\" catchup-days=\"7\",频道一\n"
                +"https://one.example/live\n"
                +"#EXTINF:-1,频道二\nhttps://two.example/live\n");
        List<PlaylistParser.ChannelSource> page=new ArrayList<>();
        assertEquals(1,PlaylistFeedIndex.readPage(feed,0,1,page::add));
        assertEquals("append",page.get(0).catchup);
        assertEquals("?utc={utc}&lutc={lutc}",page.get(0).catchupSource);
        assertEquals("7",page.get(0).catchupDays);
        page.clear();
        assertEquals(1,PlaylistFeedIndex.readExistingPage(feed,0,1,page::add,()->false));
        assertEquals("append",page.get(0).catchup);
        assertEquals("7",page.get(0).catchupDays);
        page.clear();
        assertEquals(1,PlaylistFeedIndex.readExistingPage(feed,1,1,page::add,()->false));
        assertEquals("",page.get(0).catchup);
    }


    @Test public void readsHttpsXmltvUrlFromXOrLegacyM3uHeader() throws Exception {
        File xTvg=playlist("#EXTM3U x-tvg-url=\"https://epg.example/guide.xml?token=a&b=c\"\n"
                + "#EXTINF:-1,CCTV-1\nhttps://live.example/cctv1\n");
        assertEquals("https://epg.example/guide.xml?token=a&b=c",PlaylistFeedIndex.readEpgUrl(xTvg));

        File legacy=playlist("#EXTM3U url-tvg=\"https://epg.example/legacy.xml\"\n"
                + "#EXTINF:-1,CCTV-2\nhttps://live.example/cctv2\n");
        assertEquals("https://epg.example/legacy.xml",PlaylistFeedIndex.readEpgUrl(legacy));

        File compressed=playlist("#EXTM3U x-tvg-url=\"https://epg.example/guide.xml.gz\"\n");
        assertEquals("https://epg.example/guide.xml.gz",PlaylistFeedIndex.readEpgUrl(compressed));
    }

    @Test public void readsEveryValidHttpsXmltvMirrorInHeaderOrder() throws Exception {
        File mirrors=playlist("#EXTM3U x-tvg-url=\"http://insecure.example/a.xml,"
                + "https://epg.example/first.xml.gz,https://user:pass@bad.example/guide.xml,"
                + "https://epg.example/second.xml\"\\n");
        assertEquals(java.util.Arrays.asList(
                "https://epg.example/first.xml.gz",
                "https://epg.example/second.xml"),
                PlaylistFeedIndex.readEpgUrls(mirrors));
        assertEquals("https://epg.example/first.xml.gz",PlaylistFeedIndex.readEpgUrl(mirrors));
    }

    @Test public void rejectsInsecureAndCredentialedEpgHeaders() throws Exception {
        assertEquals("",PlaylistFeedIndex.readEpgUrl(playlist(
                "#EXTM3U x-tvg-url=\"http://epg.example/guide.xml\"\n")));
        assertEquals("",PlaylistFeedIndex.readEpgUrl(playlist(
                "#EXTM3U x-tvg-url=\"https://user:pass@epg.example/guide.xml\"\n")));
    }
}
