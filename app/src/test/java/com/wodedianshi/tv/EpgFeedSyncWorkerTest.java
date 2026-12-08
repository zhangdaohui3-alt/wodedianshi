package com.wodedianshi.tv;

import com.wodedianshi.domain.epg.XmlTvProgrammeParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public class EpgFeedSyncWorkerTest {
    private byte[] gzip(String xml) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(xml.getBytes(StandardCharsets.UTF_8));
        }
        return output.toByteArray();
    }

    @Test public void decodesGzipXmltvAdvertisedByPlaylistUrl() throws Exception {
        String xml = "<tv><programme start=\"20261208010000 +0000\" "
                + "stop=\"20261208020000 +0000\" channel=\"cctv1\">"
                + "<title lang=\"zh\">新闻联播</title></programme></tv>";
        try (InputStream decoded = EpgFeedSyncWorker.decodeXmlTvStream(
                new ByteArrayInputStream(gzip(xml)),
                "https://epg.example/guide.xml.gz", "application/octet-stream", "identity")) {
            List<XmlTvProgrammeParser.Programme> programmes =
                    XmlTvProgrammeParser.parse(decoded, 10);
            assertEquals(1, programmes.size());
            assertEquals("新闻联播", programmes.get(0).title);
        }
    }

    @Test public void decodesGzipWhenServerMarksContentEncoding() throws Exception {
        String xml = "<tv><programme start=\"20261208010000 +0000\" "
                + "stop=\"20261208020000 +0000\" channel=\"cctv1\">"
                + "<title>新闻</title></programme></tv>";
        try (InputStream decoded = EpgFeedSyncWorker.decodeXmlTvStream(
                new ByteArrayInputStream(gzip(xml)),
                "https://epg.example/guide.xml", "application/xml", "gzip")) {
            assertEquals(1, XmlTvProgrammeParser.parse(decoded, 10).size());
        }
    }
}
