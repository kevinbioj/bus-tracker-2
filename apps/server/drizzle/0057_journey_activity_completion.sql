CREATE OR REPLACE FUNCTION complete_journey_activities(p_inputs jsonb)
RETURNS void LANGUAGE sql AS $$
WITH input AS (
    SELECT DISTINCT ON (i.vehicle_id, i.service_date, i.trip_id) i.*
    FROM jsonb_to_recordset(p_inputs) AS i(
        vehicle_id integer,
        service_date date,
        trip_id varchar,
        origin_stop_id integer,
        departure_minute smallint,
        terminus_stop_id integer,
        arrival_minute smallint,
        call_orders smallint[],
        call_stop_ids integer[],
        call_aimed_minutes smallint[],
        call_skipped_orders smallint[]
    )
),

computed AS (
    SELECT
        ja.id,
        ja.service_date,
        coalesce(i.origin_stop_id, ja.origin_stop_id) AS origin_stop_id,
        coalesce(i.departure_minute, ja.departure_minute) AS departure_minute,
        coalesce(ja.terminus_stop_id, i.terminus_stop_id) AS terminus_stop_id,
        coalesce(ja.arrival_minute, i.arrival_minute) AS arrival_minute,
        p.orders || ja.call_orders AS call_orders,
        p.stop_ids || ja.call_stop_ids AS call_stop_ids,
        p.aimed || ja.call_aimed_minutes AS call_aimed_minutes,
        p.observed || ja.call_observed_minutes AS call_observed_minutes,
        p.skipped || ja.call_skipped_orders AS call_skipped_orders,
        greatest(ja.passed_until_order, p.last_order) AS passed_until_order
    FROM input i
    JOIN journey_activity ja
      ON ja.vehicle_id = i.vehicle_id AND ja.service_date = i.service_date AND ja.trip_id = i.trip_id
    CROSS JOIN LATERAL (
        SELECT
            array_agg(x.o ORDER BY x.o) AS orders,
            array_agg(x.s ORDER BY x.o) AS stop_ids,
            array_agg(x.a ORDER BY x.o) AS aimed,
            array_agg(NULL::smallint ORDER BY x.o) AS observed,
            array_agg(x.o ORDER BY x.o) FILTER (WHERE x.o = ANY (coalesce(i.call_skipped_orders, '{}'))) AS skipped,
            max(x.o) AS last_order
        FROM unnest(i.call_orders, i.call_stop_ids, i.call_aimed_minutes) AS x(o, s, a)
        WHERE x.o < (SELECT min(e) FROM unnest(ja.call_orders) AS e)
    ) p
)

UPDATE journey_activity ja
SET origin_stop_id = c.origin_stop_id,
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
  AND (ja.origin_stop_id, ja.departure_minute, ja.terminus_stop_id, ja.arrival_minute, ja.call_orders, ja.passed_until_order)
      IS DISTINCT FROM
      (c.origin_stop_id, c.departure_minute, c.terminus_stop_id, c.arrival_minute, c.call_orders, c.passed_until_order);
$$;
