package com.jamespizzurro.metrorailserver;

import com.google.common.collect.Multimap;
import com.jamespizzurro.metrorailserver.domain.TrackCircuit;
import com.jamespizzurro.metrorailserver.service.TrainService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class IncidentTextParserTest {

    private TrainService trainService;
    private IncidentTextParser parser;

    @BeforeEach
    void setUp() {
        trainService = mock(TrainService.class);
        parser = new IncidentTextParser(trainService);
        ReflectionTestUtils.invokeMethod(parser, "init");
    }

    @Test
    void parseTextForLineCodes_recognizesNamesAndAbbreviations() {
        assertEquals(Set.of("RD"), parser.parseTextForLineCodes("Red Line delays right now"));
        assertEquals(Set.of("OR"), parser.parseTextForLineCodes("OR line single tracking"));
        assertEquals(Set.of("SV"), parser.parseTextForLineCodes("Silver line train holding"));
        assertEquals(Set.of("BL"), parser.parseTextForLineCodes("Blue line congestion"));
        assertEquals(Set.of("YL"), parser.parseTextForLineCodes("YL train stalled"));
        assertEquals(Set.of("GR"), parser.parseTextForLineCodes("GR line police activity"));
        assertEquals(Set.of("OR", "SV", "BL"), parser.parseTextForLineCodes("Delays on OR, SV, and BL"));
    }

    @Test
    void parseTextForLineCodes_excludesSilverSpringFromSilverLine() {
        assertTrue(parser.parseTextForLineCodes("Holding at Silver Spring").isEmpty());
        assertEquals(Set.of("RD"), parser.parseTextForLineCodes("Red Line delay at Silver Spring"));
    }

    @Test
    void parseTextForLineCodes_derivesLineCodeFromTrainNumber() {
        assertEquals(Set.of("YL"), parser.parseTextForLineCodes("Train #305 is holding"));
        assertEquals(Set.of("BL"), parser.parseTextForLineCodes("T-412 doors malfunctioning"));
        assertEquals(Set.of("RD"), parser.parseTextForLineCodes("Train 104 moving slowly"));
    }

    @Test
    void parseTextForIncidents_nullOrEmptyReturnsNull() {
        assertNull(parser.parseTextForIncidents(null, Set.of()));
        assertNull(parser.parseTextForIncidents("", Set.of()));
    }

    @Test
    void parseTextForIncidents_singleStationExpandsKeywordSearchToFullText() {
        Multimap<Set<String>, Set<String>> result =
                parser.parseTextForIncidents("We are at Dupont Circle with a big delay", Set.of("RD"));

        assertEquals(1, result.size());
        Map.Entry<Set<String>, Set<String>> entry = result.entries().iterator().next();
        assertEquals(Set.of("A03"), entry.getKey());
        assertTrue(entry.getValue().contains("delays"));
    }

    @Test
    void parseTextForIncidents_disambiguatesTransferStationByLineCode() {
        Multimap<Set<String>, Set<String>> redResult =
                parser.parseTextForIncidents("Smoke at Metro Center", Set.of("RD"));
        assertEquals(Set.of("A01"), redResult.entries().iterator().next().getKey());
        assertTrue(redResult.entries().iterator().next().getValue().contains("smoke"));

        Multimap<Set<String>, Set<String>> orangeResult =
                parser.parseTextForIncidents("Smoke at Metro Center", Set.of("OR"));
        assertEquals(Set.of("C01"), orangeResult.entries().iterator().next().getKey());

        Multimap<Set<String>, Set<String>> greenResult =
                parser.parseTextForIncidents("Holding at Fort Totten", Set.of("GR"));
        assertEquals(Set.of("E06"), greenResult.entries().iterator().next().getKey());

        Multimap<Set<String>, Set<String>> yellowResult =
                parser.parseTextForIncidents("Holding at L'Enfant Plaza", Set.of("YL"));
        assertEquals(Set.of("F03"), yellowResult.entries().iterator().next().getKey());
    }

    @Test
    void parseTextForIncidents_ignoresTimestampAfterPreposition() {
        Multimap<Set<String>, Set<String>> result =
                parser.parseTextForIncidents("Delay reported at 11:45pm", Set.of("RD"));
        assertTrue(result.isEmpty());
    }

    @Test
    void parseTextForIncidents_rangeFragmentPicksShortestCandidatePath() {
        Set<String> shortPath = new HashSet<>(Arrays.asList("C01", "C02", "C03"));
        Set<String> longPath = new HashSet<>(Arrays.asList("A01", "B01", "B02", "B03", "C03"));

        when(trainService.getStationCodes("C01", "C03")).thenReturn(shortPath);
        when(trainService.getStationCodes("A01", "C03")).thenReturn(longPath);

        Multimap<Set<String>, Set<String>> result =
                parser.parseTextForIncidents("Single tracking between Metro Center and Farragut West", Set.of());

        assertEquals(1, result.size());
        Map.Entry<Set<String>, Set<String>> entry = result.entries().iterator().next();
        assertEquals(shortPath, entry.getKey());
        assertTrue(entry.getValue().contains("single-tracking"));
    }

    @Test
    void parseStationCodesForLineCodes_intersectsLineCodesAcrossStations() {
        TrackCircuit a01 = mock(TrackCircuit.class);
        when(a01.getLineCodes()).thenReturn(Set.of("RD"));
        TrackCircuit c01 = mock(TrackCircuit.class);
        when(c01.getLineCodes()).thenReturn(Set.of("OR", "SV", "BL"));
        TrackCircuit d03 = mock(TrackCircuit.class);
        when(d03.getLineCodes()).thenReturn(Set.of("OR", "SV", "BL"));

        Map<String, TrackCircuit> circuitMap = new HashMap<>();
        circuitMap.put("A01_1", a01);
        circuitMap.put("C01_1", c01);
        circuitMap.put("D03_1", d03);
        when(trainService.getStationTrackCircuitMap()).thenReturn(circuitMap);

        assertEquals(Set.of("OR", "SV", "BL"), parser.parseStationCodesForLineCodes(Set.of("C01", "D03")));
        assertTrue(parser.parseStationCodesForLineCodes(Set.of("A01", "D03")).isEmpty());
    }

    @Test
    void parseTextForTrainIncidents_extractsTrainIdAndKeywords() {
        Map<String, Set<String>> incidents =
                parser.parseTextForTrainIncidents("Train #712 is a hot car and delayed");

        assertEquals(Set.of("712"), incidents.keySet());
        assertTrue(incidents.get("712").contains("too hot"));
        assertTrue(incidents.get("712").contains("delays"));
    }

    @Test
    void parseTextForTrainCarIncidents_extractsCarIdAndKeywords() {
        Map<String, Set<String>> incidents =
                parser.parseTextForTrainCarIncidents("Car 7042 is packed and dirty");

        assertEquals(Set.of("7042"), incidents.keySet());
        assertTrue(incidents.get("7042").contains("crowded conditions"));
        assertTrue(incidents.get("7042").contains("needs cleaning"));
        assertTrue(incidents.get("7042").contains("new train"));
    }
}
