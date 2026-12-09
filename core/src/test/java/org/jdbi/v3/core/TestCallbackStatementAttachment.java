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
package org.jdbi.v3.core;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import org.jdbi.v3.core.extension.ExtensionFactory;
import org.jdbi.v3.core.extension.HandleSupplier;
import org.jdbi.v3.core.junit5.H2DatabaseExtension;
import org.jdbi.v3.core.spi.JdbiPlugin;
import org.jdbi.v3.core.statement.Query;
import org.jdbi.v3.core.statement.SqlStatements;
import org.jdbi.v3.core.statement.StatementContext;
import org.jdbi.v3.core.statement.StatementContextListener;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.jdbi.v3.core.extension.ExtensionFactory.FactoryFlag.NON_VIRTUAL_FACTORY;

/**
 * Every Jdbi callback method attaches the statements in the callback to its handle for cleanup in the same way.
 */
class TestCallbackStatementAttachment {

    @RegisterExtension
    H2DatabaseExtension h2Extension = H2DatabaseExtension.instance()
        .withPlugin(new JdbiPlugin() {
            @Override
            public void customizeJdbi(Jdbi jdbi) {
                jdbi.registerExtension(new LeakerFactory());
            }

            @Override
            public Handle customizeHandle(Handle handle) {
                if (clearCallbackAttachInPlugin) {
                    handle.getConfig(SqlStatements.class).setAttachCallbackStatementsForCleanup(false);
                }
                return handle;
            }
        });

    private final List<StatementContext> cleanedContexts = new CopyOnWriteArrayList<>();

    private volatile boolean clearCallbackAttachInPlugin;

    private Jdbi jdbi;

    @BeforeEach
    void setUp() {
        jdbi = h2Extension.getJdbi();
        jdbi.getConfig(SqlStatements.class).addContextListener(new StatementContextListener() {
            @Override
            public void contextCleaned(StatementContext statementContext) {
                cleanedContexts.add(statementContext);
            }
        });
    }

    @ParameterizedTest
    @CsvSource({"false, true", "false, false", "true, true", "true, false"})
    void testWithHandle(boolean attachAll, boolean attachCallback) {
        assertCleanedWithHandle(attachAll, attachCallback, () -> jdbi.withHandle(LeakerImpl::leak));
    }

    @ParameterizedTest
    @CsvSource({"false, true", "false, false", "true, true", "true, false"})
    void testWithExtension(boolean attachAll, boolean attachCallback) {
        assertCleanedWithHandle(attachAll, attachCallback, () -> jdbi.withExtension(Leaker.class, Leaker::leak));
    }

    @ParameterizedTest
    @CsvSource({"false, true", "false, false", "true, true", "true, false"})
    void testWithExtensionCallbackBody(boolean attachAll, boolean attachCallback) {
        assertCleanedWithHandle(attachAll, attachCallback, () -> jdbi.withExtension(Leaker.class, leaker -> LeakerImpl.leak(leaker.handle())));
    }

    @ParameterizedTest
    @CsvSource({"false, true", "false, false", "true, true", "true, false"})
    void testOnDemand(boolean attachAll, boolean attachCallback) {
        assertCleanedWithHandle(attachAll, attachCallback, () -> jdbi.onDemand(Leaker.class).leak());
    }

    @ParameterizedTest
    @CsvSource({"false, true", "false, false", "true, true", "true, false"})
    void testOnDemandInsideWithHandle(boolean attachAll, boolean attachCallback) {
        assertCleanedWithHandle(attachAll, attachCallback, () -> jdbi.withHandle(handle -> jdbi.onDemand(Leaker.class).leak()));
    }

    @Test
    void testPluginSettingOnHandleAppliesToOnDemand() {
        clearCallbackAttachInPlugin = true;

        assertCleanedWithHandle(false, false, () -> jdbi.withHandle(LeakerImpl::leak));
        assertCleanedWithHandle(false, false, () -> jdbi.onDemand(Leaker.class).leak());
    }

    @Test
    void testSecondAttachCleansOnce() {
        try (Handle handle = jdbi.open()) {
            handle.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(true);
            Query query = handle.createQuery("SELECT 1").attachToHandleForCleanup();
            query.mapTo(Integer.class).iterator();
        }

        assertThat(cleanedContexts).hasSize(1);
    }

    @Test
    void testAttachAgainAfterContextCleaned() {
        try (Handle handle = jdbi.open()) {
            Query query = handle.createQuery("SELECT 1").attachToHandleForCleanup();
            query.mapTo(Integer.class).one();
            cleanedContexts.clear();

            query.attachToHandleForCleanup();
            query.mapTo(Integer.class).iterator();
        }

        assertThat(cleanedContexts).as("statement closed with the handle").hasSize(1);
    }

    private void assertCleanedWithHandle(boolean attachAll, boolean attachCallback, Supplier<StatementContext> leakingCall) {
        SqlStatements sqlStatements = jdbi.getConfig(SqlStatements.class);
        sqlStatements.setAttachAllStatementsForCleanup(attachAll);
        sqlStatements.setAttachCallbackStatementsForCleanup(attachCallback);

        cleanedContexts.clear();
        StatementContext context = leakingCall.get();
        try {
            assertThat(cleanedContexts).as("statement closed with the handle").hasSize(attachCallback && !clearCallbackAttachInPlugin ? 1 : 0);
        } finally {
            context.close();
        }
    }

    public interface Leaker {
        StatementContext leak();

        Handle handle();
    }

    static final class LeakerImpl implements Leaker {
        private final HandleSupplier handleSupplier;

        LeakerImpl(HandleSupplier handleSupplier) {
            this.handleSupplier = handleSupplier;
        }

        @Override
        public StatementContext leak() {
            return leak(handleSupplier.getHandle());
        }

        @Override
        public Handle handle() {
            return handleSupplier.getHandle();
        }

        static StatementContext leak(Handle handle) {
            Query query = handle.createQuery("SELECT 1");
            query.mapTo(Integer.class).iterator();
            return query.getContext();
        }
    }

    static final class LeakerFactory implements ExtensionFactory {
        @Override
        public boolean accepts(Class<?> extensionType) {
            return extensionType == Leaker.class;
        }

        @Override
        public <E> E attach(Class<E> extensionType, HandleSupplier handleSupplier) {
            return extensionType.cast(new LeakerImpl(handleSupplier));
        }

        @Override
        public Set<FactoryFlag> getFactoryFlags() {
            return EnumSet.of(NON_VIRTUAL_FACTORY);
        }
    }
}
