(
  lower(os.calculated_status) IN ('ok','up','warning','critical')
  OR (os.calculated_status IS NULL AND os.olt_onu_status = 'up')
)
