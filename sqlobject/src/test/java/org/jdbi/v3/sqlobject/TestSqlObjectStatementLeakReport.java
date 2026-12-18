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
package org.jdbi.v3.sqlobject;

import java.sql.ResultSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.HandleListener;
import org.jdbi.v3.core.Handles;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.result.ResultIterator;
import org.jdbi.v3.core.statement.OutParameters;
import org.jdbi.v3.core.statement.SqlStatements;
import org.jdbi.v3.core.statement.StatementContext;
import org.jdbi.v3.sqlobject.customizer.Bind;
import org.jdbi.v3.sqlobject.customizer.OutParameter;
import org.jdbi.v3.sqlobject.statement.GetGeneratedKeys;
import org.jdbi.v3.sqlobject.statement.SqlBatch;
import org.jdbi.v3.sqlobject.statement.SqlCall;
import org.jdbi.v3.sqlobject.statement.SqlQuery;
import org.jdbi.v3.sqlobject.statement.SqlScript;
import org.jdbi.v3.testing.junit5.JdbiExtension;
import org.jdbi.v3.testing.junit5.internal.JdbiExtensionInitializers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static java.sql.Types.INTEGER;

import static org.assertj.core.api.Assertions.assertThat;

public class TestSqlObjectStatementLeakReport {

    private static final String CALL_TWICE = ":result = call twice(:value)";
    private static final String COUNT = "select count(*) from something";
    private static final String NAMES = "select name from something order by id";
    private static final String INSERT = "insert into something (id, name) values (:id, :name)";

    @RegisterExtension
    public JdbiExtension h2Extension = JdbiExtension.h2().withInitializer(JdbiExtensionInitializers.something()).withPlugin(new SqlObjectPlugin());

    private final List<String> leaked = new CopyOnWriteArrayList<>();

    private Jdbi jdbi;

    @BeforeEach
    void setUp() {
        jdbi = h2Extension.getJdbi();
        jdbi.useHandle(handle -> handle.execute("CREATE ALIAS twice FOR \"" + TestSqlObjectStatementLeakReport.class.getName() + ".twice\""));
        jdbi.getConfig(Handles.class).addListener(new HandleListener() {
            @Override
            public void statementLeaked(Handle handle, StatementContext statementContext) {
                leaked.add(statementContext.getRawSql());
            }
        });
    }

    @Test
    void sqlScriptIsNotReported() {
        int count = jdbi.withHandle(handle -> {
            Dao dao = handle.attach(Dao.class);
            dao.insertTwo();
            return dao.count();
        });

        assertThat(count).isEqualTo(2);
        assertThat(leaked).isEmpty();
    }

    @Test
    void sqlCallIsNotReported() {
        List<Integer> results = new CopyOnWriteArrayList<>();

        jdbi.useHandle(handle -> {
            Dao dao = handle.attach(Dao.class);
            dao.callTwice(1);
            dao.callTwice(21, out -> {
                results.add(out.getInt("result"));
            });
            results.add(dao.callTwice(4, (Function<OutParameters, Integer>) out -> out.getInt("result")));
        });

        assertThat(results).containsExactly(42, 8);
        assertThat(leaked).isEmpty();
    }

    @Test
    void sqlCallReturningOutParametersIsReported() {
        int result = jdbi.withHandle(handle -> handle.attach(Dao.class).callTwiceForOutParameters(21).getInt("result"));

        assertThat(result).isEqualTo(42);
        assertThat(leaked).containsExactly(CALL_TWICE);
    }

    @Test
    void closedSqlCallOutParametersAreNotReported() {
        int result = jdbi.withHandle(handle -> {
            try (OutParameters out = handle.attach(Dao.class).callTwiceForOutParameters(21)) {
                return out.getInt("result");
            }
        });

        assertThat(result).isEqualTo(42);
        assertThat(leaked).isEmpty();
    }

    @Test
    void onDemandScannerThatClosesOnlyTheResultSetIsReportedOnce() {
        jdbi.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);

        assertThat(jdbi.onDemand(Dao.class).countClosingOnlyTheResultSet()).isZero();

        assertThat(leaked).containsExactly(COUNT);
    }

    @Test
    void onDemandSqlCallReturningOutParametersIsReportedOnce() {
        jdbi.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);

        jdbi.onDemand(Dao.class).callTwiceForOutParameters(21);

        assertThat(leaked).containsExactly(CALL_TWICE);
    }

    @Test
    void emptySqlBatchIsNotReported() {
        int[] counts = jdbi.withHandle(handle -> handle.attach(Dao.class).insertAll(List.of(), List.of()));

        assertThat(counts).isEmpty();
        assertThat(leaked).isEmpty();
    }

    @Test
    void sqlQueryIteratorThatIsNotClosedIsReported() {
        String first = jdbi.withHandle(handle -> {
            Dao dao = handle.attach(Dao.class);
            dao.insertTwo();
            return dao.iterateNames().next();
        });

        assertThat(first).isEqualTo("Alice");
        assertThat(leaked).containsExactly(NAMES);
    }

    @Test
    void unreadSqlBatchKeysAreReported() {
        int firstId = jdbi.withHandle(handle -> handle.attach(Dao.class).insertAllReturningIds(List.of(1, 2), List.of("Alice", "Bob")).next());

        assertThat(firstId).isOne();
        assertThat(leaked).containsExactly(INSERT);
    }

    public interface Dao extends SqlObject {
        @SqlScript("insert into something (id, name) values (1, 'Alice')")
        @SqlScript("insert into something (id, name) values (2, 'Bob')")
        void insertTwo();

        @SqlQuery(COUNT)
        int count();

        default int countClosingOnlyTheResultSet() {
            return getHandle().createQuery(COUNT).scanResultSet((resultSetSupplier, ctx) -> {
                try (ResultSet resultSet = resultSetSupplier.get()) {
                    resultSet.next();
                    return resultSet.getInt(1);
                }
            });
        }

        @SqlQuery(NAMES)
        ResultIterator<String> iterateNames();

        @SqlBatch(INSERT)
        @GetGeneratedKeys("id")
        ResultIterator<Integer> insertAllReturningIds(@Bind("id") List<Integer> ids, @Bind("name") List<String> names);

        @SqlBatch(INSERT)
        int[] insertAll(@Bind("id") List<Integer> ids, @Bind("name") List<String> names);

        @SqlCall(CALL_TWICE)
        @OutParameter(name = "result", sqlType = INTEGER)
        void callTwice(@Bind("value") int value);

        @SqlCall(CALL_TWICE)
        @OutParameter(name = "result", sqlType = INTEGER)
        void callTwice(@Bind("value") int value, Consumer<OutParameters> consumer);

        @SqlCall(CALL_TWICE)
        @OutParameter(name = "result", sqlType = INTEGER)
        int callTwice(@Bind("value") int value, Function<OutParameters, Integer> function);

        @SqlCall(CALL_TWICE)
        @OutParameter(name = "result", sqlType = INTEGER)
        OutParameters callTwiceForOutParameters(@Bind("value") int value);
    }

    public static int twice(int value) {
        return value * 2;
    }
}
