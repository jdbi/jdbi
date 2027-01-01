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
package org.jdbi.v3.core.statement;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.generic.GenericType;
import org.jdbi.v3.core.junit5.PgDatabaseExtension;
import org.jdbi.v3.core.mapper.ColumnMappers;
import org.jdbi.v3.core.mapper.NoSuchMapperException;
import org.jdbi.v3.core.qualifier.QualifiedType;
import org.jdbi.v3.core.qualifier.Qualifier;
import org.jdbi.v3.core.result.UnableToProduceResultException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TestOutParameterMapping {

    private static final QualifiedType<String> SHOUTED = QualifiedType.of(String.class).with(Shouted.class);

    @RegisterExtension
    public PgDatabaseExtension pgExtension = PgDatabaseExtension.instance();

    private Handle h;

    @BeforeEach
    void setUp() {
        h = pgExtension.getSharedHandle();
    }

    @Test
    void mapsWithBuiltInColumnMappers() {
        assertThat(callReturning("int", "7", Types.INTEGER).invoke(readAs(Integer.class))).isEqualTo(7);
        assertThat(callReturning("int", "7", Types.INTEGER).invoke(readAs(int.class))).isEqualTo(7);
        assertThat(callReturning("numeric", "1.50", Types.NUMERIC).invoke(readAs(BigDecimal.class))).isEqualTo("1.50");
        assertThat(callReturning("text", "'SECONDS'", Types.VARCHAR).invoke(readAs(TimeUnit.class))).isEqualTo(TimeUnit.SECONDS);
        assertThat(callReturning("timestamptz", "'2026-01-02T03:04:05Z'", Types.TIMESTAMP).invoke(readAs(Instant.class)))
            .isEqualTo("2026-01-02T03:04:05Z");
    }

    @Test
    void mapsGenericTypes() {
        List<String> list = callReturning("text[]", "ARRAY['a', 'b']", Types.ARRAY)
            .invoke(out -> {
                return out.getParameter("result", new GenericType<List<String>>() {});
            });
        assertThat(list).containsExactly("a", "b");

        Optional<Integer> optional = callReturning("int", "7", Types.INTEGER)
            .invoke(out -> {
                return out.getParameter(0, new GenericType<Optional<Integer>>() {});
            });
        assertThat(optional).contains(7);
    }

    @Test
    void mapsQualifiedTypes() {
        h.registerColumnMapper(SHOUTED, (r, i, ctx) -> r.getString(i) + "!");

        String byName = callReturning("text", "'hi'", Types.VARCHAR).invoke(out -> {
            return out.getParameter("result", SHOUTED);
        });
        String byPosition = callReturning("text", "'hi'", Types.VARCHAR).invoke(out -> {
            return out.getParameter(0, SHOUTED);
        });

        assertThat(byName).isEqualTo("hi!");
        assertThat(byPosition).isEqualTo("hi!");
    }

    @Test
    void theColumnMapperDecidesTheResultForNull() {
        assertThat(callReturning("int", "NULL", Types.INTEGER).invoke(readAs(Integer.class))).isNull();
        assertThat(callReturning("int", "NULL", Types.INTEGER).invoke(readAs(int.class))).isZero();
        assertThat(callReturning("int", "NULL", Types.INTEGER).invoke(readAs(OptionalInt.class))).isEqualTo(OptionalInt.empty());
    }

    @Test
    void namesTheParameterWhenAPrimitiveCannotBeNull() {
        h.configure(ColumnMappers.class, c -> c.setCoalesceNullPrimitivesToDefaults(false));

        assertThatThrownBy(() -> callReturning("int", "NULL", Types.INTEGER).invoke(readAs(int.class)))
            .isInstanceOf(UnableToProduceResultException.class)
            .hasMessageContaining("Parameter 'result'");
    }

    @Test
    void failsWithoutAColumnMapper() {
        assertThatThrownBy(() -> callReturning("int", "7", Types.INTEGER).invoke(readAs(Thread.class)))
            .isInstanceOf(NoSuchMapperException.class)
            .hasMessageContaining("java.lang.Thread");
    }

    @Test
    void failsForAnUnknownParameter() {
        assertThatThrownBy(() -> callReturning("int", "7", Types.INTEGER).invoke(out -> {
            return out.getParameter("other", Integer.class);
        })).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reportsAConversionThatTheDriverRejects() {
        assertThatThrownBy(() -> callReturning("int", "7", Types.INTEGER).invoke(readAs(Long.class)))
            .isInstanceOf(UnableToExecuteStatementException.class)
            .hasCauseInstanceOf(SQLException.class);
    }

    @Test
    void rejectsAParameterWithACallableStatementMapper() {
        Call call = h.createCall("{:result = call produce()}");
        createFunction("int", "7");
        call.registerOutParameter("result", Types.INTEGER, (position, stmt) -> "<" + stmt.getInt(position) + ">");

        try (OutParameters out = call.invoke()) {
            assertThat(out.getObject("result")).isEqualTo("<7>");
            assertThatThrownBy(() -> out.getParameter("result", Integer.class))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Parameter 'result'");
        }
    }

    @Test
    void failsAfterClose() {
        OutParameters out = callReturning("int", "7", Types.INTEGER).invoke();
        out.close();

        assertThatThrownBy(() -> out.getParameter("result", Integer.class))
            .isInstanceOf(UnableToExecuteStatementException.class);
    }

    private static <T> Function<OutParameters, T> readAs(Class<T> type) {
        return out -> out.getParameter("result", type);
    }

    private Call callReturning(String sqlType, String value, int jdbcType) {
        createFunction(sqlType, value);
        return h.createCall("{:result = call produce()}").registerOutParameter("result", jdbcType);
    }

    private void createFunction(String sqlType, String value) {
        h.execute("DROP FUNCTION IF EXISTS produce");
        h.execute("CREATE FUNCTION produce(OUT result " + sqlType + ") AS $$ SELECT (" + value + ")::" + sqlType + " $$ LANGUAGE sql");
    }

    @Qualifier
    @Retention(RetentionPolicy.RUNTIME)
    @interface Shouted {}
}
