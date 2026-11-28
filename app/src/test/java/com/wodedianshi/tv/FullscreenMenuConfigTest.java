package com.wodedianshi.tv;

import org.junit.Test;
import static org.junit.Assert.*;

public class FullscreenMenuConfigTest {
    @Test public void playbackMenuOnlyShowsItsOwnCategoriesInSavedOrder() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        assertTrue(config.addCategory("custom", "常用"));
        assertTrue(config.moveCategory("custom", 0));
        assertEquals(4, config.getPlaybackCategories(false).size());
        assertEquals("custom", config.getPlaybackCategories(false).get(0).id);
        assertFalse(config.getPlaybackCategories(false).stream().anyMatch(c -> c.id.equals("vod")));
        assertEquals(1, config.getPlaybackCategories(true).size());
        assertEquals("vod", config.getPlaybackCategories(true).get(0).id);
    }

    @Test public void menuModelRejectsCrossModeActionsOnEditAndDecode() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        assertTrue(config.removeItem("live", "favorite"));
        assertTrue(config.removeItem("vod", "vod_controls"));
        assertFalse(config.addItem("vod", "favorite", "收藏"));
        assertFalse(config.addItem("live", "vod_controls", "播放控制"));
        assertTrue(config.addItem("live", "favorite", "收藏"));
        assertTrue(config.addItem("vod", "vod_controls", "播放控制"));
        String wrongMode = "MYTV_FULLSCREEN_MENU_V1\nC\tlive\tLive\nI\tvod_controls\tControls\nE\n";
        assertEquals(FullscreenMenuConfig.defaults().encode(),
                FullscreenMenuConfig.decode(wrongMode).encode());
    }

    @Test public void defaultsAreTwoColumnAndHaveStableActions() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        assertTrue(config.getCategories().size() >= 2);
        assertEquals("favorite", config.findCategory("live").getItems().get(0).id);
    }

    @Test public void newDefaultsIncludeRefreshButSavedRemovalIsRespected(){
        FullscreenMenuConfig config=FullscreenMenuConfig.defaults();
        assertTrue(config.findCategory("live").getItems().stream().anyMatch(i->i.id.equals("refresh_channel")));
        assertTrue(config.removeItem("live","refresh_channel"));
        assertTrue(config.renameCategory("live","常用"));
        FullscreenMenuConfig restored=FullscreenMenuConfig.decode(config.encode());
        assertEquals("常用",restored.findCategory("live").title);
        assertFalse(restored.findCategory("live").getItems().stream().anyMatch(i->i.id.equals("refresh_channel")));
    }

    @Test public void addRemoveRenameAndReorderCategories() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        assertTrue(config.addCategory("custom", "我的快捷项"));
        assertTrue(config.renameCategory("custom", "常用功能"));
        assertTrue(config.moveCategory("custom", 0));
        assertEquals("custom", config.getCategories().get(0).id);
        assertTrue(config.removeCategory("custom"));
        assertFalse(config.removeCategory("missing"));
    }

    @Test public void addRemoveRenameAndReorderItems() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        assertTrue(config.addItem("live", "diagnostics", "播放诊断"));
        assertTrue(config.renameItem("live", "diagnostics", "诊断信息"));
        assertTrue(config.moveItem("live", "diagnostics", 0));
        assertEquals("diagnostics", config.findCategory("live").getItems().get(0).id);
        assertTrue(config.removeItem("live", "diagnostics"));
    }

    @Test public void rejectsDuplicateIdsAndInvalidLimits() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        assertFalse(config.addCategory("live", "重复"));
        assertFalse(config.addItem("live", "favorite", "重复"));
        assertFalse(config.addItem("missing", "x", "无效"));
        assertFalse(config.renameCategory("live", "  "));
    }

    @Test public void duplicateIdsAreCheckedAfterTrimming() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        assertFalse(config.addCategory(" live ", "重复"));
        assertFalse(config.addItem("manage", " favorite ", "重复"));
        assertTrue(config.addCategory(" custom ", " 自定义 "));
        assertTrue(config.addItem("custom", " custom_action ", " 操作 "));
        assertEquals(config.encode(), FullscreenMenuConfig.decode(config.encode()).encode());
    }

    @Test public void malformedRecordsUseDefaultsRatherThanPartialOrEmptyMenu() {
        String header = "MYTV_FULLSCREEN_MENU_V1\n";
        String defaults = FullscreenMenuConfig.defaults().encode();
        assertEquals(defaults, FullscreenMenuConfig.decode(header + "E\n").encode());
        assertEquals(defaults, FullscreenMenuConfig.decode(header
                + "C\tx\tX\nI\ta\tA\nI\t+a+\tB\nE\n").encode());
        assertEquals(defaults, FullscreenMenuConfig.decode(header
                + "C\tx\tX\nE\nC\t+x+\tY\nE\n").encode());
    }

    @Test public void roundTripPreservesOrderAndChineseLabels() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        config.addCategory("custom", "我的菜单");
        config.addItem("custom", "my_action", "切换当前备用源");
        config.moveCategory("custom", 1);
        FullscreenMenuConfig restored = FullscreenMenuConfig.decode(config.encode());
        assertEquals("custom", restored.getCategories().get(1).id);
        assertEquals("我的菜单", restored.getCategories().get(1).title);
        assertEquals("切换当前备用源",
                restored.findCategory("custom").getItems().get(0).title);
    }

    @Test public void explicitlyEmptyMenuSurvivesRoundTrip() {
        FullscreenMenuConfig config = FullscreenMenuConfig.defaults();
        for (String id : new String[]{"live", "picture", "manage", "vod"}) {
            assertTrue(config.removeCategory(id));
        }
        assertTrue(FullscreenMenuConfig.decode(config.encode()).getCategories().isEmpty());
    }

    @Test public void malformedOrUnknownVersionFallsBackToDefaults() {
        assertEquals("live", FullscreenMenuConfig.decode("bad").getCategories().get(0).id);
        assertEquals("live", FullscreenMenuConfig.decode(
                "MYTV_FULLSCREEN_MENU_V1\nC\tbroken").getCategories().get(0).id);
    }
}
