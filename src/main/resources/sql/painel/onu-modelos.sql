  SELECT
    COALESCE(NULLIF(TRIM(onu_model), ''), '(modelo não informado)') AS model,
    COUNT(*)::int                                  AS total,
    COUNT(*) FILTER (WHERE bucket = 'online')::int   AS online,
    COUNT(*) FILTER (WHERE bucket = 'degraded')::int AS degraded,
    COUNT(*) FILTER (WHERE bucket = 'offline')::int  AS offline,
    COUNT(*) FILTER (WHERE bucket = 'unknown')::int  AS unknown,
    COUNT(*) FILTER (WHERE is_critical)::int         AS critical,
    ROUND(AVG(rx_power) FILTER (
      WHERE operante AND rx_power IS NOT NULL AND rx_power < 0
    )::numeric, 2)                                   AS avg_rx
  FROM (
    SELECT DISTINCT ON (gc.pppoe_username)
      oi.onu_model,
      {{onu-situacao}} AS bucket,
      (os.rx_power IS NOT NULL AND os.rx_power <= -28) AS is_critical,
      os.rx_power,
      {{onu-operante}} AS operante
    FROM gpon_macs gm
    JOIN gpon_clients gc ON gc.id = gm.gpon_client_id
    JOIN onu_statuses os ON os.gpon_client_id = gc.id
    LEFT JOIN onu_infos oi ON oi.gpon_client_id = gc.id
    WHERE gm.gpon_client_id IS NOT NULL
    ORDER BY gc.pppoe_username, os.updated_at DESC NULLS LAST
  ) t
  GROUP BY model
  ORDER BY total DESC
