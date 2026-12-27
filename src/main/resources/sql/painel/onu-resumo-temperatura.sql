    SELECT
      COUNT(*)::int AS n,
      COUNT(*) FILTER (WHERE temp >= 60)::int AS warm,
      COUNT(*) FILTER (WHERE temp >= 70)::int AS hot,
      ROUND(AVG(temp)::numeric, 1) AS avg,
      ROUND(MAX(temp)::numeric, 1) AS max
    FROM (
      SELECT DISTINCT ON (gc.pppoe_username) (CASE WHEN oi.temperature::text ~ '^-?[0-9]+(\.[0-9]+)?$' THEN oi.temperature::text::numeric END) AS temp
      FROM gpon_macs gm
      JOIN gpon_clients gc ON gc.id = gm.gpon_client_id
      JOIN onu_statuses os ON os.gpon_client_id = gc.id
      LEFT JOIN onu_infos oi ON oi.gpon_client_id = gc.id
      WHERE gm.gpon_client_id IS NOT NULL
        AND os.olt_onu_status = 'up'
        AND oi.temperature IS NOT NULL
      ORDER BY gc.pppoe_username, os.updated_at DESC NULLS LAST
    ) t
    WHERE temp IS NOT NULL AND temp >= 1 AND temp < 120
