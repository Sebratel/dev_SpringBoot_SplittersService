SELECT
  COUNT(*)                                                          AS total_patrimonies,
  COUNT(DISTINCT p.client_id)                                       AS distinct_clients,
  COUNT(DISTINCT NULLIF(TRIM(p.title), ''))                         AS distinct_models,
  COUNT(*) FILTER (WHERE NULLIF(TRIM(p.serial_number), '') IS NULL) AS without_serial,
  COUNT(*) FILTER (WHERE NULLIF(TRIM(p.mac), '') IS NULL)           AS without_mac

FROM patrimonies p
INNER JOIN people pe          ON pe.id = p.client_id
INNER JOIN contracts c        ON c.id  = p.contract_id
INNER JOIN contract_types ct  ON ct.id = c.contract_type_id
WHERE c.v_status <> 'Cancelado'
