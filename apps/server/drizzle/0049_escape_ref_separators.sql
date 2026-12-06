UPDATE "line" SET "ref" = ARRAY(
    SELECT CASE
        WHEN strpos(u.r, ':Line:') > 0 THEN
            replace(left(u.r, strpos(u.r, ':Line:') - 1), ':', 'x')
            || ':Line:'
            || replace(substr(u.r, strpos(u.r, ':Line:') + 6), ':', 'x')
        ELSE u.r
    END
    FROM unnest("line"."ref") WITH ORDINALITY AS u(r, i)
    ORDER BY u.i
)
WHERE EXISTS (
    SELECT 1 FROM unnest("line"."ref") AS u(r)
    WHERE strpos(u.r, ':Line:') > 0
      AND (strpos(left(u.r, strpos(u.r, ':Line:') - 1), ':') > 0
        OR strpos(substr(u.r, strpos(u.r, ':Line:') + 6), ':') > 0)
);
--> statement-breakpoint

WITH parsed AS (
    SELECT
        v.id,
        v.network_id,
        v.ref,
        n.ref AS network_ref,
        length(n.ref) + 1 AS network_end,
        strpos(substr(v.ref, length(n.ref) + 1), ':Vehicle:') + length(n.ref) AS infix
    FROM "vehicle" v
    JOIN "network" n ON n.id = v.network_id
    WHERE v.ref NOT LIKE '%:ARCHIVED'
      AND left(v.ref, length(n.ref) + 1) = n.ref || ':'
),
rewritten AS (
    SELECT
        id,
        network_id,
        ref,
        replace(network_ref, ':', 'x')
            || ':'
            || replace(substr(ref, network_end + 1, infix - network_end - 1), ':', 'x')
            || ':Vehicle:'
            || replace(substr(ref, infix + 9), ':', 'x') AS new_ref,
        regexp_replace(ref, '^(?:[^:]*:){3}', '') AS legacy_number,
        substr(ref, infix + 9) AS true_number
    FROM parsed
    WHERE infix > network_end
),
applicable AS (
    SELECT DISTINCT ON (r.network_id, r.new_ref) r.*
    FROM rewritten r
    WHERE r.new_ref <> r.ref
      AND NOT EXISTS (SELECT 1 FROM "vehicle" o WHERE o.network_id = r.network_id AND o.ref = r.new_ref)
    ORDER BY r.network_id, r.new_ref, r.id
)
UPDATE "vehicle" v
SET "ref" = a.new_ref,
    "number" = CASE WHEN v."number" = a.legacy_number THEN a.true_number ELSE v."number" END
FROM applicable a
WHERE v.id = a.id;
--> statement-breakpoint

UPDATE "network" n
SET "ref" = replace(n.ref, ':', 'x')
WHERE strpos(n.ref, ':') > 0
  AND NOT EXISTS (SELECT 1 FROM "network" o WHERE o.ref = replace(n.ref, ':', 'x'));
--> statement-breakpoint

UPDATE "data_source"
SET "network_refs" = ARRAY(SELECT replace(u.r, ':', 'x') FROM unnest("network_refs") WITH ORDINALITY AS u(r, i) ORDER BY u.i)
WHERE EXISTS (SELECT 1 FROM unnest("network_refs") AS u(r) WHERE strpos(u.r, ':') > 0);
--> statement-breakpoint

CREATE OR REPLACE FUNCTION import_vehicles(p_network_id integer, p_vehicle_inputs vehicle_input[])
RETURNS SETOF public.vehicle LANGUAGE plpgsql AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(p_network_id);

    INSERT INTO public.vehicle (network_id, ref, "number", type)
    SELECT
        p_network_id,
        id.ref,
        CASE
            WHEN strpos(id.ref, ':Vehicle:') > 0 THEN substr(id.ref, strpos(id.ref, ':Vehicle:') + 9)
            ELSE id.ref
        END,
        'UNKNOWN'
    FROM (SELECT DISTINCT ref FROM unnest(p_vehicle_inputs)) AS id
    WHERE NOT EXISTS (
        SELECT 1 FROM public.vehicle v
        WHERE v.network_id = p_network_id AND v.ref = id.ref
    );

    RETURN QUERY
    SELECT v.* FROM public.vehicle v
    WHERE v.network_id = p_network_id AND v.ref = ANY(SELECT ref FROM unnest(p_vehicle_inputs));
END;
$$;
