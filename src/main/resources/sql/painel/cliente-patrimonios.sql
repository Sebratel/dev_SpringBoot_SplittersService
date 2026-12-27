SELECT
    p.client_id          AS "clientId",
    p.contract_id        AS "contractId",
    c.contract_number    AS "contractNumber",
    ct.title             AS "contractTypeTitle",
    c.v_status           AS "contractStatus",
    p.title              AS "patrimonyTitle",
    p.serial_number      AS "serialNumber",
    p.tag_number         AS "tagNumber",
    p.mac                AS "mac"
FROM patrimonies p
INNER JOIN people pe          ON pe.id = p.client_id
INNER JOIN contracts c        ON c.id  = p.contract_id
INNER JOIN contract_types ct  ON ct.id = c.contract_type_id
WHERE c.v_status <> 'Cancelado'
  AND p.client_id = $1
ORDER BY p.mac ASC
