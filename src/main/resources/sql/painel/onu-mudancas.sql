  SELECT
    osc.id,
    osc.previous_status,
    osc.new_status,
    osc.new_status_trigger,
    osc.previous_rx_power,
    osc.new_rx_power,
    osc.new_status_timestamp AS at,
    EXTRACT(EPOCH FROM (now() - osc.new_status_timestamp))::bigint AS age_seconds,
    gc.pppoe_username,
    olt.hostname AS olt
  FROM onu_status_changes osc
  JOIN gpon_clients gc ON gc.id = osc.gpon_client_id
  LEFT JOIN LATERAL (
    SELECT o.hostname
    FROM gpon_macs gm
    JOIN olts o ON o.id = gm.olt_id
    WHERE gm.gpon_client_id = gc.id AND gm.olt_id IS NOT NULL
    ORDER BY gm.updated_at DESC NULLS LAST
    LIMIT 1
  ) olt ON true
  ORDER BY osc.id DESC
  LIMIT 400
