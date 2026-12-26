package com.jamespizzurro.metrorailserver.repository;

import com.jamespizzurro.metrorailserver.domain.StationToStationTrip;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
public interface StationToStationTripRepository extends CrudRepository<StationToStationTrip, Integer> {

    @Query(nativeQuery = true,
            value = "SELECT " +
                    "  ststt.station_codes_key, " +
                    "  recent_avg.avg_trip_duration, " +
                    "  recent_median.median_trip_duration " +
                    "FROM station_to_station_travel_time ststt " +
                    "LEFT JOIN LATERAL ( " +
                    "  SELECT avg(t.trip_duration) AS avg_trip_duration " +
                    "  FROM ( " +
                    "    SELECT stst.trip_duration " +
                    "    FROM station_to_station_trip stst " +
                    "    WHERE stst.departing_station_code = ststt.from_station_code " +
                    "      AND stst.arriving_station_code = ststt.to_station_code " +
                    "    ORDER BY stst.departing_time DESC " +
                    "    LIMIT 100 " +
                    "  ) AS t " +
                    ") AS recent_avg ON true " +
                    "LEFT JOIN LATERAL ( " +
                    "  SELECT percentile_cont(0.5) WITHIN GROUP (ORDER BY stst.trip_duration) AS median_trip_duration " +
                    "  FROM station_to_station_trip stst " +
                    "  WHERE stst.departing_station_code = ststt.from_station_code " +
                    "    AND stst.arriving_station_code = ststt.to_station_code " +
                    "    AND stst.departing_time >= (NOW() - INTERVAL '90 days') " +
                    ") AS recent_median ON true"
    )
    List<Object[]> getRecentAverageAndMedianTripDurations();

    @Modifying
    @Transactional
    @Query(nativeQuery = true, value = "DELETE FROM station_to_station_trip WHERE arriving_time < (NOW() - INTERVAL '24 months')")
    void removeOld();
}
