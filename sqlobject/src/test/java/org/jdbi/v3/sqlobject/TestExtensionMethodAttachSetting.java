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
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Stream;

import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.config.ConfigRegistry;
import org.jdbi.v3.core.extension.SimpleExtensionConfigurer;
import org.jdbi.v3.core.extension.annotation.UseExtensionConfigurer;
import org.jdbi.v3.core.statement.Query;
import org.jdbi.v3.core.statement.SqlStatements;
import org.jdbi.v3.core.statement.StatementContext;
import org.jdbi.v3.core.statement.StatementContextListener;
import org.jdbi.v3.sqlobject.transaction.Transactional;
import org.jdbi.v3.testing.junit5.JdbiExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A statement uses the {@code attachAllStatementsForCleanup} setting of the extension method that creates it, for every way to call the extension.
 * If the method sets nothing, the statement uses the setting of its handle.
 */
class TestExtensionMethodAttachSetting {

    @RegisterExtension
    JdbiExtension h2Extension = JdbiExtension.h2().withPlugin(new SqlObjectPlugin());

    private final List<StatementContext> cleanedContexts = new CopyOnWriteArrayList<>();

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

    static Stream<Arguments> settings() {
        return Arrays.stream(Entry.values())
            .flatMap(entry -> Arrays.stream(Setting.values())
                .flatMap(setting -> Stream.of(Arguments.of(entry, setting, true), Arguments.of(entry, setting, false))));
    }

    @ParameterizedTest(name = "{0}, {1}, attach = {2}")
    @MethodSource("settings")
    void testSettingInExtensionMethod(Entry entry, Setting setting, boolean attach) {
        setting.configureJdbi(jdbi.getConfig(SqlStatements.class), entry, attach);

        StatementContext leaked = entry.call(jdbi, dao -> setting.leak(dao, attach));
        try {
            if (attach) {
                assertThat(cleanedContexts).as("statement closed with the handle").containsExactly(leaked);
            } else {
                assertThat(cleanedContexts).as("statement closed with the handle").isEmpty();
            }
        } finally {
            leaked.close();
        }
    }

    enum Entry {
        HANDLE_ATTACH(false) {
            @Override
            StatementContext call(Jdbi jdbi, Function<Dao, StatementContext> daoCall) {
                try (Handle handle = jdbi.open()) {
                    return daoCall.apply(handle.attach(Dao.class));
                }
            }
        },
        WITH_HANDLE_ATTACH(true) {
            @Override
            StatementContext call(Jdbi jdbi, Function<Dao, StatementContext> daoCall) {
                return jdbi.withHandle(handle -> daoCall.apply(handle.attach(Dao.class)));
            }
        },
        WITH_EXTENSION(true) {
            @Override
            StatementContext call(Jdbi jdbi, Function<Dao, StatementContext> daoCall) {
                return jdbi.withExtension(Dao.class, daoCall::apply);
            }
        },
        ON_DEMAND(true) {
            @Override
            StatementContext call(Jdbi jdbi, Function<Dao, StatementContext> daoCall) {
                return daoCall.apply(jdbi.onDemand(Dao.class));
            }
        };

        // whether the handle of the call takes attachCallbackStatementsForCleanup as its attachAllStatementsForCleanup value
        private final boolean callback;

        Entry(boolean callback) {
            this.callback = callback;
        }

        abstract StatementContext call(Jdbi jdbi, Function<Dao, StatementContext> daoCall);
    }

    enum Setting {
        INHERITED {
            @Override
            void configureJdbi(SqlStatements sqlStatements, Entry entry, boolean attach) {
                // only the setting that the handle of the entry takes has the expected value
                sqlStatements.setAttachAllStatementsForCleanup(entry.callback ? !attach : attach);
                sqlStatements.setAttachCallbackStatementsForCleanup(entry.callback ? attach : !attach);
            }

            @Override
            StatementContext leak(Dao dao, boolean attach) {
                return dao.leakWithHandleSetting();
            }
        },
        DEFAULT_METHOD {
            @Override
            StatementContext leak(Dao dao, boolean attach) {
                return dao.leakInDefaultMethod(attach);
            }
        },
        SQL_OBJECT_WITH_HANDLE {
            @Override
            StatementContext leak(Dao dao, boolean attach) {
                return dao.withHandle(handle -> openQuery(handle, attach));
            }
        },
        TRANSACTIONAL_CALLBACK {
            @Override
            StatementContext leak(Dao dao, boolean attach) {
                return dao.inTransaction(transactional -> openQuery(transactional.getHandle(), attach));
            }
        },
        METHOD_CONFIGURER {
            @Override
            StatementContext leak(Dao dao, boolean attach) {
                return attach ? dao.leakAttached() : dao.leakDetached();
            }
        };

        // the Jdbi configuration gives every entry the opposite default
        void configureJdbi(SqlStatements sqlStatements, Entry entry, boolean attach) {
            sqlStatements.setAttachAllStatementsForCleanup(!attach);
            sqlStatements.setAttachCallbackStatementsForCleanup(!attach);
        }

        abstract StatementContext leak(Dao dao, boolean attach);
    }

    static StatementContext openQuery(Handle handle, boolean attach) {
        handle.getConfig(SqlStatements.class).setAttachAllStatementsForCleanup(attach);
        return openQuery(handle);
    }

    static StatementContext openQuery(Handle handle) {
        Query query = handle.createQuery("SELECT 1");
        query.mapTo(Integer.class).iterator();
        return query.getContext();
    }

    public interface Dao extends SqlObject, Transactional<Dao> {

        default StatementContext leakWithHandleSetting() {
            return openQuery(getHandle());
        }

        default StatementContext leakInDefaultMethod(boolean attach) {
            return openQuery(getHandle(), attach);
        }

        @AttachAllStatements(true)
        default StatementContext leakAttached() {
            return openQuery(getHandle());
        }

        @AttachAllStatements(false)
        default StatementContext leakDetached() {
            return openQuery(getHandle());
        }
    }

    @Retention(RetentionPolicy.RUNTIME)
    @Target(ElementType.METHOD)
    @UseExtensionConfigurer(AttachAllStatementsConfigurer.class)
    public @interface AttachAllStatements {
        boolean value();
    }

    public static class AttachAllStatementsConfigurer extends SimpleExtensionConfigurer {

        @Override
        public void configure(ConfigRegistry config, Annotation annotation, Class<?> extensionType) {
            config.get(SqlStatements.class).setAttachAllStatementsForCleanup(((AttachAllStatements) annotation).value());
        }
    }
}
