    SELECT
      COALESCE(NULLIF(TRIM(olt_hostname), ''), 'Sem OLT') AS olt,
      COUNT(*)::int AS total,
      COUNT(*) FILTER (WHERE bucket = 'online')::int AS online,
      COUNT(*) FILTER (WHERE bucket = 'degraded')::int AS degraded,
      COUNT(*) FILTER (WHERE bucket = 'offline')::int AS offline,
      COUNT(*) FILTER (WHERE bucket = 'unknown')::int AS unknown,
      COUNT(*) FILTER (WHERE is_critical)::int AS critical
    FROM (
      SELECT DISTINCT ON (gc.pppoe_username)
        o.hostname AS olt_hostname,
        {{onu-situacao}} AS bucket,
        (os.rx_power IS NOT NULL AND os.rx_power <= -28) AS is_critical
      FROM gpon_macs gm
      JOIN gpon_clients gc ON gc.id = gm.gpon_client_id
      JOIN onu_statuses os ON os.gpon_client_id = gc.id
      LEFT JOIN olts o ON o.id = gm.olt_id
      WHERE gm.gpon_client_id IS NOT NULL
      ORDER BY gc.pppoe_username, os.updated_at DESC NULLS LAST
    ) t
    GROUP BY olt
