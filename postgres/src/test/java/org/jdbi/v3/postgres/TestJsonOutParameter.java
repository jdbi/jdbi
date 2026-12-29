/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jdbi.v3.postgres;

import java.sql.Types;

import de.softwareforge.testing.postgres.junit5.EmbeddedPgExtension;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.junit5.SharedEmbeddedPgExtension;
import org.jdbi.v3.core.qualifier.QualifiedType;
import org.jdbi.v3.json.EncodedJson;
import org.jdbi.v3.testing.junit5.JdbiExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

public class TestJsonOutParameter {

    private static final QualifiedType<String> ENCODED_JSON = QualifiedType.of(String.class).with(EncodedJson.class);

    @RegisterExtension
    public static SharedEmbeddedPgExtension sharedPg = new SharedEmbeddedPgExtension();

    private static EmbeddedPgExtension pg = SharedEmbeddedPgExtension.instance();

    @RegisterExtension
    public JdbiExtension pgExtension = JdbiExtension.postgres(pg).withPlugin(new PostgresPlugin());

    private Handle handle;

    @BeforeEach
    void setUp() {
        handle = pgExtension.getSharedHandle();
    }

    @Test
    void readsJson() {
        assertThat(callReturning("jsonb", "'[1]'", Types.OTHER)).isEqualTo("[1]");
        assertThat(callReturning("json", "'[1]'", Types.OTHER)).isEqualTo("[1]");
        assertThat(callReturning("jsonb", "NULL", Types.OTHER)).isNull();
    }

    @Test
    void usesTheStringMapperForOtherValues() {
        handle.registerColumnMapper(String.class, (r, i, ctx) -> "mapped " + r.getString(i));

        assertThat(callReturning("text", "'[1]'", Types.VARCHAR)).isEqualTo("mapped [1]");
        assertThat(handle.createQuery("SELECT '[1]'::jsonb").mapTo(ENCODED_JSON).one()).isEqualTo("mapped [1]");
    }

    private String callReturning(String sqlType, String value, int jdbcType) {
        handle.execute("DROP FUNCTION IF EXISTS produce");
        handle.execute("CREATE FUNCTION produce(OUT result " + sqlType + ") AS $$ SELECT " + value + "::" + sqlType + " $$ LANGUAGE sql");
        return handle.createCall("{:result = call produce()}")
            .registerOutParameter("result", jdbcType)
            .invoke(out -> {
                return out.getParameter("result", ENCODED_JSON);
            });
    }
}
