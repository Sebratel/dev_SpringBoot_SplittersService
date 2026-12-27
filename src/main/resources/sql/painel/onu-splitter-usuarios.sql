SELECT DISTINCT ac."user" AS pppoe_username, ss.code AS splitter_code, ss.title AS splitter_title
FROM authentication_splitter_ports ssp
JOIN authentication_splitters ss ON ss.id = ssp.authentication_splitter_id
JOIN authentication_contracts  ac ON ac.id = ssp.authentication_contract_id
WHERE ssp.deleted = FALSE
  AND ssp.busy    = TRUE
  AND ac."user"   IS NOT NULL
  AND ss.code     IS NOT NULL
