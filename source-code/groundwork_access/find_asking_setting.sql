-- Who this transaction says is asking, as it was told ('' for nobody told).
SELECT coalesce(current_setting('groundwork_access.asking', true), '') AS asking
