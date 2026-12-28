--
-- Licensed under the Apache License, Version 2.0 (the "License");
-- you may not use this file except in compliance with the License.
-- You may obtain a copy of the License at
--
-- http://www.apache.org/licenses/LICENSE-2.0
--
-- Unless required by applicable law or agreed to in writing, software
-- distributed under the License is distributed on an "AS IS" BASIS,
-- WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
-- See the License for the specific language governing permissions and
-- limitations under the License.
--

-- stripped: this comment is outside every dollar-quoted body
CREATE TABLE stamped (id int, updated_at timestamp);

CREATE OR REPLACE FUNCTION trigger_set_timestamp()
    RETURNS TRIGGER AS
$$
BEGIN
    -- kept: this comment is inside the function body
    NEW.updated_at = CURRENT_TIMESTAMP AT TIME ZONE 'UTC';
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER set_timestamp BEFORE INSERT ON stamped
    FOR EACH ROW EXECUTE FUNCTION trigger_set_timestamp();

DO $body$
DECLARE
    n int := 1;
BEGIN
    INSERT INTO stamped (id) VALUES (n);
END
$body$;
