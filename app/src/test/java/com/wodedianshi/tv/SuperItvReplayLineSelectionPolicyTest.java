package com.wodedianshi.tv;

import com.wodedianshi.tv.db.ReplayLineEntity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class SuperItvReplayLineSelectionPolicyTest {
    @Test public void preferredPoolComesFirstAndFallbackFillsFortyMoreUniqueRoutes() {
        List<ReplayLineEntity> preferred = new ArrayList<>();
        List<ReplayLineEntity> fallback = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            preferred.add(line("preferred-" + i, "telecom", 10 - i));
        }
        fallback.add(preferred.get(0));
        for (int i = 0; i < 50; i++) {
            fallback.add(line("fallback-" + i, "other", 50 - i));
        }

        List<ReplayLineEntity> result =
                SuperItvReplayLineSelectionPolicy.merge(preferred, fallback);

        assertEquals(50, result.size());
        assertEquals("preferred-0", result.get(0).src.substring(
                "https://replay.invalid/".length()));
        assertEquals("fallback-0", result.get(10).src.substring(
                "https://replay.invalid/".length()));
        assertEquals("fallback-39", result.get(49).src.substring(
                "https://replay.invalid/".length()));
    }

    @Test public void invalidAndDuplicateRowsAreSkippedWithoutChangingInput() {
        ReplayLineEntity valid = line("same", "cdn", 9);
        List<ReplayLineEntity> input = new ArrayList<>();
        input.add(null);
        input.add(new ReplayLineEntity("CCTV-1", "", "", 0, "", "", "", "", 0, ""));
        input.add(valid);
        input.add(valid);

        List<ReplayLineEntity> result =
                SuperItvReplayLineSelectionPolicy.merge(input, Collections.emptyList());

        assertEquals(1, result.size());
        assertEquals(4, input.size());
    }

    private static ReplayLineEntity line(String name, String isp, int score) {
        return new ReplayLineEntity("CCTV-1", "https://replay.invalid/" + name,
                isp, 8000, "1080P", "h264", "aac", "", score, "ready");
    }
}
