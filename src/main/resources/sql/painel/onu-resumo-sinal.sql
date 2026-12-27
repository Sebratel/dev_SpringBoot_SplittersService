    SELECT
      COUNT(*)::int AS n,
      ROUND(AVG(rx_power)::numeric, 2) AS avg,
      ROUND(percentile_cont(0.10) WITHIN GROUP (ORDER BY rx_power)::numeric, 2) AS p10,
      ROUND(percentile_cont(0.50) WITHIN GROUP (ORDER BY rx_power)::numeric, 2) AS p50,
      ROUND(percentile_cont(0.90) WITHIN GROUP (ORDER BY rx_power)::numeric, 2) AS p90
    FROM (
      SELECT DISTINCT ON (gc.pppoe_username) os.rx_power
      FROM gpon_macs gm
      JOIN gpon_clients gc ON gc.id = gm.gpon_client_id
      JOIN onu_statuses os ON os.gpon_client_id = gc.id
      WHERE gm.gpon_client_id IS NOT NULL
        AND os.rx_power IS NOT NULL AND os.rx_power < 0 AND {{onu-operante}}
      ORDER BY gc.pppoe_username, os.updated_at DESC NULLS LAST
    ) t
