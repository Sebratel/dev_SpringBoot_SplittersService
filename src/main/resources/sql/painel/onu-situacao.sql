  CASE
    WHEN os.rx_power = 0 THEN 'offline'
    WHEN lower(os.calculated_status) IN ('down','offline','power_fail','loss_signal','inactive') THEN 'offline'
    WHEN lower(os.calculated_status) IN ('ok','up') THEN
      CASE WHEN os.rx_power IS NOT NULL AND os.rx_power <= -25 THEN 'degraded' ELSE 'online' END
    WHEN lower(os.calculated_status) IN ('warning','critical') THEN 'degraded'
    -- Fallback: sem calculated_status confiável, usa os campos brutos.
    WHEN os.olt_onu_status IN ('down','power_fail','loss_signal')
         OR os.rx_good IN ('inactive','power_fail','down','loss_signal') THEN 'offline'
    WHEN os.olt_onu_status = 'up'
         AND (os.rx_good IN ('warning','critical','unavailable')
              OR (os.rx_power IS NOT NULL AND os.rx_power <= -25)) THEN 'degraded'
    WHEN os.olt_onu_status = 'up' THEN 'online'
    ELSE 'unknown'
  END
