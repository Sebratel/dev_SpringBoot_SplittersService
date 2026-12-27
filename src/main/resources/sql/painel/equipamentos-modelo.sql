SELECT COALESCE(NULLIF(TRIM(p.title), ''), '(sem descrição)') AS model, COUNT(*) AS count

FROM patrimonies p
INNER JOIN people pe          ON pe.id = p.client_id
INNER JOIN contracts c        ON c.id  = p.contract_id
INNER JOIN contract_types ct  ON ct.id = c.contract_type_id
WHERE c.v_status <> 'Cancelado'

GROUP BY 1
ORDER BY count DESC, model ASC
