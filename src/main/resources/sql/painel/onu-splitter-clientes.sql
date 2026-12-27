SELECT DISTINCT ON (ss.code)
  ss.code AS splitter_code,
  p.name  AS client_name
FROM authentication_splitter_ports ssp
JOIN authentication_splitters ss ON ss.id = ssp.authentication_splitter_id
JOIN authentication_contracts  ac ON ac.id = ssp.authentication_contract_id
JOIN contracts ct ON ct.id = ac.contract_id
JOIN people    p  ON p.id  = ct.client_id
WHERE ssp.deleted = FALSE
  AND ssp.busy    = TRUE
  AND ss.code     IS NOT NULL
  AND p.name      IS NOT NULL
ORDER BY ss.code
