    SELECT pppoe_username, temp AS temperature, rx_power, olt FROM (
      SELECT DISTINCT ON (gc.pppoe_username)
        gc.pppoe_username, (CASE WHEN oi.temperature::text ~ '^-?[0-9]+(\.[0-9]+)?$' THEN oi.temperature::text::numeric END) AS temp, os.rx_power, o.hostname AS olt
      FROM gpon_macs gm
      JOIN gpon_clients gc ON gc.id = gm.gpon_client_id
      JOIN onu_statuses os ON os.gpon_client_id = gc.id
      LEFT JOIN onu_infos oi ON oi.gpon_client_id = gc.id
      LEFT JOIN olts o ON o.id = gm.olt_id
      WHERE gm.gpon_client_id IS NOT NULL
        AND os.olt_onu_status = 'up'
        AND oi.temperature IS NOT NULL
      ORDER BY gc.pppoe_username, os.updated_at DESC NULLS LAST
    ) t
    WHERE temp >= 60 AND temp < 120
