    SELECT DISTINCT ON (gc.pppoe_username)
      gc.pppoe_username, gc.latitude, gc.longitude,
      os.calculated_status, os.olt_onu_status, os.rx_power, o.hostname AS olt
    FROM gpon_macs gm
    JOIN gpon_clients gc ON gc.id = gm.gpon_client_id
    JOIN onu_statuses os ON os.gpon_client_id = gc.id
    LEFT JOIN olts o ON o.id = gm.olt_id
    WHERE gm.gpon_client_id IS NOT NULL
      AND gc.latitude IS NOT NULL AND gc.latitude <> ''
      AND gc.longitude IS NOT NULL AND gc.longitude <> ''
      AND (
        os.rx_power = 0
        OR lower(os.calculated_status) IN ('down','offline','power_fail','loss_signal','inactive')
        OR (os.rx_power IS NOT NULL AND os.rx_power <= -25)
      )
    ORDER BY gc.pppoe_username, os.updated_at DESC NULLS LAST
    LIMIT 8000
