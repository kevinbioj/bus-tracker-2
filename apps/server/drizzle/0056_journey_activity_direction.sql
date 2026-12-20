ALTER TABLE "journey_activity" ADD COLUMN "direction_id" smallint;--> statement-breakpoint
CREATE OR REPLACE FUNCTION register_journey_activities(p_inputs jsonb)
RETURNS void LANGUAGE sql AS $$
WITH input AS (
    SELECT DISTINCT ON (i.vehicle_id, i.service_date, i.trip_id) i.*
    FROM jsonb_to_recordset(p_inputs) AS i(
        vehicle_id integer,
        line_id integer,
        service_date date,
        trip_id varchar,
        direction_id smallint,
        voiture_number varchar,
        origin_stop_id integer,
        terminus_stop_id integer,
        departure_minute smallint,
        arrival_minute smallint,
        recorded_minute smallint,
        gps boolean,
        call_orders smallint[],
        call_stop_ids integer[],
        call_aimed_minutes smallint[],
        call_expected_minutes smallint[],
        call_skipped_orders smallint[]
    )
    ORDER BY i.vehicle_id, i.service_date, i.trip_id, i.recorded_minute DESC
),

computed AS (
    SELECT
        ja.id,
        ja.service_date,
        ja.vehicle_id,
        ja.trip_id,
        least(ja.first_seen_minute, i.recorded_minute) AS first_seen_minute,
        greatest(ja.last_seen_minute, i.recorded_minute) AS last_seen_minute,
        coalesce(i.voiture_number, ja.voiture_number) AS voiture_number,
        CASE WHEN f.fresh THEN coalesce(i.direction_id, ja.direction_id) ELSE ja.direction_id END AS direction_id,
        CASE WHEN ja.departure_minute IS NULL OR i.departure_minute < ja.departure_minute
            THEN i.origin_stop_id ELSE ja.origin_stop_id END AS origin_stop_id,
        CASE WHEN ja.departure_minute IS NULL OR i.departure_minute < ja.departure_minute
            THEN i.departure_minute ELSE ja.departure_minute END AS departure_minute,
        CASE WHEN f.fresh THEN coalesce(i.terminus_stop_id, ja.terminus_stop_id) ELSE ja.terminus_stop_id END AS terminus_stop_id,
        CASE WHEN f.fresh THEN coalesce(i.arrival_minute, ja.arrival_minute) ELSE ja.arrival_minute END AS arrival_minute,
        CASE WHEN f.do_merge THEN mc.orders ELSE ja.call_orders END AS call_orders,
        CASE WHEN f.do_merge THEN mc.stop_ids ELSE ja.call_stop_ids END AS call_stop_ids,
        CASE WHEN f.do_merge THEN mc.aimed ELSE ja.call_aimed_minutes END AS call_aimed_minutes,
        CASE WHEN f.do_merge THEN mc.observed ELSE ja.call_observed_minutes END AS call_observed_minutes,
        CASE WHEN f.do_merge THEN mc.skipped ELSE ja.call_skipped_orders END AS call_skipped_orders,
        CASE WHEN f.do_merge THEN mc.passed_until ELSE ja.passed_until_order END AS passed_until_order
    FROM input i
    JOIN journey_activity ja
      ON ja.vehicle_id = i.vehicle_id AND ja.service_date = i.service_date AND ja.trip_id = i.trip_id
    CROSS JOIN LATERAL (
        SELECT
            i.recorded_minute >= ja.last_seen_minute AS fresh,
            i.call_orders IS NOT NULL AND i.recorded_minute >= ja.last_seen_minute AS do_merge
    ) f
    CROSS JOIN LATERAL merge_journey_calls(
        ja.call_orders, ja.call_stop_ids, ja.call_aimed_minutes, ja.call_observed_minutes, ja.call_skipped_orders, ja.passed_until_order,
        i.call_orders, i.call_stop_ids, i.call_aimed_minutes, i.call_expected_minutes, i.call_skipped_orders,
        i.recorded_minute, i.gps
    ) mc
),

updated AS (
    UPDATE journey_activity ja
    SET first_seen_minute = c.first_seen_minute,
        last_seen_minute = c.last_seen_minute,
        voiture_number = c.voiture_number,
        direction_id = c.direction_id,
        origin_stop_id = c.origin_stop_id,
        departure_minute = c.departure_minute,
        terminus_stop_id = c.terminus_stop_id,
        arrival_minute = c.arrival_minute,
        call_orders = c.call_orders,
        call_stop_ids = c.call_stop_ids,
        call_aimed_minutes = c.call_aimed_minutes,
        call_observed_minutes = c.call_observed_minutes,
        call_skipped_orders = c.call_skipped_orders,
        passed_until_order = c.passed_until_order
    FROM computed c
    WHERE ja.id = c.id
      AND ja.service_date = c.service_date
      AND (ja.first_seen_minute, ja.last_seen_minute, ja.voiture_number, ja.direction_id, ja.origin_stop_id, ja.departure_minute,
           ja.terminus_stop_id, ja.arrival_minute, ja.call_orders, ja.call_stop_ids, ja.call_aimed_minutes,
           ja.call_observed_minutes, ja.call_skipped_orders, ja.passed_until_order)
          IS DISTINCT FROM
          (c.first_seen_minute, c.last_seen_minute, c.voiture_number, c.direction_id, c.origin_stop_id, c.departure_minute,
           c.terminus_stop_id, c.arrival_minute, c.call_orders, c.call_stop_ids, c.call_aimed_minutes,
           c.call_observed_minutes, c.call_skipped_orders, c.passed_until_order)
)

INSERT INTO journey_activity (
    vehicle_id, line_id, service_date, trip_id, voiture_number, direction_id,
    origin_stop_id, departure_minute, terminus_stop_id, arrival_minute,
    first_seen_minute, last_seen_minute,
    call_orders, call_stop_ids, call_aimed_minutes, call_observed_minutes, call_skipped_orders, passed_until_order
)
SELECT
    i.vehicle_id, i.line_id, i.service_date, i.trip_id, i.voiture_number, i.direction_id,
    i.origin_stop_id, i.departure_minute, i.terminus_stop_id, i.arrival_minute,
    i.recorded_minute, i.recorded_minute,
    mc.orders, mc.stop_ids, mc.aimed, mc.observed, mc.skipped, mc.passed_until
FROM input i
CROSS JOIN LATERAL merge_journey_calls(
    NULL, NULL, NULL, NULL, NULL, NULL,
    i.call_orders, i.call_stop_ids, i.call_aimed_minutes, i.call_expected_minutes, i.call_skipped_orders,
    i.recorded_minute, i.gps
) mc
WHERE NOT EXISTS (
    SELECT 1 FROM computed c
    WHERE c.vehicle_id = i.vehicle_id AND c.service_date = i.service_date AND c.trip_id = i.trip_id
)
ON CONFLICT DO NOTHING;
$$;
