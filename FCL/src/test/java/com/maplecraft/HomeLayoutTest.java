package com.maplecraft;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.*;

public class HomeLayoutTest {
    @Test public void defaultShowsAllTilesInGroupsWithoutPinnedSection() {
        List<HomeLayout.Section> s = HomeLayout.arrange(Collections.emptyList(), Collections.emptySet());
        assertEquals(Arrays.asList("游戏与资源", "联机", "操控与设备"),
                Arrays.asList(s.get(0).title, s.get(1).title, s.get(2).title));
        int count = 0;
        for (HomeLayout.Section x : s) count += x.tiles.size();
        assertEquals(HomeLayout.TILES.size(), count);
    }

    @Test public void pinnedComeFirstInPinOrderAndLeaveTheirGroup() {
        List<HomeLayout.Section> s = HomeLayout.arrange(Arrays.asList("room", "friends", "nope", "room"), Collections.emptySet());
        assertEquals(HomeLayout.GROUP_PINNED, s.get(0).title);
        assertEquals("room", s.get(0).tiles.get(0).id);
        assertEquals("friends", s.get(0).tiles.get(1).id);
        assertEquals(2, s.get(0).tiles.size());
        for (HomeLayout.Section x : s.subList(1, s.size()))
            for (HomeLayout.Tile t : x.tiles) assertFalse(t.id.equals("room") || t.id.equals("friends"));
    }

    @Test public void hiddenTilesAndEmptyGroupsDisappear() {
        List<HomeLayout.Section> s = HomeLayout.arrange(Collections.singletonList("downloads"),
                new HashSet<>(Arrays.asList("downloads", "packs", "account")));
        assertNotEquals(HomeLayout.GROUP_PINNED, s.get(0).title);
        for (HomeLayout.Section x : s) assertNotEquals("游戏与资源", x.title);
    }

    @Test public void storedListsIgnoreUnknownAndDuplicates() {
        assertEquals(Arrays.asList("room", "guide"), HomeLayout.parseList(" room,,bogus,guide,room "));
        assertTrue(HomeLayout.parseList(null).isEmpty());
        assertEquals("room,guide", HomeLayout.join(HomeLayout.parseList("room,guide")));
    }

    @Test public void pinToggleAndMove() {
        List<String> p = HomeLayout.togglePin(Collections.emptyList(), "room");
        p = HomeLayout.togglePin(p, "friends");
        assertEquals(Arrays.asList("room", "friends"), p);
        assertEquals(Arrays.asList("friends", "room"), HomeLayout.move(p, "friends", -1));
        assertEquals(p, HomeLayout.move(p, "room", -1));
        assertEquals(p, HomeLayout.move(p, "friends", 1));
        assertEquals(Collections.singletonList("friends"), HomeLayout.togglePin(p, "room"));
    }

    @Test public void columnsAndAccents() {
        assertEquals(1, HomeLayout.columns("list", 900));
        assertEquals(2, HomeLayout.columns("auto", 360));
        assertEquals(3, HomeLayout.columns("auto", 680));
        assertEquals(1, HomeLayout.columns("auto", 280));
        assertEquals(0xff7c83f7, HomeLayout.accent("unknown"));
        assertEquals(0xff8cc4e8, HomeLayout.accent("湖蓝"));
    }
}
