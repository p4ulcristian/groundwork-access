-- groundwork_access.find_granted_rows: The ids of the rows of a table the asker holds a live grant of an action on,
-- from groundwork_access.asking's "granted" ({"<action> <table>": ["row id", …]}); empty for none.
-- Declared to groundwork-postgres by groundwork_access.api/function-files.
CREATE OR REPLACE FUNCTION groundwork_access.find_granted_rows(action text, table_key text) RETURNS uuid[]
LANGUAGE sql STABLE AS $$
  SELECT coalesce(array(SELECT jsonb_array_elements_text(
                                 NULLIF(current_setting('groundwork_access.asking', true), '')::jsonb -> 'granted' -> (action || ' ' || table_key))::uuid),
                  '{}'::uuid[])
$$
