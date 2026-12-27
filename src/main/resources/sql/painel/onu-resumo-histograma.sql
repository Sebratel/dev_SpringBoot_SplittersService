    SELECT width_bucket(rx_power, -40, 0, 8) AS b, COUNT(*)::int AS n FROM (
      SELECT DISTINCT ON (gc.pppoe_username) os.rx_power
      FROM gpon_macs gm
      JOIN gpon_clients gc ON gc.id = gm.gpon_client_id
      JOIN onu_statuses os ON os.gpon_client_id = gc.id
      WHERE gm.gpon_client_id IS NOT NULL
        AND os.rx_power IS NOT NULL AND os.rx_power < 0 AND {{onu-operante}}
      ORDER BY gc.pppoe_username, os.updated_at DESC NULLS LAST
    ) t GROUP BY b ORDER BY b
