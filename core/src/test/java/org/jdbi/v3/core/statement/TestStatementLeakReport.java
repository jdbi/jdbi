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

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jdbi.v3.core.CloseException;
import org.jdbi.v3.core.ConnectionFactory;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.HandleListener;
import org.jdbi.v3.core.Handles;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.junit5.H2DatabaseExtension;
import org.jdbi.v3.core.result.ResultIterator;
import org.jdbi.v3.core.transaction.TransactionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TestStatementLeakReport {

    private static final String SELECT_A = "SELECT name FROM users WHERE id = 1";
    private static final String SELECT_B = "SELECT name FROM users WHERE id = 2";
    private static final String UPDATE_A = "UPDATE users SET name = 'Alicia' WHERE id = 1";
    private static final String UPDATE_B = "UPDATE users SET name = 'Bobby' WHERE id = 2";
    private static final String CALL_TWICE = ":result = call twice(:value)";

    @RegisterExtension
    public H2DatabaseExtension h2Extension = H2DatabaseExtension.instance()
        .withInitializer(H2DatabaseExtension.USERS_INITIALIZER);

    private final List<String> events = new CopyOnWriteArrayList<>();

    private Jdbi jdbi;

    @BeforeEach
    void setUp() {
        jdbi = h2Extension.getJdbi();
        jdbi.useHandle(handle -> handle.execute("CREATE ALIAS twice FOR \"" + TestStatementLeakReport.class.getName() + ".twice\""));
        jdbi.getConfig(SqlStatements.class).addContextListener(new StatementContextListener() {
            @Override
            public void contextCleaned(StatementContext statementContext) {
                events.add("cleaned " + statementContext.getRawSql());
            }
        });
    }

    @Test
    void testReportBeforeCleanup() {
        jdbi.getConfig(Handles.class).addListener(new RecordingListener());
        jdbi.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);

        try (Handle handle = jdbi.open()) {
            handle.createQuery(SELECT_A).mapTo(String.class).iterator();
        }

        assertThat(events).containsExactly("leaked " + SELECT_A, "cleaned " + SELECT_A);
    }

    @Test
    void testCallbackHandleReportsByDefault() {
        jdbi.getConfig(Handles.class).addListener(new RecordingListener());

        jdbi.useHandle(handle -> handle.createQuery(SELECT_A).mapTo(String.class).iterator());

        assertThat(events).containsExactly("leaked " + SELECT_A, "cleaned " + SELECT_A);
    }

    @Test
    void testClosedStatementsAreNotReported() {
        jdbi.getConfig(Handles.class).addListener(new RecordingListener());

        jdbi.useHandle(handle -> {
            assertThat(handle.createQuery(SELECT_A).mapTo(String.class).one()).isEqualTo("Alice");
            try (Query query = handle.createQuery(SELECT_B)) {
                assertThat(query.mapTo(String.class).one()).isEqualTo("Bob");
            }
            try (ResultIterator<String> iterator = handle.createQuery(SELECT_A).mapTo(String.class).iterator()) {
                assertThat(iterator.next()).isEqualTo("Alice");
            }
        });

        assertThat(events).noneMatch(event -> event.startsWith("leaked"));
    }

    @Test
    void testUnattachedStatementIsNotReported() {
        jdbi.getConfig(Handles.class).addListener(new RecordingListener());

        try (Handle handle = jdbi.open()) {
            try (ResultIterator<String> iterator = handle.createQuery(SELECT_A).mapTo(String.class).iterator()) {
                handle.close();
                assertThat(events).isEmpty();
            }
        }
    }

    @Test
    void testExplicitAttachReportsOnce() {
        jdbi.getConfig(Handles.class).addListener(new RecordingListener());

        jdbi.useHandle(handle -> handle.createQuery(SELECT_A).attachToHandleForCleanup().mapTo(String.class).iterator());

        assertThat(events).containsExactly("leaked " + SELECT_A, "cleaned " + SELECT_A);
    }

    @Test
    void testScriptIsNotReported() {
        jdbi.getConfig(Handles.class).addListener(new StrictListener());

        List<String> names = jdbi.withHandle(handle -> {
            handle.createScript(UPDATE_A).execute();
            handle.createScript(UPDATE_B).executeAsSeparateStatements();
            return handle.createQuery("SELECT name FROM users ORDER BY id").mapTo(String.class).list();
        });

        assertThat(names).containsExactly("Alicia", "Bobby");
    }

    @Test
    void testCallInvokeWithCallbackIsNotReported() {
        jdbi.getConfig(Handles.class).addListener(new StrictListener());
        List<Integer> results = new CopyOnWriteArrayList<>();
        Consumer<OutParameters> addResult = out -> results.add(out.getInt("result"));
        Function<OutParameters, Integer> readResult = out -> out.getInt("result");

        jdbi.useHandle(handle -> {
            createTwiceCall(handle, 21).invoke(addResult);
            results.add(createTwiceCall(handle, 4).invoke(readResult));
        });

        assertThat(results).containsExactly(42, 8);
        assertThat(events).containsExactly("cleaned " + CALL_TWICE, "cleaned " + CALL_TWICE);
    }

    @Test
    void testCallInvokeOutParametersAreReported() {
        jdbi.getConfig(Handles.class).addListener(new RecordingListener());

        int result = jdbi.withHandle(handle -> createTwiceCall(handle, 21).invoke().getInt("result"));

        assertThat(result).isEqualTo(42);
        assertThat(events).containsExactly("leaked " + CALL_TWICE, "cleaned " + CALL_TWICE);
    }

    @Test
    void testClosedOutParametersAreNotReported() {
        jdbi.getConfig(Handles.class).addListener(new StrictListener());

        int result = jdbi.withHandle(handle -> {
            try (OutParameters out = createTwiceCall(handle, 21).invoke()) {
                return out.getInt("result");
            }
        });

        assertThat(result).isEqualTo(42);
        assertThat(events).containsExactly("cleaned " + CALL_TWICE);
    }

    @Test
    void testUnclosedOutParametersAreReportedAsCall() {
        List<String> types = new CopyOnWriteArrayList<>();
        jdbi.getConfig(Handles.class).addListener(new HandleListener() {
            @Override
            public void statementLeaked(Handle handle, StatementContext statementContext) {
                types.add(statementContext.describeJdbiStatementType());
            }
        });

        jdbi.useHandle(handle -> createTwiceCall(handle, 21).invoke());

        assertThat(types).containsExactly("Call");
    }

    @Test
    void testEmptyBatchIsNotReported() {
        jdbi.getConfig(Handles.class).addListener(new StrictListener());

        int[] counts = jdbi.withHandle(handle -> handle.createBatch().execute());

        assertThat(counts).isEmpty();
        assertThat(events).singleElement().asString().startsWith("cleaned");
    }

    @Test
    void testCleanDoesNotReport() {
        jdbi.getConfig(Handles.class).addListener(new RecordingListener());

        jdbi.useHandle(handle -> {
            handle.createQuery(SELECT_A).mapTo(String.class).iterator();
            handle.clean();
        });

        assertThat(events).containsExactly("cleaned " + SELECT_A);
    }

    @Test
    void testHandleScopedListener() {
        try (Handle handle = jdbi.open()) {
            handle.addHandleListener(new RecordingListener());
            handle.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);
            handle.createQuery(SELECT_A).mapTo(String.class).iterator();
        }

        jdbi.useHandle(handle -> handle.createQuery(SELECT_B).mapTo(String.class).iterator());

        assertThat(events).containsExactly("leaked " + SELECT_A, "cleaned " + SELECT_A, "cleaned " + SELECT_B);
    }

    @Test
    void testStrictListenerFailsCloseAfterCleanup() throws SQLException {
        List<Handle> closedHandles = new CopyOnWriteArrayList<>();
        jdbi.getConfig(Handles.class).addListener(new StrictListener() {
            @Override
            public void handleClosed(Handle handle) {
                closedHandles.add(handle);
            }
        });

        Handle handle = jdbi.open();
        handle.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);
        handle.createQuery(SELECT_A).mapTo(String.class).iterator();

        assertThatThrownBy(handle::close)
            .isInstanceOf(CloseException.class)
            .cause()
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("leaked " + SELECT_A);

        assertThat(events).containsExactly("cleaned " + SELECT_A);
        assertThat(handle.isClosed()).isTrue();
        assertThat(handle.isClean()).isTrue();
        assertThat(handle.getConnection().isClosed()).isTrue();
        assertThat(closedHandles).containsExactly(handle);
    }

    @Test
    void testStrictListenerWithOpenTransaction() throws SQLException {
        jdbi.getConfig(Handles.class).addListener(new StrictListener());

        Handle handle = jdbi.open();
        handle.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);
        handle.begin();
        handle.createQuery(SELECT_A).mapTo(String.class).iterator();

        assertThatThrownBy(handle::close)
            .isInstanceOf(TransactionException.class)
            .satisfies(e -> assertThat(e.getSuppressed())
                .singleElement()
                .isInstanceOf(IllegalStateException.class)
                .hasFieldOrPropertyWithValue("message", "leaked " + SELECT_A));

        assertThat(events).containsExactly("cleaned " + SELECT_A);
        assertThat(handle.isClosed()).isTrue();
        assertThat(handle.getConnection().isClosed()).isTrue();
    }

    @Test
    void testStrictListenerWhenConnectionCloseFails() {
        Jdbi failingCloseJdbi = Jdbi.create(new ConnectionFactory() {
            @Override
            public Connection openConnection() throws SQLException {
                return DriverManager.getConnection(h2Extension.getUri());
            }

            @Override
            public void closeConnection(Connection conn) throws SQLException {
                conn.close();
                throw new SQLException("connection close failed");
            }
        });
        failingCloseJdbi.getConfig(Handles.class).addListener(new StrictListener());

        Handle handle = failingCloseJdbi.open();
        handle.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);
        handle.createQuery(SELECT_A).mapTo(String.class).iterator();

        assertThatThrownBy(handle::close)
            .isInstanceOf(CloseException.class)
            .hasMessage("Unable to close Connection")
            .satisfies(e -> {
                assertThat(e.getCause()).hasMessage("connection close failed");
                assertThat(e.getSuppressed())
                    .singleElement()
                    .isInstanceOf(IllegalStateException.class)
                    .hasFieldOrPropertyWithValue("message", "leaked " + SELECT_A);
            });

        assertThat(handle.isClosed()).isTrue();
    }

    @Test
    void testStrictListenerSuppressesFurtherReports() {
        jdbi.getConfig(Handles.class).addListener(new StrictListener());

        assertThatThrownBy(() -> jdbi.useHandle(handle -> {
            handle.createQuery(SELECT_A).mapTo(String.class).iterator();
            handle.createQuery(SELECT_B).mapTo(String.class).iterator();
        }))
            .isInstanceOf(CloseException.class)
            .satisfies(e -> {
                assertThat(e.getCause()).hasMessage("leaked " + SELECT_B);
                assertThat(e.getSuppressed()).hasSize(1);
                assertThat(e.getSuppressed()[0]).hasMessage("leaked " + SELECT_A);
            });

        assertThat(events).containsExactlyInAnyOrder("cleaned " + SELECT_A, "cleaned " + SELECT_B);
    }

    @Test
    void testStatementAttachedAfterCloseIsNotReported() {
        jdbi.getConfig(Handles.class).addListener(new StrictListener());

        try (Handle handle = jdbi.open()) {
            Query query = handle.createQuery(SELECT_A);
            assertThat(query.mapTo(String.class).one()).isEqualTo("Alice");
            query.attachToHandleForCleanup();
        }

        assertThat(events).noneMatch(event -> event.startsWith("leaked"));
    }

    @Test
    void testStatementThatRunsAgainAfterLateAttachIsReported() {
        jdbi.getConfig(Handles.class).addListener(new RecordingListener());

        try (Handle handle = jdbi.open()) {
            Query query = handle.createQuery(SELECT_A);
            assertThat(query.mapTo(String.class).one()).isEqualTo("Alice");
            query.attachToHandleForCleanup();
            query.mapTo(String.class).iterator();
        }

        assertThat(events).filteredOn(event -> event.startsWith("leaked")).containsExactly("leaked " + SELECT_A);
    }

    @Test
    void testStatementClosedWhileHandleClosesIsNotReported() {
        List<StatementContext> created = new CopyOnWriteArrayList<>();
        jdbi.getConfig(SqlStatements.class).addContextListener(new StatementContextListener() {
            @Override
            public void contextCreated(StatementContext statementContext) {
                created.add(statementContext);
            }
        });
        jdbi.getConfig(Handles.class).addListener(new HandleListener() {
            @Override
            public void statementLeaked(Handle handle, StatementContext statementContext) {
                events.add("leaked " + statementContext.getRawSql());
                // closes the other leaked statement after the handle started to close, as another thread could
                created.stream().filter(context -> context != statementContext).forEach(StatementContext::close);
            }
        });

        jdbi.useHandle(handle -> {
            handle.createQuery(SELECT_A).mapTo(String.class).iterator();
            handle.createQuery(SELECT_B).mapTo(String.class).iterator();
        });

        assertThat(events).filteredOn(event -> event.startsWith("leaked")).containsExactly("leaked " + SELECT_B);
        assertThat(events).contains("cleaned " + SELECT_A, "cleaned " + SELECT_B);
    }

    @Test
    void testEveryListenerIsCalled() {
        jdbi.getConfig(Handles.class).addListener(new PrefixListener("first"));
        jdbi.getConfig(Handles.class).addListener(new PrefixListener("second"));

        jdbi.useHandle(handle -> handle.createQuery(SELECT_A).mapTo(String.class).iterator());

        assertThat(events).containsExactly("first " + SELECT_A, "second " + SELECT_A, "cleaned " + SELECT_A);
    }

    @Test
    void testListenerErrorDoesNotStopClose() throws SQLException {
        List<Handle> closedHandles = new CopyOnWriteArrayList<>();
        jdbi.getConfig(Handles.class).addListener(new HandleListener() {
            @Override
            public void statementLeaked(Handle handle, StatementContext statementContext) {
                throw new AssertionError("leaked " + statementContext.getRawSql());
            }

            @Override
            public void handleClosed(Handle handle) {
                closedHandles.add(handle);
            }
        });
        jdbi.getConfig(Handles.class).addListener(new PrefixListener("second"));

        Handle handle = jdbi.open();
        handle.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);
        handle.createQuery(SELECT_A).mapTo(String.class).iterator();

        assertThatThrownBy(handle::close)
            .isInstanceOf(CloseException.class)
            .cause()
            .isInstanceOf(AssertionError.class)
            .hasMessage("leaked " + SELECT_A);

        assertThat(events).containsExactly("second " + SELECT_A, "cleaned " + SELECT_A);
        assertThat(handle.isClean()).isTrue();
        assertThat(handle.getConnection().isClosed()).isTrue();
        assertThat(closedHandles).containsExactly(handle);
    }

    @Test
    void testCreatorRecipeFindsCreatorAndKeepsNoEntries() {
        Map<StatementContext, Throwable> creators = new ConcurrentHashMap<>();
        List<Throwable> reportedCreators = new CopyOnWriteArrayList<>();
        jdbi.getConfig(SqlStatements.class).addContextListener(new StatementContextListener() {
            @Override
            public void contextCreated(StatementContext context) {
                creators.put(context, new Throwable("statement created here"));
            }

            @Override
            public void contextCleaned(StatementContext context) {
                creators.remove(context);
            }
        });
        jdbi.getConfig(Handles.class).addListener(new HandleListener() {
            @Override
            public void statementLeaked(Handle handle, StatementContext context) {
                reportedCreators.add(creators.get(context));
            }
        });

        jdbi.useHandle(handle -> {
            assertThat(handle.createQuery(SELECT_B).mapTo(String.class).one()).isEqualTo("Bob");
            handle.createQuery(SELECT_A).mapTo(String.class).iterator();
        });

        assertThat(reportedCreators).singleElement().satisfies(creator -> assertThat(creator.getStackTrace())
            .anyMatch(element -> element.getMethodName().contains("testCreatorRecipeFindsCreatorAndKeepsNoEntries")));
        assertThat(creators).isEmpty();
    }

    private static Call createTwiceCall(Handle handle, int value) {
        return handle.createCall(CALL_TWICE)
            .bind("value", value)
            .registerOutParameter("result", Types.INTEGER);
    }

    public static int twice(int value) {
        return value * 2;
    }

    private class RecordingListener implements HandleListener {
        @Override
        public void statementLeaked(Handle handle, StatementContext statementContext) {
            events.add("leaked " + statementContext.getRawSql());
        }
    }

    private class PrefixListener implements HandleListener {
        private final String prefix;

        PrefixListener(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public void statementLeaked(Handle handle, StatementContext statementContext) {
            events.add(prefix + " " + statementContext.getRawSql());
        }
    }

    private static class StrictListener implements HandleListener {
        @Override
        public void statementLeaked(Handle handle, StatementContext statementContext) {
            throw new IllegalStateException("leaked " + statementContext.getRawSql());
        }
    }
}
