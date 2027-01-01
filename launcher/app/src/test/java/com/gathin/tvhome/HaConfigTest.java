package com.gathin.tvhome;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class HaConfigTest {

    @Test
    public void acceptsOnlyPrivateLanHosts() {
        assertTrue(HaConfig.isLanHost("192.168.50.10"));
        assertTrue(HaConfig.isLanHost("10.0.2.2"));
        assertTrue(HaConfig.isLanHost("172.16.0.5"));
        assertTrue(HaConfig.isLanHost("172.31.255.1"));
        assertTrue(HaConfig.isLanHost("127.0.0.1"));
        assertTrue(HaConfig.isLanHost("localhost"));
        assertTrue(HaConfig.isLanHost("homeassistant.local"));

        assertFalse(HaConfig.isLanHost("8.8.8.8"));
        assertFalse(HaConfig.isLanHost("172.15.0.1"));
        assertFalse(HaConfig.isLanHost("172.32.0.1"));
        assertFalse(HaConfig.isLanHost("192.169.1.1"));
        assertFalse(HaConfig.isLanHost("example.com"));
        assertFalse(HaConfig.isLanHost("my.nabu.casa"));
        assertFalse(HaConfig.isLanHost(""));
        assertFalse(HaConfig.isLanHost(null));
    }

    @Test
    public void convertsLanUrlToWebSocketAndRejectsPublic() {
        assertEquals("ws://192.168.50.10:8123/api/websocket",
                HaConfig.toLanWebSocketUrl("http://192.168.50.10:8123/"));
        assertEquals("wss://homeassistant.local:8123/api/websocket",
                HaConfig.toLanWebSocketUrl("https://homeassistant.local:8123"));
        assertNull(HaConfig.toLanWebSocketUrl("https://example.com:8123"));
        assertNull(HaConfig.toLanWebSocketUrl("ftp://192.168.1.2"));
    }

    @Test
    public void parsesValidConfigAndBuildsWatchedSet() {
        String json = "{"
                + "\"url\":\"http://192.168.50.10:8123\","
                + "\"token\":\"tok123\","
                + "\"sensors\":[{\"entity\":\"sensor.outside\",\"label\":\"Outside\"}],"
                + "\"waste_entity\":\"sensor.next_waste_pickup\","
                + "\"alerts\":["
                + "  {\"entity\":\"binary_sensor.front_door_door\",\"label\":\"Front door open\"},"
                + "  {\"entity\":\"lock.front_door\",\"label\":\"Front door unlocked\"}"
                + "],"
                + "\"radios\":[\"media_player.malypinell\",\"media_player.pinell_supersound_202\"],"
                + "\"controls\":["
                + "  {\"type\":\"action\",\"label\":\"Noc\",\"entity\":\"button.noc\"},"
                + "  {\"type\":\"light\",\"label\":\"Spotlights\",\"entity\":\"light.dimmer\"},"
                + "  {\"type\":\"climate\",\"label\":\"Mill\",\"entity\":\"climate.mill\",\"step\":0.5,\"modes\":[\"heat\",\"auto\",\"off\"]}"
                + "]}";
        HaConfig cfg = HaConfig.parse(json);
        assertNotNull(cfg);
        assertEquals("ws://192.168.50.10:8123/api/websocket", cfg.wsUrl);
        assertEquals(1, cfg.sensors.size());
        assertEquals(2, cfg.alerts.size());
        assertEquals("on", cfg.alerts.get(0).when);
        assertTrue(cfg.alerts.get(0).urgent);
        assertEquals("unlocked", cfg.alerts.get(1).when);
        assertFalse(cfg.alerts.get(1).urgent);
        assertEquals(3, cfg.controls.size());
        assertEquals(0.5, cfg.controls.get(2).step, 0.001);
        assertEquals(3, cfg.controls.get(2).modes.size());
        assertEquals(9, cfg.watchedEntities.size());
        assertTrue(cfg.watchedEntities.contains("sensor.next_waste_pickup"));
        assertTrue(cfg.watchedEntities.contains("lock.front_door"));
    }

    @Test
    public void rejectsMissingTokenOrPublicUrl() {
        assertNull(HaConfig.parse("{\"url\":\"http://192.168.50.10:8123\",\"token\":\"\",\"sensors\":[{\"entity\":\"sensor.a\"}]}"));
        assertNull(HaConfig.parse("{\"url\":\"https://example.com\",\"token\":\"abc\",\"sensors\":[{\"entity\":\"sensor.a\"}]}"));
        assertNull(HaConfig.parse("not json"));
    }
}
