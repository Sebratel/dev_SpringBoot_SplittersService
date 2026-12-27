SELECT
    aaco.contract_id  AS contract_id,
    aaco.date         AS canceled_at,
    c.cancellation_motive AS motive,
    pa.city           AS city
FROM authentication_contract_connection_occurrences aaco
LEFT JOIN contracts c         ON c.id  = aaco.contract_id
LEFT JOIN people_addresses pa ON pa.id = c.people_address_id
WHERE aaco.date >= $1
  AND c.v_status = 'Cancelado'
  AND (aaco.authentication_splitter_port_data::json->'AuthenticationSplitter'->>'title') = $2
