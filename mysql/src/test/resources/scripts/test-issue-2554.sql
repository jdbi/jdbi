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

-- Keep five statements so that Connector/J rewrites the batch. Rewritten batches reject
-- statements that return result sets as of Connector/J 9.6.
CREATE PROCEDURE QWE()
BEGIN
END;

DROP PROCEDURE QWE;
CREATE TEMPORARY TABLE issue2554 (id INT);
INSERT INTO issue2554 VALUES (1);
DROP TEMPORARY TABLE issue2554;
