SELECT
    aaco.contract_id                                                                   AS contract_id,
    aaco.date                                                                          AS canceled_at,
    c.cancellation_motive                                                              AS motive,
    acp.title                                                                          AS access_point,
    pa.city                                                                            AS city,
    (aaco.authentication_splitter_port_data::json->'AuthenticationSplitter'->>'title') AS splitter_title,
    (aaco.authentication_splitter_port_data::json->'AuthenticationSplitterPort'->>'port') AS splitter_port
FROM authentication_contract_connection_occurrences aaco
LEFT JOIN contracts c                    ON c.id  = aaco.contract_id
LEFT JOIN authentication_access_points acp ON acp.id = aaco.authentication_access_point_id
LEFT JOIN people_addresses pa            ON pa.id = c.people_address_id
WHERE aaco.date >= $1
  AND c.v_status = 'Cancelado'
