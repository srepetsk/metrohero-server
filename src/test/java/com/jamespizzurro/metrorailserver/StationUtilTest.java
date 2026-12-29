package com.jamespizzurro.metrorailserver;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class StationUtilTest {

    @Test
    void getStationCodesFromText_cleanMatchesSingleAndTransferStations() {
        assertArrayEquals(new String[]{"A03"}, StationUtil.getStationCodesFromText("dupont circle", true));
        assertArrayEquals(new String[]{"C11"}, StationUtil.getStationCodesFromText("potomac yard", true));
        assertArrayEquals(new String[]{"C01", "A01"}, StationUtil.getStationCodesFromText("metro center", true));
        assertArrayEquals(new String[]{"B06", "E06"}, StationUtil.getStationCodesFromText("fort totten", true));
    }

    @Test
    void getStationCodesFromText_cleanReturnsNullForUnrelatedText() {
        assertNull(StationUtil.getStationCodesFromText("zzzzzzzzzz", true));
    }

    @Test
    void getStationCodesFromText_uncleanHandlesHashtagsAndTrailingWords() {
        assertArrayEquals(new String[]{"B08"}, StationUtil.getStationCodesFromText("#SilverSpring station is busy", false));
        assertArrayEquals(new String[]{"C03"}, StationUtil.getStationCodesFromText("Farragut West platform crowded", false));
    }

    @Test
    void getStationCodesFromText_uncleanRequiresExactMatchForShortSingleWordNames() {
        assertArrayEquals(new String[]{"B35"}, StationUtil.getStationCodesFromText("NoMa delay", false));
        assertArrayEquals(new String[]{"C10"}, StationUtil.getStationCodesFromText("DCA inbound", false));
        assertNull(StationUtil.getStationCodesFromText("NoMo delay", false));
    }

    @Test
    void getStationCodesFromText_uncleanHandlesDashesAndMismatchedInitials() {
        assertArrayEquals(new String[]{"J03"}, StationUtil.getStationCodesFromText("Franconia-Springfield outbound", false));
        assertNull(StationUtil.getStationCodesFromText("Xupont Circle", false));
    }

    @Test
    void getStationNameAndOptimalStationName() {
        assertEquals("Potomac Yard", StationUtil.getStationName("C11"));
        assertEquals("Gallery Place", StationUtil.getStationName("B01"));
        assertEquals("Gallery Place", StationUtil.getStationName("F01"));
        assertNull(StationUtil.getStationName("ZZZ"));

        assertEquals("Gallery", StationUtil.getOptimalStationName("B01", 8));
        assertNull(StationUtil.getOptimalStationName("B01", 3));
        assertNull(StationUtil.getOptimalStationName("B01", 0));
        assertNull(StationUtil.getOptimalStationName("B01", -1));
        assertNull(StationUtil.getOptimalStationName("ZZZ", 20));
    }

    @Test
    void getStationAbbreviation() {
        assertEquals("PoYd", StationUtil.getStationAbbreviation("C11"));
        assertEquals("MetC", StationUtil.getStationAbbreviation("C01"));
        assertNull(StationUtil.getStationAbbreviation("ZZZ"));
        assertNull(StationUtil.getStationAbbreviation(null));
    }

    @ParameterizedTest
    @CsvSource({
            "RD, 1, Eastbound",
            "RD, 2, Westbound",
            "OR, 1, Eastbound",
            "OR, 2, Westbound",
            "SV, 1, Eastbound",
            "SV, 2, Westbound",
            "BL, 1, Eastbound",
            "BL, 2, Westbound",
            "YL, 1, Northbound",
            "YL, 2, Southbound",
            "GR, 1, Northbound",
            "GR, 2, Southbound"
    })
    void getDirectionName_validLinesAndDirections(String lineCode, int directionNumber, String expected) {
        assertEquals(expected, StationUtil.getDirectionName(lineCode, directionNumber));
    }

    @Test
    void getDirectionName_invalidInputsReturnNull() {
        assertNull(StationUtil.getDirectionName("RD", 3));
        assertNull(StationUtil.getDirectionName("XX", 1));
    }

    @ParameterizedTest
    @CsvSource({
            "RD, Red",
            "OR, Orange",
            "SV, Silver",
            "BL, Blue",
            "YL, Yellow",
            "GR, Green"
    })
    void getLineName_validLineCodes(String lineCode, String expected) {
        assertEquals(expected, StationUtil.getLineName(lineCode));
    }

    @Test
    void getLineName_unknownReturnsNull() {
        assertNull(StationUtil.getLineName("XX"));
    }

    @ParameterizedTest
    @CsvSource({
            "101, RD",
            "205, RD",
            "309, YL",
            "412, BL",
            "518, GR",
            "624, SV",
            "930, OR",
            "001, N/A",
            "701, N/A",
            "801, N/A"
    })
    void getLineCodeFromRealTrainId_mapsPrefixDigit(String trainId, String expected) {
        assertEquals(expected, StationUtil.getLineCodeFromRealTrainId(trainId));
    }

    @Test
    void getLineCodeFromRealTrainId_emptyOrNullReturnsNull() {
        assertNull(StationUtil.getLineCodeFromRealTrainId(""));
        assertNull(StationUtil.getLineCodeFromRealTrainId(null));
    }

    @Test
    void isTimeBetween_daytimeWindow() {
        assertTrue(StationUtil.isTimeBetween(calendarAt(10, 30, 0), "09:00:00", "17:00:00"));
        assertFalse(StationUtil.isTimeBetween(calendarAt(8, 59, 59), "09:00:00", "17:00:00"));
        assertFalse(StationUtil.isTimeBetween(calendarAt(17, 0, 0), "09:00:00", "17:00:00"));
    }

    @Test
    void isTimeBetween_overnightWindow() {
        assertTrue(StationUtil.isTimeBetween(calendarAt(23, 30, 0), "23:00:00", "02:00:00"));
        assertTrue(StationUtil.isTimeBetween(calendarAt(1, 15, 0), "23:00:00", "02:00:00"));
        assertFalse(StationUtil.isTimeBetween(calendarAt(12, 0, 0), "23:00:00", "02:00:00"));
    }

    @Test
    void isTimeBetween_invalidFormatReturnsFalse() {
        assertFalse(StationUtil.isTimeBetween(calendarAt(12, 0, 0), "9:00", "17:00:00"));
        assertFalse(StationUtil.isTimeBetween(calendarAt(12, 0, 0), "25:00:00", "17:00:00"));
    }

    @Test
    void sortByValue_descendingAndAscending() {
        Map<String, Integer> input = new HashMap<>();
        input.put("b", 2);
        input.put("c", 3);
        input.put("a", 1);

        Map<String, Integer> desc = StationUtil.sortByValue(input);
        assertEquals(Arrays.asList("c", "b", "a"), new ArrayList<>(desc.keySet()));

        Map<String, Integer> asc = StationUtil.sortByValue(input, false);
        assertEquals(Arrays.asList("a", "b", "c"), new ArrayList<>(asc.keySet()));
    }

    private static Calendar calendarAt(int hour, int minute, int second) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.YEAR, 2026);
        cal.set(Calendar.MONTH, Calendar.DECEMBER);
        cal.set(Calendar.DAY_OF_MONTH, 27);
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, second);
        cal.set(Calendar.MILLISECOND, 0);
        return cal;
    }
}
