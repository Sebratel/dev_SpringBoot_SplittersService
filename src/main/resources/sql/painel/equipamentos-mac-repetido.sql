SELECT COUNT(*) AS dup_groups, COALESCE(SUM(c2), 0) AS dup_units
FROM (
  SELECT TRIM(p.mac) AS mac, COUNT(*) AS c2

FROM patrimonies p
INNER JOIN people pe          ON pe.id = p.client_id
INNER JOIN contracts c        ON c.id  = p.contract_id
INNER JOIN contract_types ct  ON ct.id = c.contract_type_id
WHERE c.v_status <> 'Cancelado'

    AND NULLIF(TRIM(p.mac), '') IS NOT NULL
  GROUP BY 1
  HAVING COUNT(*) > 1
) d
