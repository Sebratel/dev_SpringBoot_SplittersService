SELECT DISTINCT ON (gc.pppoe_username)
    gc.pppoe_username,
    gc.id                   AS gpon_client_id,
    gm.id                   AS gpon_mac_id,
    gm.mac,
    o.hostname              AS olt_hostname,
    oi.onu_model,
    oi.distance,
    oi.temperature,
    gm.created_at           AS gpon_mac_created_at,
    gm.updated_at           AS gpon_mac_updated_at,
    gm.serial_number        AS gpon_mac_serial_number,
    lgm.id                  AS related_gpon_mac_id,
    lgm.ponlink             AS related_ponlink,
    lgm.serial_number       AS related_serial_number,
    os.id                   AS onu_status_id,
    os.rx_good,
    os.rx_power,
    os.olt_olt_rx_power,
    os.zabbix_olt_rx_power,
    os.zabbix_onu_rx_power,
    os.olt_onu_status,
    os.status               AS onu_oper_status,
    os.calculated_status,
    os.tx_power,
    os.last_off,
    os.updated_at           AS onu_status_updated_at,
    -- Frescor do STATUS up/down (atualizado por trap/alarme, ~tempo real),
    -- distinto do updated_at das métricas (rxPower, atualizado em ondas lentas).
    EXTRACT(EPOCH FROM (now() - (
      GREATEST(os.status_update_timestamp, os.olt_onu_status_timestamp, os.calculated_status_timestamp)
      AT TIME ZONE 'Etc/GMT-3')))::bigint AS status_seen_age_seconds,
    EXTRACT(EPOCH FROM (now() - (os.last_off AT TIME ZONE 'Etc/GMT-3')))::bigint AS last_off_age_seconds,
    gc.power_threshold,
    gc.ponlink              AS client_ponlink,
    gc.onu                  AS onu_index,
    gc.splitter             AS gpon_splitter
FROM gpon_clients gc
LEFT JOIN gpon_macs gm
    ON gm.gpon_client_id = gc.id
LEFT JOIN gpon_macs lgm
    ON lgm.mac = gm.mac AND lgm.id <> gm.id
LEFT JOIN olts o
    ON o.id = gm.olt_id
LEFT JOIN onu_infos oi
    ON oi.gpon_client_id = gc.id
LEFT JOIN onu_statuses os
    ON os.gpon_client_id = gc.id
WHERE gc.pppoe_username = ANY($1::text[])
ORDER BY
    gc.pppoe_username,
    os.updated_at DESC NULLS LAST,
    gm.updated_at DESC NULLS LAST,
    gm.id DESC
