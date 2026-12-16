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

import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jdbi.v3.core.CloseException;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.junit5.H2DatabaseExtension;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

public class TestCallAndScriptClose {

    private static final String INSERT_SCRIPT = "INSERT INTO users (id, name) VALUES (3, 'Charlie');"
        + "UPDATE users SET name = 'Bobby Tables' WHERE id = 2;";

    private static final TemplateEngine FAILING_TEMPLATE_ENGINE = (template, ctx) -> {
        throw new IllegalStateException("template failed");
    };

    @RegisterExtension
    public H2DatabaseExtension h2Extension = H2DatabaseExtension.instance()
        .withInitializer(H2DatabaseExtension.USERS_INITIALIZER);

    private final Set<StatementContext> openContexts = ConcurrentHashMap.newKeySet();
    private final List<StatementContext> cleanedContexts = new CopyOnWriteArrayList<>();

    private Jdbi jdbi;
    private Handle handle;

    @BeforeEach
    void setUp() {
        jdbi = h2Extension.getJdbi();
        jdbi.getConfig(SqlStatements.class).addContextListener(new StatementContextListener() {
            @Override
            public void contextCreated(StatementContext statementContext) {
                openContexts.add(statementContext);
            }

            @Override
            public void contextCleaned(StatementContext statementContext) {
                openContexts.remove(statementContext);
                cleanedContexts.add(statementContext);
            }
        });
        handle = jdbi.open();
        handle.execute("CREATE ALIAS IF NOT EXISTS twice FOR \"" + TestCallAndScriptClose.class.getName() + ".twice\"");
        openContexts.clear();
        cleanedContexts.clear();
    }

    @AfterEach
    void tearDown() {
        handle.close();
    }

    @Test
    void scriptExecuteClosesContext() {
        assertThat(handle.createScript(INSERT_SCRIPT).execute()).containsExactly(1, 1);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void scriptExecuteAsSeparateStatementsClosesContext() {
        handle.createScript(INSERT_SCRIPT).executeAsSeparateStatements();

        assertThat(openContexts).isEmpty();
        assertThat(handle.createQuery("SELECT name FROM users WHERE id = 3").mapTo(String.class).one()).isEqualTo("Charlie");
    }

    @Test
    void failedScriptClosesContext() {
        assertThatThrownBy(() -> handle.createScript("INSERT INTO no_such_table (id) VALUES (1);").execute())
            .isInstanceOf(StatementException.class);
        assertThatThrownBy(() -> handle.createScript("INSERT INTO no_such_table (id) VALUES (1);").executeAsSeparateStatements())
            .isInstanceOf(StatementException.class);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void scriptTemplateErrorClosesContext() {
        assertThatThrownBy(() -> handle.createScript(INSERT_SCRIPT).setTemplateEngine(FAILING_TEMPLATE_ENGINE).execute())
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("template failed");

        assertThat(openContexts).isEmpty();
    }

    @Test
    void failedScriptKeepsFailureWhenCloseFails() {
        Script script = handle.createScript("INSERT INTO no_such_table (id) VALUES (1);");
        addFailingCleanable(script);

        assertFailureWithSuppressedCloseException(script::execute, StatementException.class);
        assertThat(openContexts).isEmpty();
    }

    @Test
    void failedSeparateStatementsScriptKeepsFailureWhenCloseFails() {
        Script script = handle.createScript("INSERT INTO no_such_table (id) VALUES (1);");
        addFailingCleanable(script);

        assertFailureWithSuppressedCloseException(script::executeAsSeparateStatements, StatementException.class);
        assertThat(openContexts).isEmpty();
    }

    @Test
    void failedBatchKeepsFailureWhenCloseFails() {
        Batch batch = handle.createBatch().add("INSERT INTO no_such_table (id) VALUES (1)");
        addFailingCleanable(batch);

        assertFailureWithSuppressedCloseException(batch::execute, StatementException.class);
        assertThat(openContexts).isEmpty();
    }

    @Test
    void preparedBatchTemplateErrorClosesContext() {
        PreparedBatch batch = handle.prepareBatch("INSERT INTO users (id, name) VALUES (:id, :name)")
            .setTemplateEngine(FAILING_TEMPLATE_ENGINE)
            .add(3, "Charlie");

        assertThatThrownBy(() -> batch.executePreparedBatch("id").mapTo(Integer.class).list())
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("template failed");

        assertThat(openContexts).isEmpty();
    }

    @Test
    void callInvokeWithConsumerClosesContext() {
        int[] result = new int[1];

        createTwiceCall(handle, 21).invoke(out -> {
            result[0] = out.getInt("result");
        });

        assertThat(result[0]).isEqualTo(42);
        assertThat(openContexts).isEmpty();
    }

    @Test
    void callInvokeWithFailingConsumerClosesContext() {
        Call call = createTwiceCall(handle, 21);

        Consumer<OutParameters> failingConsumer = out -> {
            throw new IllegalStateException("consumer failed");
        };

        assertThatThrownBy(() -> call.invoke(failingConsumer)).isInstanceOf(IllegalStateException.class);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void callInvokeWithFunctionClosesContext() {
        Function<OutParameters, Integer> readResult = out -> out.getInt("result");

        assertThat(createTwiceCall(handle, 21).invoke(readResult)).isEqualTo(42);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void callInvokeWithFailingFunctionClosesContext() {
        Call call = createTwiceCall(handle, 21);
        Function<OutParameters, Integer> failingFunction = out -> {
            throw new IllegalStateException("function failed");
        };

        assertThatThrownBy(() -> call.invoke(failingFunction)).isInstanceOf(IllegalStateException.class);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void callInvokeWithFailingFunctionKeepsFailureWhenCloseFails() {
        Call call = createTwiceCall(handle, 21);
        addFailingCleanable(call);
        Function<OutParameters, Integer> failingFunction = out -> {
            throw new IllegalStateException("function failed");
        };

        assertFailureWithSuppressedCloseException(() -> call.invoke(failingFunction), IllegalStateException.class);
        assertThat(openContexts).isEmpty();
    }

    @Test
    void callInvokeTemplateErrorClosesContext() {
        Call call = createTwiceCall(handle, 21).setTemplateEngine(FAILING_TEMPLATE_ENGINE);

        assertThatThrownBy(call::invoke)
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("template failed");

        assertThat(openContexts).isEmpty();
    }

    @Test
    void callInvokeWithFunctionTemplateErrorClosesContext() {
        Call call = createTwiceCall(handle, 21).setTemplateEngine(FAILING_TEMPLATE_ENGINE);
        Function<OutParameters, Integer> readResult = out -> out.getInt("result");

        assertThatThrownBy(() -> call.invoke(readResult))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("template failed");

        assertThat(openContexts).isEmpty();
    }

    @Test
    void callInvokeKeepsContextOpenForOutParameters() {
        int result = jdbi.withHandle(h -> {
            OutParameters out = createTwiceCall(h, 21).invoke();
            assertThat(openContexts).hasSize(1);
            return out.getInt("result");
        });

        assertThat(result).isEqualTo(42);
        assertThat(openContexts).isEmpty();
    }

    @Test
    void closingOutParametersClosesContext() {
        try (OutParameters out = createTwiceCall(handle, 21).invoke()) {
            assertThat(out.getInt("result")).isEqualTo(42);
            assertThat(openContexts).hasSize(1);
        }

        assertThat(openContexts).isEmpty();
    }

    @Test
    void closingOutParametersDetachesStatementFromHandle() {
        try (Handle h = jdbi.open()) {
            try (OutParameters out = createTwiceCall(h, 21).attachToHandleForCleanup().invoke()) {
                assertThat(out.getInt("result")).isEqualTo(42);
            }
            assertThat(openContexts).isEmpty();
            assertThat(cleanedContexts).hasSize(1);
        }

        assertThat(cleanedContexts).hasSize(1);
    }

    @Test
    void closingOutParametersIsIdempotent() {
        Call call = createTwiceCall(handle, 21);
        OutParameters out = call.invoke();

        out.close();
        out.close();

        assertThat(cleanedContexts).hasSize(1);
        assertThatCode(call::close).doesNotThrowAnyException();
        assertThat(openContexts).isEmpty();
    }

    @Test
    void closingOutParametersAfterCallbackDoesNothing() {
        List<OutParameters> kept = new ArrayList<>();
        Function<OutParameters, Integer> readResult = out -> {
            kept.add(out);
            return out.getInt("result");
        };

        assertThat(createTwiceCall(handle, 21).invoke(readResult)).isEqualTo(42);
        assertThat(cleanedContexts).hasSize(1);

        assertThatCode(kept.get(0)::close).doesNotThrowAnyException();
        assertThat(cleanedContexts).hasSize(1);
    }

    @Test
    void readingClosedOutParametersFails() {
        OutParameters out = createTwiceCall(handle, 21).invoke();
        out.close();

        assertThatThrownBy(() -> out.getInt("result"))
            .isInstanceOf(UnableToExecuteStatementException.class)
            .hasMessageStartingWith("The OutParameters are closed, because the statement of their Call is closed");
        assertThatThrownBy(() -> out.getResultSet().mapTo(Integer.class).list())
            .isInstanceOf(UnableToExecuteStatementException.class)
            .hasMessageStartingWith("The OutParameters are closed, because the statement of their Call is closed");
    }

    @Test
    void readingOutParametersAfterHandleClosedFails() {
        OutParameters out = jdbi.withHandle(h -> createTwiceCall(h, 21).invoke());

        assertThatThrownBy(() -> out.getInt("result")).isInstanceOf(UnableToExecuteStatementException.class);
        assertThat(openContexts).isEmpty();
    }

    private static void addFailingCleanable(BaseStatement<?> statement) {
        statement.getContext().addCleanable(() -> {
            throw new SQLException("close failed");
        });
    }

    private static void assertFailureWithSuppressedCloseException(Runnable action, Class<? extends Throwable> failureType) {
        Throwable failure = catchThrowable(action::run);

        assertThat(failure).isInstanceOf(failureType);
        assertThat(failure.getSuppressed())
            .singleElement()
            .isInstanceOf(CloseException.class)
            .satisfies(closeException -> assertThat(closeException).rootCause().hasMessage("close failed"));
    }

    private static Call createTwiceCall(Handle h, int value) {
        return h.createCall(":result = call twice(:value)")
            .bind("value", value)
            .registerOutParameter("result", Types.INTEGER);
    }

    public static int twice(int value) {
        return value * 2;
    }
}
