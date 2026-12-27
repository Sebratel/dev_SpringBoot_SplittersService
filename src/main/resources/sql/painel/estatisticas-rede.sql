      SELECT
        eq.catalog_equipment,
        eq.occupied_ports,
        eq.total_port_capacity,
        eq.equipment_occupancy_green,
        eq.equipment_occupancy_yellow,
        eq.equipment_occupancy_red,
        olts.olt_count
      FROM (
        SELECT
          COUNT(*)::bigint AS catalog_equipment,
          COALESCE(SUM(sub.busy_count), 0)::bigint AS occupied_ports,
          COALESCE(SUM(sub.out_ports), 0)::bigint AS total_port_capacity,
          COUNT(*) FILTER (WHERE sub.occupancy_band = 'green')::bigint AS equipment_occupancy_green,
          COUNT(*) FILTER (WHERE sub.occupancy_band = 'yellow')::bigint AS equipment_occupancy_yellow,
          COUNT(*) FILTER (WHERE sub.occupancy_band = 'red')::bigint AS equipment_occupancy_red
        FROM (
          SELECT
            busy_count,
            out_ports,
            CASE
              WHEN COALESCE(out_ports, 0) <= 0 THEN 'green'
              WHEN busy_count > out_ports THEN 'red'
              WHEN out_ports > 0 AND busy_count = out_ports THEN 'red'
              WHEN (busy_count::numeric * 100 / NULLIF(out_ports, 0)) > 70 THEN 'yellow'
              ELSE 'green'
            END AS occupancy_band
          FROM (
            SELECT DISTINCT ON (base."ID[SPLT.SECUNDARIO]")
              base."ID[SPLT.SECUNDARIO]",
              COALESCE(base."CAPACIDADE[SPLT.SECUNDARIO]"::int, 0) AS out_ports,
              COALESCE(base."BUSY_COUNT"::int, 0) AS busy_count
            FROM ({{base}}) base
            ORDER BY base."ID[SPLT.SECUNDARIO]" ASC
          ) equip
        ) sub
      ) eq
      CROSS JOIN (
        SELECT COUNT(DISTINCT ac2.code)::bigint AS olt_count
        FROM authentication_concentrators ac2
        WHERE ac2.deleted IS FALSE
          AND ac2.active IS TRUE
          AND ac2.code IS NOT NULL
          AND TRIM(ac2.code) <> ''
      ) olts
