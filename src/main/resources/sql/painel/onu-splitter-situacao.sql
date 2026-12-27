SELECT DISTINCT ON (gc.pppoe_username)
  gc.pppoe_username,
  os.rx_power,
  {{onu-situacao}} AS bucket
FROM gpon_macs gm
JOIN  gpon_clients  gc ON gc.id = gm.gpon_client_id
LEFT JOIN onu_statuses os ON os.gpon_client_id = gc.id
WHERE gm.gpon_client_id IS NOT NULL
  AND gc.pppoe_username  IS NOT NULL
ORDER BY gc.pppoe_username,
         os.updated_at  DESC NULLS LAST,
         gm.updated_at  DESC NULLS LAST,
         gm.id          DESC
