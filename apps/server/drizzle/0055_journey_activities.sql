CREATE TABLE "journey_activity" (
	"id" serial NOT NULL,
	"vehicle_id" integer NOT NULL,
	"line_id" integer NOT NULL,
	"service_date" date NOT NULL,
	"origin_stop_id" integer,
	"terminus_stop_id" integer,
	"departure_minute" smallint,
	"arrival_minute" smallint,
	"first_seen_minute" smallint NOT NULL,
	"last_seen_minute" smallint NOT NULL,
	"passed_until_order" smallint,
	"trip_id" varchar NOT NULL,
	"voiture_number" varchar,
	"call_orders" smallint[],
	"call_stop_ids" integer[],
	"call_aimed_minutes" smallint[],
	"call_observed_minutes" smallint[],
	"call_skipped_orders" smallint[],
	CONSTRAINT "journey_activity_id_service_date_pk" PRIMARY KEY("id","service_date")
) PARTITION BY RANGE ("service_date");
--> statement-breakpoint
CREATE TABLE "journey_stop" (
	"id" serial PRIMARY KEY NOT NULL,
	"network_id" integer NOT NULL,
	"ref" varchar NOT NULL,
	"name" varchar NOT NULL
);
--> statement-breakpoint
ALTER TABLE "network" ADD COLUMN "activity_level" varchar(16) DEFAULT 'LINE' NOT NULL;--> statement-breakpoint
ALTER TABLE "journey_activity" ADD CONSTRAINT "journey_activity_vehicle_id_vehicle_id_fk" FOREIGN KEY ("vehicle_id") REFERENCES "public"."vehicle"("id") ON DELETE no action ON UPDATE no action;--> statement-breakpoint
ALTER TABLE "journey_activity" ADD CONSTRAINT "journey_activity_line_id_line_id_fk" FOREIGN KEY ("line_id") REFERENCES "public"."line"("id") ON DELETE no action ON UPDATE no action;--> statement-breakpoint
ALTER TABLE "journey_activity" ADD CONSTRAINT "journey_activity_origin_stop_id_journey_stop_id_fk" FOREIGN KEY ("origin_stop_id") REFERENCES "public"."journey_stop"("id") ON DELETE no action ON UPDATE no action;--> statement-breakpoint
ALTER TABLE "journey_activity" ADD CONSTRAINT "journey_activity_terminus_stop_id_journey_stop_id_fk" FOREIGN KEY ("terminus_stop_id") REFERENCES "public"."journey_stop"("id") ON DELETE no action ON UPDATE no action;--> statement-breakpoint
ALTER TABLE "journey_stop" ADD CONSTRAINT "journey_stop_network_id_network_id_fk" FOREIGN KEY ("network_id") REFERENCES "public"."network"("id") ON DELETE no action ON UPDATE no action;--> statement-breakpoint
CREATE UNIQUE INDEX "journey_activity_vehicle_service_date_trip_unique_index" ON "journey_activity" USING btree ("vehicle_id","service_date","trip_id");--> statement-breakpoint
CREATE INDEX "journey_activity_line_service_date_index" ON "journey_activity" USING btree ("line_id","service_date");--> statement-breakpoint
CREATE UNIQUE INDEX "journey_stop_network_ref_name_unique_index" ON "journey_stop" USING btree ("network_id","ref","name");--> statement-breakpoint
CREATE TABLE "journey_activity_default" PARTITION OF "journey_activity" DEFAULT WITH (fillfactor = 90);
--> statement-breakpoint
CREATE OR REPLACE FUNCTION ensure_journey_activity_partitions(p_months_ahead integer DEFAULT 2)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE
    v_month date;
BEGIN
    FOR i IN -1..p_months_ahead LOOP
        v_month := (date_trunc('month', current_date) + make_interval(months => i))::date;
        EXECUTE format(
            'CREATE TABLE IF NOT EXISTS %I PARTITION OF journey_activity FOR VALUES FROM (%L) TO (%L) WITH (fillfactor = 90)',
            'journey_activity_' || to_char(v_month, 'YYYY_MM'),
            v_month,
            (v_month + interval '1 month')::date
        );
    END LOOP;
END;
$$;
--> statement-breakpoint
SELECT ensure_journey_activity_partitions();
--> statement-breakpoint
CREATE OR REPLACE FUNCTION pack_journey_activity_partitions()
RETURNS SETOF text LANGUAGE plpgsql AS $$
DECLARE
    v_partition regclass;
    v_index regclass;
BEGIN
    FOR v_partition IN
        SELECT c.oid::regclass
        FROM pg_inherits i
        JOIN pg_class c ON c.oid = i.inhrelid
        WHERE i.inhparent = 'journey_activity'::regclass
          AND c.relname ~ '^journey_activity_\d{4}_\d{2}$'
          AND (to_date(substring(c.relname FROM '\d{4}_\d{2}$'), 'YYYY_MM') + interval '1 month')::date <= current_date - 2
          AND NOT coalesce(c.reloptions @> ARRAY['fillfactor=100'], false)
        ORDER BY c.relname
    LOOP
        SELECT x.indexrelid::regclass INTO v_index
        FROM pg_index x
        WHERE x.indrelid = v_partition AND x.indisunique AND NOT x.indisprimary
        LIMIT 1;

        EXECUTE format('ALTER TABLE %s SET (fillfactor = 100)', v_partition);
        EXECUTE format('CLUSTER %s USING %s', v_partition, v_index);
        RETURN NEXT v_partition::text;
    END LOOP;
END;
$$;
--> statement-breakpoint
CREATE OR REPLACE FUNCTION import_journey_stops(p_network_id integer, p_stops jsonb)
RETURNS SETOF journey_stop LANGUAGE sql AS $$
WITH input AS (
    SELECT DISTINCT s.ref, s.name FROM jsonb_to_recordset(p_stops) AS s(ref varchar, name varchar)
),
inserted AS (
    INSERT INTO journey_stop (network_id, ref, name)
    SELECT p_network_id, ref, name FROM input
    ON CONFLICT (network_id, ref, name) DO NOTHING
    RETURNING *
)
SELECT * FROM inserted
UNION ALL
SELECT js.* FROM journey_stop js JOIN input i ON js.network_id = p_network_id AND js.ref = i.ref AND js.name = i.name;
$$;
--> statement-breakpoint
CREATE OR REPLACE FUNCTION merge_journey_calls(
    e_orders smallint[], e_stop_ids integer[], e_aimed smallint[], e_observed smallint[], e_skipped smallint[], e_passed_until smallint,
    i_orders smallint[], i_stop_ids integer[], i_aimed smallint[], i_expected smallint[], i_skipped smallint[],
    p_recorded smallint, p_gps boolean
)
RETURNS TABLE (orders smallint[], stop_ids integer[], aimed smallint[], observed smallint[], skipped smallint[], passed_until smallint)
LANGUAGE sql IMMUTABLE AS $$
WITH existing AS (
    SELECT x.o, x.s, x.a, x.v, x.o = ANY (coalesce(e_skipped, '{}')) AS sk
    FROM unnest(e_orders, e_stop_ids, e_aimed, e_observed) AS x(o, s, a, v)
),
incoming AS (
    SELECT x.o, x.s, x.a, x.v, x.o = ANY (coalesce(i_skipped, '{}')) AS sk
    FROM unnest(i_orders, i_stop_ids, i_aimed, i_expected) AS x(o, s, a, v)
),
head AS (
    SELECT min(o) AS o FROM incoming
),
merged AS (
    SELECT e.o, e.s, e.a, e.v, e.sk FROM existing e WHERE e.o <= coalesce(e_passed_until, -1)
    UNION ALL
    SELECT i.o, i.s, i.a, i.v, i.sk FROM incoming i WHERE i.o > coalesce(e_passed_until, -1)
    UNION ALL
    SELECT
        e.o, e.s, e.a,
        CASE
            WHEN e.o >= h.o OR h.o IS NULL THEN e.v
            WHEN e.v IS NOT NULL THEN least(e.v, p_recorded)
            WHEN p_gps THEN p_recorded
        END,
        e.sk
    FROM existing e
    CROSS JOIN head h
    WHERE e.o > coalesce(e_passed_until, -1) AND NOT EXISTS (SELECT 1 FROM incoming i WHERE i.o = e.o)
)
SELECT
    array_agg(m.o ORDER BY m.o),
    array_agg(m.s ORDER BY m.o),
    array_agg(m.a ORDER BY m.o),
    array_agg(m.v ORDER BY m.o),
    array_agg(m.o ORDER BY m.o) FILTER (WHERE m.sk),
    greatest(e_passed_until, (SELECT max(m2.o) FROM merged m2 CROSS JOIN head h WHERE m2.o < h.o))
FROM merged m;
$$;
--> statement-breakpoint
CREATE OR REPLACE FUNCTION register_journey_activities(p_inputs jsonb)
RETURNS void LANGUAGE sql AS $$
WITH input AS (
    SELECT DISTINCT ON (i.vehicle_id, i.service_date, i.trip_id) i.*
    FROM jsonb_to_recordset(p_inputs) AS i(
        vehicle_id integer,
        line_id integer,
        service_date date,
        trip_id varchar,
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
      AND (ja.first_seen_minute, ja.last_seen_minute, ja.voiture_number, ja.origin_stop_id, ja.departure_minute,
           ja.terminus_stop_id, ja.arrival_minute, ja.call_orders, ja.call_stop_ids, ja.call_aimed_minutes,
           ja.call_observed_minutes, ja.call_skipped_orders, ja.passed_until_order)
          IS DISTINCT FROM
          (c.first_seen_minute, c.last_seen_minute, c.voiture_number, c.origin_stop_id, c.departure_minute,
           c.terminus_stop_id, c.arrival_minute, c.call_orders, c.call_stop_ids, c.call_aimed_minutes,
           c.call_observed_minutes, c.call_skipped_orders, c.passed_until_order)
)

INSERT INTO journey_activity (
    vehicle_id, line_id, service_date, trip_id, voiture_number,
    origin_stop_id, departure_minute, terminus_stop_id, arrival_minute,
    first_seen_minute, last_seen_minute,
    call_orders, call_stop_ids, call_aimed_minutes, call_observed_minutes, call_skipped_orders, passed_until_order
)
SELECT
    i.vehicle_id, i.line_id, i.service_date, i.trip_id, i.voiture_number,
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
