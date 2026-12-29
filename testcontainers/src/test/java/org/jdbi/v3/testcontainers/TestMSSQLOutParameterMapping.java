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
package org.jdbi.v3.testcontainers;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;

import org.jdbi.v3.core.mapper.ColumnMappers;
import org.jdbi.v3.core.qualifier.QualifiedType;
import org.jdbi.v3.core.qualifier.Qualifier;
import org.jdbi.v3.core.statement.Call;
import org.jdbi.v3.core.statement.OutParameters;
import org.jdbi.v3.sqlobject.SqlObjectPlugin;
import org.jdbi.v3.sqlobject.customizer.OutParameter;
import org.jdbi.v3.sqlobject.statement.SqlCall;
import org.jdbi.v3.testing.junit5.JdbiExtension;
import org.jdbi.v3.testing.junit5.tc.JdbiTestcontainersExtension;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.containers.MSSQLServerContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("slow")
@Testcontainers
class TestMSSQLOutParameterMapping {

    private static final QualifiedType<String> SHOUTED = QualifiedType.of(String.class).with(Shouted.class);

    @Container
    static JdbcDatabaseContainer<?> dbContainer = new MSSQLServerContainer<>("mcr.microsoft.com/mssql/server:2022-latest")
        .acceptLicense();

    @RegisterExtension
    JdbiExtension extension = JdbiTestcontainersExtension.instance(dbContainer)
        .withPlugin(new SqlObjectPlugin())
        .withInitializer((ds, h) -> {
            h.execute("""
                CREATE PROCEDURE produce_values
                @num INT OUTPUT, @txt VARCHAR(64) OUTPUT, @dy DATE OUTPUT, @moment DATETIME2 OUTPUT
                AS
                BEGIN
                SELECT @num = 7, @txt = 'SECONDS', @dy = '2026-01-02', @moment = '2026-01-02T03:04:05';
                END;""");
            h.execute("""
                CREATE PROCEDURE produce_nulls
                @num INT OUTPUT, @txt VARCHAR(64) OUTPUT, @dy DATE OUTPUT
                AS
                BEGIN
                SELECT @num = NULL, @txt = NULL, @dy = NULL;
                END;""");
            h.execute("""
                CREATE PROCEDURE produce_text
                @txt VARCHAR(64) OUTPUT
                AS
                BEGIN
                SELECT @txt = 'SECONDS';
                END;""");
        })
        .withConfig(ColumnMappers.class, c -> c.register(SHOUTED, (r, i, ctx) -> r.getString(i) + "!"));

    @Test
    void mapsOutParameters() {
        try (Call call = extension.getSharedHandle().createCall("{call produce_values(:number, :text, :day, :moment)}")) {
            OutParameters out = call
                .registerOutParameter("number", Types.INTEGER)
                .registerOutParameter("text", Types.VARCHAR)
                .registerOutParameter("day", Types.DATE)
                .registerOutParameter("moment", Types.TIMESTAMP)
                .invoke();

            assertThat(out.getParameter("number", Integer.class)).isEqualTo(7);
            assertThat(out.getParameter("number", Long.class)).isEqualTo(7L);
            assertThat(out.getParameter("text", TimeUnit.class)).isEqualTo(TimeUnit.SECONDS);
            assertThat(out.getParameter("text", SHOUTED)).isEqualTo("SECONDS!");
            assertThat(out.getParameter("day", LocalDate.class)).isEqualTo("2026-01-02");
            assertThat(out.getParameter("moment", LocalDateTime.class)).isEqualTo("2026-01-02T03:04:05");
        }
    }

    @Test
    void mapsNull() {
        try (Call call = extension.getSharedHandle().createCall("{call produce_nulls(:number, :text, :day)}")) {
            OutParameters out = call
                .registerOutParameter("number", Types.INTEGER)
                .registerOutParameter("text", Types.VARCHAR)
                .registerOutParameter("day", Types.DATE)
                .invoke();

            assertThat(out.getParameter("number", Integer.class)).isNull();
            assertThat(out.getParameter("number", OptionalInt.class)).isEqualTo(OptionalInt.empty());
            assertThat(out.getParameter("text", String.class)).isNull();
            assertThat(out.getParameter("day", LocalDate.class)).isNull();
        }
    }

    @Test
    void returnsOutParameterFromSqlObject() {
        assertThat(extension.getJdbi().onDemand(ProcedureDao.class).shoutedText()).isEqualTo("SECONDS!");
    }

    public interface ProcedureDao {
        @SqlCall("{call produce_text(:text)}")
        @OutParameter(name = "text", sqlType = Types.VARCHAR)
        @Shouted
        String shoutedText();
    }

    @Qualifier
    @Retention(RetentionPolicy.RUNTIME)
    public @interface Shouted {}
}
