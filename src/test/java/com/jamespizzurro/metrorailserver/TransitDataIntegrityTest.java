package com.jamespizzurro.metrorailserver;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class TransitDataIntegrityTest {

    private static final Set<String> VALID_LINE_CODES = Set.of("RD", "OR", "SV", "BL", "YL", "GR");

    @Test
    void stationsCsv_isWellFormedWithUniqueCodes() throws IOException {
        Set<String> seenCodes = new HashSet<>();
        int rowCount = 0;

        for (String line : readResourceLines("stations.csv")) {
            if (line.isBlank()) {
                continue;
            }
            rowCount++;
            String[] cols = line.split(",", -1);
            assertEquals(3, cols.length, "Expected 3 columns in stations.csv row: " + line);
            assertFalse(cols[0].isBlank(), "Missing station code(s) in row: " + line);
            assertFalse(cols[1].isBlank(), "Missing station abbreviation in row: " + line);
            assertFalse(cols[2].isBlank(), "Missing station name(s) in row: " + line);

            for (String code : cols[0].split("\\|")) {
                assertFalse(code.isBlank(), "Empty station code entry in row: " + line);
                assertTrue(seenCodes.add(code), "Duplicate station code in stations.csv: " + code);
            }
            for (String name : cols[2].split("\\|")) {
                assertFalse(name.isBlank(), "Empty station name entry in row: " + line);
            }
        }

        assertTrue(rowCount > 90, "Expected at least 90 rows in stations.csv, found " + rowCount);
    }

    @Test
    void stationDurationsCsv_referencesKnownStationsAndPositiveDurations() throws IOException {
        Set<String> knownCodes = loadStationCodes();
        int rowCount = 0;

        for (String line : readResourceLines("station_durations.csv")) {
            if (line.isBlank()) {
                continue;
            }
            rowCount++;
            String[] cols = line.split(",", -1);
            assertEquals(3, cols.length, "Expected 3 columns in station_durations.csv row: " + line);
            assertTrue(knownCodes.contains(cols[0]), "Unknown from-station code in station_durations.csv: " + cols[0]);
            assertTrue(knownCodes.contains(cols[1]), "Unknown to-station code in station_durations.csv: " + cols[1]);
            assertNotEquals(cols[0], cols[1], "Self-loop in station_durations.csv: " + line);

            double duration = Double.parseDouble(cols[2]);
            assertTrue(duration > 0, "Expected positive duration in station_durations.csv row: " + line);
        }

        assertTrue(rowCount > 90, "Expected at least 90 rows in station_durations.csv, found " + rowCount);
    }

    @Test
    void standardRoutesJson_isValidAndCoversAllStations() throws IOException {
        Set<String> knownCodes = loadStationCodes();
        Set<String> codesInRoutes = new HashSet<>();

        JsonObject root;
        try (InputStream is = getResourceStream("StandardRoutes.json");
             InputStreamReader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
            root = JsonParser.parseReader(reader).getAsJsonObject();
        }

        JsonArray routes = root.getAsJsonArray("StandardRoutes");
        assertNotNull(routes, "StandardRoutes.json missing 'StandardRoutes' array");
        assertFalse(routes.isEmpty(), "StandardRoutes array should not be empty");

        for (JsonElement routeEl : routes) {
            JsonObject route = routeEl.getAsJsonObject();
            String lineCode = route.get("LineCode").getAsString();
            int trackNum = route.get("TrackNum").getAsInt();
            assertTrue(VALID_LINE_CODES.contains(lineCode), "Invalid LineCode in StandardRoutes.json: " + lineCode);
            assertTrue(trackNum == 1 || trackNum == 2, "Invalid TrackNum in StandardRoutes.json: " + trackNum);

            JsonArray circuits = route.getAsJsonArray("TrackCircuits");
            assertNotNull(circuits, "Missing TrackCircuits for " + lineCode + " track " + trackNum);
            assertFalse(circuits.isEmpty(), "Empty TrackCircuits for " + lineCode + " track " + trackNum);

            Set<Integer> seenCircuitIds = new HashSet<>();
            for (JsonElement circuitEl : circuits) {
                JsonObject circuit = circuitEl.getAsJsonObject();
                int seqNum = circuit.get("SeqNum").getAsInt();
                assertTrue(seqNum >= 0,
                        "Negative SeqNum in " + lineCode + " track " + trackNum + ": " + seqNum);

                int circuitId = circuit.get("CircuitId").getAsInt();
                assertTrue(seenCircuitIds.add(circuitId),
                        "Duplicate CircuitId in " + lineCode + " track " + trackNum + ": " + circuitId);

                JsonElement stationCodeEl = circuit.get("StationCode");
                if (stationCodeEl != null && !stationCodeEl.isJsonNull()) {
                    String stationCode = stationCodeEl.getAsString();
                    assertTrue(knownCodes.contains(stationCode),
                            "Unknown StationCode in StandardRoutes.json (" + lineCode + " track " + trackNum + "): " + stationCode);
                    codesInRoutes.add(stationCode);
                }
            }
        }

        Set<String> missingFromRoutes = new TreeSet<>(knownCodes);
        missingFromRoutes.removeAll(codesInRoutes);
        assertTrue(missingFromRoutes.isEmpty(),
                "Stations present in stations.csv but missing from StandardRoutes.json: " + missingFromRoutes);
    }

    @Test
    void standardRoutesJson_yellowLineMatchesGreenLineFromE06ToE10() throws IOException {
        JsonObject root;
        try (InputStream is = getResourceStream("StandardRoutes.json");
             InputStreamReader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
            root = JsonParser.parseReader(reader).getAsJsonObject();
        }

        Map<String, JsonArray> routeMap = new HashMap<>();
        for (JsonElement routeEl : root.getAsJsonArray("StandardRoutes")) {
            JsonObject route = routeEl.getAsJsonObject();
            String key = route.get("LineCode").getAsString() + "_" + route.get("TrackNum").getAsInt();
            routeMap.put(key, route.getAsJsonArray("TrackCircuits"));
        }

        for (int trackNum : new int[]{1, 2}) {
            List<String> ylSlice = extractCircuitSlice(routeMap.get("YL_" + trackNum), "E06", "E10");
            List<String> grSlice = extractCircuitSlice(routeMap.get("GR_" + trackNum), "E06", "E10");

            assertFalse(ylSlice.isEmpty(), "Missing E06..E10 segment on YL track " + trackNum);
            assertEquals(grSlice, ylSlice,
                    "YL track " + trackNum + " circuits from E06 to E10 must match GR track " + trackNum);
        }
    }

    private static List<String> extractCircuitSlice(JsonArray circuits, String startStation, String endStation) {
        assertNotNull(circuits, "Route TrackCircuits missing");
        int startIdx = -1;
        int endIdx = -1;
        for (int i = 0; i < circuits.size(); i++) {
            JsonElement stationEl = circuits.get(i).getAsJsonObject().get("StationCode");
            if (stationEl != null && !stationEl.isJsonNull()) {
                String code = stationEl.getAsString();
                if (startStation.equals(code)) {
                    startIdx = i;
                }
                if (endStation.equals(code)) {
                    endIdx = i;
                }
            }
        }
        assertTrue(startIdx >= 0, "Station " + startStation + " not found in route");
        assertTrue(endIdx >= startIdx, "Station " + endStation + " not found after " + startStation);

        List<String> result = new ArrayList<>();
        for (int i = startIdx; i <= endIdx; i++) {
            JsonObject circuit = circuits.get(i).getAsJsonObject();
            int circuitId = circuit.get("CircuitId").getAsInt();
            JsonElement stationEl = circuit.get("StationCode");
            String station = (stationEl != null && !stationEl.isJsonNull()) ? stationEl.getAsString() : "";
            result.add(circuitId + ":" + station);
        }
        return result;
    }

    private static Set<String> loadStationCodes() throws IOException {
        Set<String> codes = new HashSet<>();
        for (String line : readResourceLines("stations.csv")) {
            if (line.isBlank()) {
                continue;
            }
            String[] cols = line.split(",", -1);
            Collections.addAll(codes, cols[0].split("\\|"));
        }
        return codes;
    }

    private static List<String> readResourceLines(String resourceName) throws IOException {
        List<String> lines = new ArrayList<>();
        try (InputStream is = getResourceStream(resourceName);
             Scanner scanner = new Scanner(is, StandardCharsets.UTF_8)) {
            while (scanner.hasNextLine()) {
                lines.add(scanner.nextLine());
            }
        }
        return lines;
    }

    private static InputStream getResourceStream(String resourceName) {
        InputStream is = Thread.currentThread().getContextClassLoader().getResourceAsStream(resourceName);
        assertNotNull(is, "Resource not found on classpath: " + resourceName);
        return is;
    }
}
