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

import java.lang.annotation.Annotation;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jdbi.v3.core.CloseException;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.statement.OutParameters;
import org.jdbi.v3.core.statement.SqlStatements;
import org.jdbi.v3.core.statement.StatementContext;
import org.jdbi.v3.core.statement.StatementContextListener;
import org.jdbi.v3.core.statement.StatementException;
import org.jdbi.v3.core.statement.TemplateEngine;
import org.jdbi.v3.sqlobject.customizer.Bind;
import org.jdbi.v3.sqlobject.customizer.BindList;
import org.jdbi.v3.sqlobject.customizer.OutParameter;
import org.jdbi.v3.sqlobject.customizer.SqlStatementCustomizer;
import org.jdbi.v3.sqlobject.customizer.SqlStatementCustomizerFactory;
import org.jdbi.v3.sqlobject.customizer.SqlStatementCustomizingAnnotation;
import org.jdbi.v3.sqlobject.statement.GetGeneratedKeys;
import org.jdbi.v3.sqlobject.statement.SqlBatch;
import org.jdbi.v3.sqlobject.statement.SqlCall;
import org.jdbi.v3.sqlobject.statement.SqlQuery;
import org.jdbi.v3.sqlobject.statement.SqlScript;
import org.jdbi.v3.testing.junit5.JdbiExtension;
import org.jdbi.v3.testing.junit5.internal.JdbiExtensionInitializers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static java.sql.Types.INTEGER;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

public class TestSqlObjectStatementClose {

    private static final TemplateEngine FAILING_TEMPLATE_ENGINE = (template, ctx) -> {
        throw new IllegalStateException("template failed");
    };

    @RegisterExtension
    public JdbiExtension h2Extension = JdbiExtension.h2().withInitializer(JdbiExtensionInitializers.something()).withPlugin(new SqlObjectPlugin());

    private final Set<StatementContext> openContexts = ConcurrentHashMap.newKeySet();

    private Handle handle;
    private Dao dao;

    @BeforeEach
    void setUp() {
        Jdbi jdbi = h2Extension.getJdbi();
        jdbi.getConfig(SqlStatements.class).addContextListener(new StatementContextListener() {
            @Override
            public void contextCreated(StatementContext statementContext) {
                openContexts.add(statementContext);
            }

            @Override
            public void contextCleaned(StatementContext statementContext) {
                openContexts.remove(statementContext);
            }
        });
        handle = jdbi.open();
        handle.execute("CREATE ALIAS IF NOT EXISTS twice FOR \"" + TestSqlObjectStatementClose.class.getName() + ".twice\"");
        dao = handle.attach(Dao.class);
        openContexts.clear();
    }

    @AfterEach
    void tearDown() {
        handle.close();
    }

    @Test
    void sqlScriptClosesContext() {
        dao.insertTwo();

        assertThat(openContexts).isEmpty();
        assertThat(dao.count()).isEqualTo(2);
    }

    @Test
    void voidSqlCallClosesContext() {
        dao.callTwice(21);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlCallWithConsumerClosesContext() {
        int[] result = new int[1];

        dao.callTwice(21, out -> {
            result[0] = out.getInt("result");
        });

        assertThat(result[0]).isEqualTo(42);
        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlCallWithFunctionClosesContext() {
        assertThat(dao.callTwice(21, (Function<OutParameters, Integer>) out -> out.getInt("result"))).isEqualTo(42);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlCallWithFailingConsumerClosesContext() {
        Consumer<OutParameters> failingConsumer = out -> {
            throw new IllegalStateException("consumer failed");
        };

        assertThatThrownBy(() -> dao.callTwice(21, failingConsumer))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("consumer failed");

        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlCallWithFailingFunctionClosesContext() {
        Function<OutParameters, Integer> failingFunction = out -> {
            throw new IllegalStateException("function failed");
        };

        assertThatThrownBy(() -> dao.callTwice(21, failingFunction))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("function failed");

        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlCallReturningOutParametersKeepsContextOpen() {
        OutParameters out = dao.callTwiceForOutParameters(21);

        assertThat(out.getInt("result")).isEqualTo(42);
        assertThat(openContexts).hasSize(1);
        handle.close();
        assertThat(openContexts).isEmpty();
    }

    @Test
    void closingOutParametersOfSqlCallClosesContext() {
        try (OutParameters out = dao.callTwiceForOutParameters(21)) {
            assertThat(out.getInt("result")).isEqualTo(42);
            assertThat(openContexts).hasSize(1);
        }

        assertThat(openContexts).isEmpty();
    }

    @Test
    void statementThatFailsBeforeExecutionClosesContext() {
        assertThatThrownBy(() -> dao.countIds(List.of())).isInstanceOf(IllegalArgumentException.class);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void statementThatFailsWithErrorClosesContext() {
        assertThatThrownBy(() -> dao.countWithFailingCustomizer()).isInstanceOf(AssertionError.class).hasMessage("customizer failed");

        assertThat(openContexts).isEmpty();
    }

    @Test
    void statementThatFailsKeepsFailureWhenCloseFails() {
        assertFailureWithSuppressedCloseException(() -> dao.countWithFailingCustomizerAndClose());

        assertThat(openContexts).isEmpty();
    }

    @Test
    void emptySqlBatchClosesContext() {
        assertThat(dao.insertAll(List.of(), List.of())).isEmpty();

        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlBatchThatFailsToExecuteClosesContext() {
        assertThatThrownBy(() -> dao.insertAll(List.of(1, 1), List.of("Alice", "Bob"))).isInstanceOf(StatementException.class);
        assertThatThrownBy(() -> dao.insertAllReturningIds(List.of(1, 1), List.of("Alice", "Bob"))).isInstanceOf(StatementException.class);

        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlBatchWithFailingCustomizerClosesContext() {
        assertThatThrownBy(() -> dao.insertAllWithFailingCustomizer(List.of(1, 2), List.of("Alice", "Bob")))
            .isInstanceOf(AssertionError.class)
            .hasMessage("customizer failed");

        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlBatchThatFailsKeepsFailureWhenCloseFails() {
        assertFailureWithSuppressedCloseException(() -> dao.insertAllWithFailingCustomizerAndClose(List.of(1, 2), List.of("Alice", "Bob")));

        assertThat(openContexts).isEmpty();
    }

    @Test
    void sqlBatchWithGeneratedKeysTemplateErrorClosesContext() {
        handle.setTemplateEngine(FAILING_TEMPLATE_ENGINE);
        Dao failingDao = handle.attach(Dao.class);

        assertThatThrownBy(() -> failingDao.insertAllReturningIds(List.of(1, 2), List.of("Alice", "Bob")))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("template failed");

        assertThat(openContexts).isEmpty();
    }

    private static void assertFailureWithSuppressedCloseException(Runnable action) {
        Throwable failure = catchThrowable(action::run);

        assertThat(failure).isInstanceOf(AssertionError.class).hasMessage("customizer failed");
        assertThat(failure.getSuppressed())
            .singleElement()
            .isInstanceOf(CloseException.class)
            .satisfies(closeException -> assertThat(closeException).rootCause().hasMessage("close failed"));
    }

    public interface Dao {
        @SqlScript("insert into something (id, name) values (1, 'Alice')")
        @SqlScript("insert into something (id, name) values (2, 'Bob')")
        void insertTwo();

        @SqlQuery("select count(*) from something")
        int count();

        @SqlQuery("select count(*) from something where id in (<ids>)")
        int countIds(@BindList("ids") List<Integer> ids);

        @SqlQuery("select count(*) from something")
        @FailingCustomizer
        int countWithFailingCustomizer();

        @SqlQuery("select count(*) from something")
        @FailingCustomizerAndClose
        int countWithFailingCustomizerAndClose();

        @SqlBatch("insert into something (id, name) values (:id, :name)")
        int[] insertAll(@Bind("id") List<Integer> ids, @Bind("name") List<String> names);

        @SqlBatch("insert into something (id, name) values (:id, :name)")
        @GetGeneratedKeys("id")
        int[] insertAllReturningIds(@Bind("id") List<Integer> ids, @Bind("name") List<String> names);

        @SqlBatch("insert into something (id, name) values (:id, :name)")
        @FailingCustomizer
        int[] insertAllWithFailingCustomizer(@Bind("id") List<Integer> ids, @Bind("name") List<String> names);

        @SqlBatch("insert into something (id, name) values (:id, :name)")
        @FailingCustomizerAndClose
        int[] insertAllWithFailingCustomizerAndClose(@Bind("id") List<Integer> ids, @Bind("name") List<String> names);

        @SqlCall(":result = call twice(:value)")
        @OutParameter(name = "result", sqlType = INTEGER)
        void callTwice(@Bind("value") int value);

        @SqlCall(":result = call twice(:value)")
        @OutParameter(name = "result", sqlType = INTEGER)
        void callTwice(@Bind("value") int value, Consumer<OutParameters> consumer);

        @SqlCall(":result = call twice(:value)")
        @OutParameter(name = "result", sqlType = INTEGER)
        int callTwice(@Bind("value") int value, Function<OutParameters, Integer> function);

        @SqlCall(":result = call twice(:value)")
        @OutParameter(name = "result", sqlType = INTEGER)
        OutParameters callTwiceForOutParameters(@Bind("value") int value);
    }

    @Retention(RetentionPolicy.RUNTIME)
    @SqlStatementCustomizingAnnotation(FailingCustomizerFactory.class)
    @interface FailingCustomizer {}

    public static class FailingCustomizerFactory implements SqlStatementCustomizerFactory {
        @Override
        public SqlStatementCustomizer createForMethod(Annotation annotation, Class<?> sqlObjectType, Method method) {
            return stmt -> {
                throw new AssertionError("customizer failed");
            };
        }
    }

    @Retention(RetentionPolicy.RUNTIME)
    @SqlStatementCustomizingAnnotation(FailingCustomizerAndCloseFactory.class)
    @interface FailingCustomizerAndClose {}

    public static class FailingCustomizerAndCloseFactory implements SqlStatementCustomizerFactory {
        @Override
        public SqlStatementCustomizer createForMethod(Annotation annotation, Class<?> sqlObjectType, Method method) {
            return stmt -> {
                stmt.getContext().addCleanable(() -> {
                    throw new SQLException("close failed");
                });
                throw new AssertionError("customizer failed");
            };
        }
    }

    public static int twice(int value) {
        return value * 2;
    }
}
