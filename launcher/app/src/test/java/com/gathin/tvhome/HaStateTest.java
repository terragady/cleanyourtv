package com.gathin.tvhome;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class HaStateTest {

    @Test
    public void parsesWasteSensorAttributes() throws Exception {
        JSONObject obj = new JSONObject("{"
                + "\"entity_id\":\"sensor.next_waste_pickup\","
                + "\"state\":\"2027-01-05\","
                + "\"attributes\":{\"days_left\":1,\"fractions\":[{\"name\":\"Mat- og Restavfall\"},{\"name\":\"Papir\"}]}"
                + "}");
        HaState s = HaState.fromJson(obj);
        assertNotNull(s);
        assertTrue(s.available);
        assertEquals(1, s.daysLeft);
        assertEquals(2, s.fractions.size());
        assertEquals("Mat- og Restavfall", s.fractions.get(0));
    }

    @Test
    public void parsesLightBrightnessPercent() throws Exception {
        HaState on = HaState.fromJson(new JSONObject("{\"entity_id\":\"light.a\",\"state\":\"on\",\"attributes\":{\"brightness\":128}}"));
        assertNotNull(on);
        assertEquals(50, on.brightnessPercent());

        HaState off = HaState.fromJson(new JSONObject("{\"entity_id\":\"light.a\",\"state\":\"off\",\"attributes\":{\"brightness\":null}}"));
        assertNotNull(off);
        assertEquals(0, off.brightnessPercent());
    }

    @Test
    public void parsesClimateAndMediaPlayer() throws Exception {
        HaState c = HaState.fromJson(new JSONObject("{"
                + "\"entity_id\":\"climate.mitsubishi_heat_pump\","
                + "\"state\":\"heat\","
                + "\"attributes\":{\"current_temperature\":23.0,\"temperature\":22.0,\"min_temp\":16,\"max_temp\":31,\"hvac_action\":\"heating\",\"hvac_modes\":[\"heat\",\"cool\",\"off\"]}"
                + "}"));
        assertNotNull(c);
        assertEquals(23.0, c.currentTemp, 0.01);
        assertEquals(22.0, c.targetTemp, 0.01);
        assertEquals(3, c.hvacModes.size());

        HaState m = HaState.fromJson(new JSONObject("{\"entity_id\":\"media_player.malypinell\",\"state\":\"playing\",\"attributes\":{}}"));
        assertNotNull(m);
        assertTrue(m.isPlaying());

        HaState u = HaState.fromJson(new JSONObject("{\"entity_id\":\"sensor.x\",\"state\":\"unavailable\",\"attributes\":{}}"));
        assertNotNull(u);
        assertFalse(u.available);
    }
}
