        SELECT auth_contract.user AS pppoe,
               client.name AS name,
               client.cell_phone_1 AS phone,
               contract.contract_number AS contract
        FROM authentication_contracts auth_contract
        JOIN contracts contract ON contract.id = auth_contract.contract_id
        JOIN people client ON client.id = contract.client_id
        WHERE auth_contract.user = ANY($1::text[])
